# Early Android

An Android app that boots the first Android releases on your phone, from the **m3 beta of
November 2007** to **1.5 Cupcake**, using Google's original kernels and system images.

Three ways to show it (main menu, Display):

* **Original SDK phone** (default): the red phone and keyboard of Google's own SDK emulator,
  its 2008 HVGA skin from the Android Open Source Project (Apache 2.0, see `assets/skin/NOTICE`).
  Every key works, and the skin's highlight shows on the key you hold.
* **Phone of its era**: phones drawn from scratch, a 2007-style candy bar for m3/m5, a trackball
  slider for 1.0/1.1 and a white touch phone for 1.5.
* **Android alone**: Android fills the screen, with a row of its keys beneath.

| Version | Date | Status |
|---|---|---|
| m3 (m3-rc20a) | Nov 2007 | tested |
| m5 (m5-rc15) | Feb 2008 | not tested yet; Google marks the m5 SDK as no longer available, so it may only work by import |
| 1.0 | Sep 2008 | not tested yet |
| 1.1 Petit Four | Feb 2009 | tested |
| 1.5 Cupcake | Apr 2009 | not tested yet |

"Tested" means it booted to the home screen and responded to touch, keys and the terminal in
the same emulator code built for a PC. On a phone it hasn't been run yet; see Limits.

## How it works

It isn't a mock-up. `lib/armeabi-v7a/libemu.so` is the Android SDK emulator itself (SDK tools
r20: QEMU with Google's goldfish virtual board and an ARM926 CPU), built as a static ARMv7 Linux
executable. The app runs it as a child process:

* **Screen**: the emulator copies the goldfish framebuffer into a shared, memory-mapped file
  (`EMU_SHM`). The app maps it and draws it inside the phone frame.
* **Input**: touches, keys and trackball rolls are sent as short text commands on the emulator's
  stdin (`EMU_INPUT`).
* **Terminal**: the emulator's shell serial port is a local TCP socket. The Terminal screen
  connects to it, which gives you Android's own root shell.
* **Clock**: these releases run in UTC, so the virtual clock is shifted by your time zone
  (`EMU_TZ_OFFSET`).
* **SD card**: each version gets its own FAT32 card image (64 MB to 2 GB).

`emulator/goldfish-r20.patch` holds every change made to the emulator source:

* the shared-screen and stdin bridge (`android/shm-bridge.c`);
* the clock shift;
* the ARM code buffer is reserved inside the program, instead of at a fixed address that can
  overlap the heap on a real phone and crash it;
* a fix that lets the 2007 m3 kernel receive touch and key input (the emulator waited for a
  driver handshake that only newer kernels perform);
* build fixes for current compilers, Python 3, and a cross build for ARM.

`emulator/build.sh` downloads the emulator source and musl, applies the patch and rebuilds
`libemu.so`. The binary is linked against musl 1.1.24 because Android's seccomp filter only allows
the classic 32-bit system calls that bionic uses. musl is also adjusted so it never calls `link`,
`rmdir`, `chmod`, `chown`, `symlink`, `mknod`, `pause` or `accept`: Android kills an app process
for these and only allows their `*at` and `accept4` forms. The emulator locks its disk images
with `link()` at startup, so without this it stopped right after launch on Android 10.
Android also refuses hard links in an app's own storage, so the patch makes the emulator's file
lock fall back to creating the lock file exclusively (`O_CREAT|O_EXCL`); without it the first
start failed with "Could not write hardware.ini to (null)".

## Getting the system images

The images belong to Google and aren't in this repository. In the app, tap a version and pick
**Download**. It tries each source in turn and lists what went wrong with each one that failed:

* for m3 and 1.1, first the [AndroidClassic](https://github.com/sys-rom/AndroidClassic) release,
  which carries Google's original m3 and 1.1 images. One download installs both versions;
* then the original SDK zips in Google's archive (`dl.google.com/android/archives/…`). Google's
  [SDK archive page](https://developer.android.com/sdk/older_releases) marks the m3 rc22a/rc37a,
  m5 and 0.9 SDKs as no longer available; 1.0, 1.1 and 1.5 are still listed.

Only the four image files are kept.
* **Import a zip with the images…**: any zip that contains `kernel-qemu`, `ramdisk.img`,
  `system.img` and (optionally) `userdata.img`, such as an old SDK zip you already have.

## Build

```bash
./build-app.sh classic EarlyAndroid.apk     # MIN_SDK 26 (Android 8.0)
classic/emulator/build.sh                   # only to rebuild libemu.so
```

## Limits

* It needs a phone that can still run 32-bit ARM apps. Most phones up to about 2022 can, the
  Galaxy S9 included. Some newer phones (for example Pixel 7 and later) are 64-bit only and will
  refuse to install the app.
* The first boot of a version optimises its whole system (dexopt) and takes a few minutes. Later
  boots are faster.
* There is no sound, and no camera, GPS or phone calls. The Camera app of these releases shows
  the test pattern of Google's fake emulator camera. The images have no driver that could take
  the phone's real camera or microphone.
* If the app crashes, the main menu shows the reason the next time you open it, with a Share
  button. If the emulator stops early, its last output is shown.
* Maps, Market and Google sign-in in these releases talk to servers that no longer exist.
