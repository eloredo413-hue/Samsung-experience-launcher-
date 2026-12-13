#!/usr/bin/env bash
# Builds classic/lib/armeabi-v7a/libemu.so: the Android SDK emulator (QEMU with Google's
# goldfish board, SDK tools r20) as a static ARMv7 Linux executable that an Android app can run.
#
# It is linked against musl 1.1.24, which only makes the classic 32-bit system calls that
# Android's seccomp filter has always allowed for apps (glibc 2.34+ would call clock_gettime64
# and statx first). musl is adjusted further so it never makes the old calls that filter kills
# a process for (link, rmdir, chmod, chown, symlink, mknod, pause, accept): it uses their
# *at and accept4 forms instead, as Android's own libc does. Needs: git, make, python3, gcc-arm-linux-gnueabihf.
#   sudo apt-get install gcc-arm-linux-gnueabihf g++-arm-linux-gnueabihf
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
WORK="${WORK:-$HERE/build}"
QEMU_COMMIT=4ea340725fcebfbac23828abfd5bebf00e018653   # aosp platform/external/qemu, branch tools_r20
MUSL_TAG=v1.1.24
mkdir -p "$WORK"

# 1. musl for armhf
M="$WORK/musl"
if [ ! -f "$M/.android-seccomp" ]; then
  rm -rf "$WORK/musl-src" "$M"
  git clone -q --depth 1 -b "$MUSL_TAG" https://github.com/kraj/musl "$WORK/musl-src"
  # Without these numbers musl falls back to linkat, unlinkat, fchmodat, fchownat, symlinkat,
  # mknodat and ppoll, which Android allows.
  sed -i -E '/^#define __NR_(link|rmdir|chmod|lchown|lchown32|chown|chown32|symlink|mknod|pause)\s/d' \
    "$WORK/musl-src/arch/arm/bits/syscall.h.in"
  sed -i -E '/^#define SYS_l?chown SYS_l?chown32$/d' "$WORK/musl-src/src/internal/syscall.h"
  sed -i 's/return socketcall_cp(accept, fd, addr, len, 0, 0, 0);/return socketcall_cp(accept4, fd, addr, len, 0, 0, 0);/' \
    "$WORK/musl-src/src/network/accept.c"
  grep -q accept4 "$WORK/musl-src/src/network/accept.c"
  (cd "$WORK/musl-src" && ./configure --target=arm-linux-gnueabihf CROSS_COMPILE=arm-linux-gnueabihf- \
      --prefix="$M" --disable-shared CFLAGS="-O2 -march=armv7-a -mfpu=vfpv3-d16 -mfloat-abi=hard" >/dev/null \
    && make -j"$(nproc)" >/dev/null && make install >/dev/null)
  # Linux UAPI headers for the few <linux/...> includes
  cp -r /usr/arm-linux-gnueabihf/include/{linux,asm,asm-generic,mtd} "$M/include/"
  touch "$M/.android-seccomp"
fi

# 2. emulator source + this project's patch
SRC="$WORK/qemu"
if [ ! -d "$SRC/.git" ]; then
  git clone -q --depth 50 -b tools_r20 https://github.com/aosp-mirror/platform_external_qemu "$SRC"
fi
git -C "$SRC" checkout -q -f "$QEMU_COMMIT"
git -C "$SRC" clean -q -fdx
git -C "$SRC" apply "$HERE/goldfish-r20.patch"

# 3. configure by hand for a cross build, then make
cd "$SRC"
mkdir -p objs
CC="$M/bin/musl-gcc -march=armv7-a -mfpu=vfpv3-d16 -mfloat-abi=hard -marm -static -fcommon -std=gnu89 -Wno-error \
 -Wno-implicit-function-declaration -Wno-int-conversion -Wno-incompatible-pointer-types -Wno-return-mismatch"
cat > objs/config.make <<EOT
OS          := linux-arm
HOST_OS     := linux
HOST_ARCH   := arm
CC          := $CC
HOST_CC     := $CC
LD          := $CC
AR          := arm-linux-gnueabihf-ar
CFLAGS      := -O2 -g0
LDFLAGS     := -static
TARGET_ARCH       := arm
HOST_PREBUILT_TAG := linux-arm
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
#define HOST_LONG_BITS  32
#define HOST_ARM 1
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
cp objs/config-host.h android/config/linux-arm/config-host.h
make -j"$(nproc)" objs/emulator-arm >/dev/null 2>"$WORK/build.log" || { tail -30 "$WORK/build.log"; exit 1; }
mkdir -p "$HERE/../lib/armeabi-v7a"
arm-linux-gnueabihf-strip -o "$HERE/../lib/armeabi-v7a/libemu.so" objs/emulator-arm
echo "Done: $(cd "$HERE/.." && pwd)/lib/armeabi-v7a/libemu.so"
