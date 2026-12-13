# Early Android

An Android app that boots the first Android releases on your phone, from the **m3 beta of
November 2007** to **1.5 Cupcake**, using Google's original kernels and system images. Each version
appears inside a phone of its era, drawn from scratch:

| Version | Date | Phone frame |
|---|---|---|
| m3 (m3-rc20a) | Nov 2007 | red 2007 SDK-style phone with d-pad and thumb keyboard |
| m5 (m5-rc15) | Feb 2008 | same red phone (not tested yet) |
| 1.0 | Sep 2008 | black slider with trackball, Call/Home/Menu/Back/End and a keyboard you can show or hide |
| 1.1 Petit Four | Feb 2009 | same slider |
| 1.5 Cupcake | Apr 2009 | white touch phone with Home/Menu/trackball/Back/Search and Call/End |

You can also pick **Android alone** to fill the screen with Android and a slim row of keys.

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
* a fix that lets the 2007 m3 kernel receive touch and key input (the emulator waited for a
  driver handshake that only newer kernels perform);
* build fixes for current compilers, Python 3, and a cross build for ARM.

`emulator/build.sh` downloads the emulator source and musl, applies the patch and rebuilds
`libemu.so`. The binary is linked against musl 1.1.24 because Android's seccomp filter only allows
the classic 32-bit system calls that bionic uses.

## Getting the system images

The images belong to Google and aren't in this repository. In the app, tap a version and pick:

* **Download: Google SDK …** reads the original SDK zip from Google's archive
  (`dl.google.com/android/archives/…`). Only the four image files are kept.
* **Download: Android Classic package** (m3 and 1.1 only) reads the same Google images from the
  [AndroidClassic](https://github.com/sys-rom/AndroidClassic) release.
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
* There is no sound, and no camera, GPS or phone calls.
* Maps, Market and Google sign-in in these releases talk to servers that no longer exist.
