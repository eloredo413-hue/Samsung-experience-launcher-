#!/usr/bin/env bash
# Builds classic/lib/<abi>/libemu.so: the Android SDK emulator (QEMU with Google's goldfish
# board, SDK tools r20) as a static Linux executable that an Android app can run.
#
#   ./build.sh            both ABIs
#   ./build.sh arm64      lib/arm64-v8a/libemu.so   (64-bit phones; the only kind on 64-bit-only
#                                                    phones such as the Galaxy S24 and Pixel 7+)
#   ./build.sh arm        lib/armeabi-v7a/libemu.so (32-bit phones)
#
# The 2012 emulator had no code generator for 64-bit ARM hosts; goldfish-r20.patch adds one
# (tcg/aarch64), written for this tree's TCG interface.
#
# It is linked against musl 1.1.24, which only makes the system calls that Android's seccomp
# filter has always allowed for apps (glibc 2.34+ would call clock_gettime64 and statx first).
# musl is adjusted further so it never makes the calls that filter kills a process for: on
# 32-bit ARM the old link, rmdir, chmod, chown, symlink, mknod and pause (it uses their *at
# forms instead, as Android's own libc does), and on both ABIs accept (it uses accept4).
# Needs: git, make, python3 and the cross compilers:
#   sudo apt-get install gcc-arm-linux-gnueabihf g++-arm-linux-gnueabihf \
#                        gcc-aarch64-linux-gnu g++-aarch64-linux-gnu linux-libc-dev-arm64-cross
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
WORK="${WORK:-$HERE/build}"
QEMU_COMMIT=4ea340725fcebfbac23828abfd5bebf00e018653   # aosp platform/external/qemu, branch tools_r20
MUSL_TAG=v1.1.24
mkdir -p "$WORK"

# 1. musl for one ABI ($1 = arm | arm64)
build_musl() {
  local abi=$1 triple cflags arch M
  if [ "$abi" = arm ]; then
    triple=arm-linux-gnueabihf; arch=arm; cflags="-O2 -march=armv7-a -mfpu=vfpv3-d16 -mfloat-abi=hard"
    M="$WORK/musl"
  else
    triple=aarch64-linux-gnu; arch=aarch64; cflags="-O2 -march=armv8-a"
    M="$WORK/musl64"
  fi
  if [ ! -f "$M/.android-seccomp" ]; then
    rm -rf "$WORK/musl-src-$abi" "$M"
    git clone -q --depth 1 -b "$MUSL_TAG" https://github.com/kraj/musl "$WORK/musl-src-$abi"
    # Without these numbers musl falls back to linkat, unlinkat, fchmodat, fchownat, symlinkat,
    # mknodat and ppoll, which Android allows. (arm64 never had the old calls.)
    sed -i -E '/^#define __NR_(link|rmdir|chmod|lchown|lchown32|chown|chown32|symlink|mknod|pause)\s/d' \
      "$WORK/musl-src-$abi/arch/$arch/bits/syscall.h.in"
    sed -i -E '/^#define SYS_l?chown SYS_l?chown32$/d' "$WORK/musl-src-$abi/src/internal/syscall.h"
    sed -i 's/return socketcall_cp(accept, fd, addr, len, 0, 0, 0);/return socketcall_cp(accept4, fd, addr, len, 0, 0, 0);/' \
      "$WORK/musl-src-$abi/src/network/accept.c"
    grep -q accept4 "$WORK/musl-src-$abi/src/network/accept.c"
    (cd "$WORK/musl-src-$abi" && ./configure --target=$triple CROSS_COMPILE=$triple- \
        --prefix="$M" --disable-shared CFLAGS="$cflags" >/dev/null \
      && make -j"$(nproc)" >/dev/null && make install >/dev/null)
    # Linux UAPI headers for the few <linux/...> includes
    cp -r /usr/$triple/include/{linux,asm,asm-generic,mtd} "$M/include/"
    if [ "$abi" = arm64 ]; then
      # The cross libstdc++ was built for glibc and wants three symbols musl 1.1 lacks.
      cat > "$M/glibc-compat.c" <<'EOC'
#include <stdint.h>
#include <sys/random.h>
char __libc_single_threaded = 0;
struct dl_find_object;
int _dl_find_object(void *pc, struct dl_find_object *result) { return -1; }
uint32_t arc4random(void) { uint32_t v = 0; getrandom(&v, sizeof v, 0); return v; }
EOC
      "$M/bin/musl-gcc" -O2 -c "$M/glibc-compat.c" -o "$M/glibc-compat.o"
    fi
    touch "$M/.android-seccomp"
  fi
}

# 2. emulator source + this project's patch, configured by hand for a cross build
build_emu() {
  local abi=$1 M CC triple os arch hostdef bits outdir ldextra=""
  if [ "$abi" = arm ]; then
    M="$WORK/musl"; triple=arm-linux-gnueabihf; os=linux-arm; arch=arm; hostdef=HOST_ARM; bits=32
    outdir=armeabi-v7a
    CC="$M/bin/musl-gcc -march=armv7-a -mfpu=vfpv3-d16 -mfloat-abi=hard -marm"
  else
    M="$WORK/musl64"; triple=aarch64-linux-gnu; os=linux-aarch64; arch=aarch64; hostdef=HOST_AARCH64; bits=64
    outdir=arm64-v8a; ldextra=" $M/glibc-compat.o"
    CC="$M/bin/musl-gcc -march=armv8-a"
  fi
  CC="$CC -static -fcommon -std=gnu89 -Wno-error -Wno-implicit-function-declaration -Wno-int-conversion \
 -Wno-incompatible-pointer-types -Wno-return-mismatch"
  local SRC="$WORK/qemu-$abi"
  if [ ! -d "$SRC/.git" ]; then
    git clone -q --depth 50 -b tools_r20 https://github.com/aosp-mirror/platform_external_qemu "$SRC"
  fi
  git -C "$SRC" checkout -q -f "$QEMU_COMMIT"
  git -C "$SRC" clean -q -fdx
  git -C "$SRC" apply "$HERE/goldfish-r20.patch"
  cd "$SRC"
  mkdir -p objs
  cat > objs/config.make <<EOT
OS          := $os
HOST_OS     := linux
HOST_ARCH   := $arch
CC          := $CC
HOST_CC     := $CC
LD          := $CC
AR          := $triple-ar
CFLAGS      := -O2 -g0
LDFLAGS     := -static$ldextra
TARGET_ARCH       := arm
HOST_PREBUILT_TAG := $os
HOST_EXEEXT       :=
PREBUILT          :=
PREBUILTS         :=
SRC_PATH          := $SRC
CONFIG_COREAUDIO  := no
CONFIG_WINAUDIO   := no
CONFIG_ESD        := no
CONFIG_ALSA       := no
CONFIG_OSS        := no
CONFIG_PULSEAUDIO := no
BUILD_STANDALONE_EMULATOR := true
EOT
  cat > objs/config-host.h <<EOT
#define CONFIG_QEMU_SHAREDIR   "/usr/local/share/qemu"
#define HOST_LONG_BITS  $bits
#define $hostdef 1
#define CONFIG_BYTESWAP_H 1
#define CONFIG_FNMATCH  1
#define CONFIG_GDBSTUB  1
#define CONFIG_SLIRP    1
#define CONFIG_SKINS    1
#define CONFIG_TRACE    1
#define CONFIG_POSIX  1
#define CONFIG_FDATASYNC    1
#define CONFIG_MADVISE  1
#define CONFIG_NAND_LIMITS  1
#define QEMU_VERSION    "0.10.50"
#define QEMU_PKGVERSION "Android"
#define CONFIG_IOVEC 1
#define CONFIG_LINUX   1
#define CONFIG_ANDROID       1
EOT
  cp objs/config-host.h android/config/$os/config-host.h
  make -j"$(nproc)" objs/emulator-arm >/dev/null 2>"$WORK/build-$abi.log" || { tail -30 "$WORK/build-$abi.log"; exit 1; }
  mkdir -p "$HERE/../lib/$outdir"
  $triple-strip -o "$HERE/../lib/$outdir/libemu.so" objs/emulator-arm
  echo "Done: $(cd "$HERE/.." && pwd)/lib/$outdir/libemu.so"
}

ABIS="${1:-arm arm64}"
for abi in $ABIS; do
  case "$abi" in arm|arm64) ;; *) echo "unknown ABI: $abi (use arm or arm64)"; exit 2;; esac
  build_musl "$abi"
  build_emu "$abi"
done
