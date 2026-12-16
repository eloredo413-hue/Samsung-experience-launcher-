# Early Android

An Android app that boots the first Android releases on your phone, from the **m3 beta of
November 2007** through the m5 and 0.9 betas to **1.5 Cupcake**, using Google's original kernels and system images.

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
| m5 (m5-rc15) | Feb 2008 | not tested; Google removed the m5 SDK and no copy has been found. Download tries the Internet Archive; otherwise import the zip |
| 0.9 beta | Aug 2008 | tested; images from a GitHub copy of the Windows SDK, MD5 matches Google's |
| 1.0 | Sep 2008 | not tested yet |
| 1.1 Petit Four | Feb 2009 | tested |
| 1.5 Cupcake | Apr 2009 | boots here (x86 build of the same emulator); camera tested |
| 3.0 Preview (Honeycomb beta) | Jan 2011 | boots here; 1280 x 800 tablet, landscape |
| 3.0 Honeycomb | Feb 2011 | boots here; the first start shows "Launcher has stopped" once (tap Force close) |
| 4.0 Ice Cream Sandwich (4.0.2) | Oct 2011 | boots here; ARMv7 CPU; Nexus S style keys. There was no public beta of Android 4 |

"Tested" means it booted to the home screen and responded to touch, keys and the terminal in
the same emulator code built for a PC. On a phone it hasn't been run yet; see Limits.

## How it works

It isn't a mock-up. `lib/<abi>/libemu.so` is the Android SDK emulator itself (SDK tools r20:
QEMU with Google's goldfish virtual board and an ARM926 CPU), built as a static Linux executable
for both kinds of phone CPU:

* `arm64-v8a`: 64-bit phones. Android installs this one on any 64-bit phone, and it is the only
  one 64-bit-only phones (Galaxy S24, Pixel 7 and later) can run. The 2012 emulator had no code
  generator for 64-bit ARM, so this project adds one (`tcg/aarch64` in `emulator/goldfish-r20.patch`):
  it turns the old Android's ARM code into ARMv8 code, with a fast TLB lookup for memory, direct
  branches between translated blocks, and calls into the emulator's C helpers.
* `armeabi-v7a`: 32-bit phones, using the emulator's own 32-bit ARM code generator.

The app runs it as a child process:

* **Screen**: the emulator copies the goldfish framebuffer into a shared, memory-mapped file
  (`EMU_SHM`). The app maps it and draws it inside the phone frame.
* **Input**: touches, keys and trackball rolls are sent as short text commands on the emulator's
  stdin (`EMU_INPUT`).
* **Terminal**: the emulator's shell serial port is a local TCP socket. The Terminal screen
  connects to it, which gives you Android's own root shell.
* **Clock**: these releases run in UTC, so the virtual clock is shifted by your time zone
  (`EMU_TZ_OFFSET`).
* **SD card**: each version gets its own FAT32 card image (64 MB to 2 GB). **Add music (MP3)**
  copies songs into its `Music` folder while that version is off (`FatDisk.java`), and the old
  Music app finds them at the next start.
* **Sound**: the emulator runs with `-audio wav` and `EMU_AUDIO`: its sound output goes into a
  ring buffer in a shared file (header `EAUD`, rate, channels, bits, size, bytes written), which
  `AudioOut` plays through the phone's speaker.
* **2011 releases**: 3.0 Preview, 3.0 and 4.0 come from Google's SDK repository
  (`dl.google.com/android/repository/`). They run with 512 MB and `-skin WxH`; 4.0's kernel is
  given a name ending in `-armv7`, which makes the emulator use a Cortex-A8 CPU. 4.0 is shown as a
  Nexus S style phone with Back, Home, Menu and Search keys (the emulator's hardware-key mode), and
  `ShellWatch` presses Home once it has booted, because a first boot can stay on the boot
  animation. They boot in about 35 s on a desktop CPU; on a phone expect several minutes. The
  period camera and keyboard are not used for them.
* **Camera**: `ShellWatch` follows the guest's `CameraService` log through the shell port, and
  `PhoneView` also looks for the stand-in camera's black-and-white pattern on screen. While
  the old Camera app shows its preview, the phone's back camera replaces the stand-in camera's
  checkerboard (only those colours are replaced, so the app's own buttons stay on top; where the
  app's translucent side menu lies over the stripes, the menu's colour and opacity are worked out
  from neighbouring stripe pairs and the camera is blended in behind it). The picture goes through
  a model of the phone the version ran on (`CameraFeed.Look`):

  | Versions | Phone | Camera |
  |---|---|---|
  | m3, m5 | Google Sooner (HTC EXCA 300) | 1.3 MP fixed focus, 1280 x 1024 photos, 10 fps QVGA-class preview, cool and grainy, strong fall-off and fringes |
  | 0.9 to 1.1 | HTC Dream / T-Mobile G1 | 3.2 MP autofocus, 2048 x 1536, warm and soft, about 1.5 s shutter lag |
  | 1.5 | HTC Magic | 3.2 MP autofocus, 2048 x 1536, cleaner colour, about 1.2 s shutter lag |

  The model covers: exposure that adapts slowly (a bright scene blows out for a moment), longer
  exposures and a slower preview in dim light, then sensor gain and its noise (with a column
  pattern in the shadows), and underexposure once the old sensor runs out; per-channel clipping
  of highlights; colour fringes and soft corners from the lens; autofocus hunting when the camera
  opens and when the shutter is pressed; a 16-bit preview; and photos rendered at the sensor's
  detail, sharpened and compressed like the phones' own JPEGs. The light level comes from the
  exposure time and ISO the phone's own camera reports. Photos are saved to Pictures/Early
  Android on the phone. The Terminal borrows the
  shell port while it is open.

m3 has neither a Camera nor a Music app. The music options appear only for versions whose system
image contains Music.apk (checked once after install); others say there is no music player.
0.9, 1.1 and 1.5 have both. 0.9 and 1.1 were tested: an MP3 copied onto the card played through the shared
sound buffer, and the camera preview, shutter and exit were all detected. On 1.5 (which logs
`startCameraMode` instead of `startPreview`) the camera preview, shutter and exit were detected too.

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
  m5 and 0.9 SDKs as no longer available; 1.0, 1.1 and 1.5 are still listed;
* for 0.9 beta, a [GitHub copy](https://github.com/johnhasani11236-hash/Android-0.9-beta) of the
  Windows and Mac SDKs (the Windows zip's MD5, `305031ad8335d1b6040bdd5a65349d6d`, is the one
  Google published);
* for m5, a search of the Internet Archive's uploaded items for a zip named like
  `…m5-rc15…` or `…m5-rc14…`, then its saved web copies of the original Google download (also
  tried for 0.9 as a last resort). No copy of the m5 SDK has been confirmed anywhere: the
  Download message lists what each source answered.

Prerelease builds that are lost and not offered: m3-rc22a and m3-rc37a (bug-fix updates of
m3-rc20a), m5-rc14 (the m5 before rc15, tried as an m5 fallback).

Only the four image files are kept.
* **Import a zip with the images…**: any zip that contains `kernel-qemu`, `ramdisk.img`,
  `system.img` and (optionally) `userdata.img`, such as an old SDK zip you already have.

## Build

```bash
./build-app.sh classic EarlyAndroid.apk     # MIN_SDK 26 (Android 8.0)
classic/emulator/build.sh                   # only to rebuild libemu.so (both ABIs; or: arm / arm64)
```

## Limits

* It runs on 32-bit and 64-bit ARM phones, including 64-bit-only ones such as the Galaxy S24.
  The 64-bit build was tested by booting Android 1.5 and 4.0 under an ARMv8 CPU emulator on a PC,
  not yet on a real 64-bit-only phone. Phones with x86 chips (a few Chromebooks and tablets) are
  not supported.
* The first boot of a version optimises its whole system (dexopt) and takes a few minutes. Later
  boots are faster.
* No microphone, GPS or phone calls. The camera is shown over the old Camera app rather than fed
  into it: the photo the old Android saves on its own SD card is still the stand-in camera's
  pattern; the real photo goes to the phone's gallery.
* If the app crashes, the main menu shows the reason the next time you open it, with a Share
  button. If the emulator stops early, its last output is shown.
* Maps, Market and Google sign-in in these releases talk to servers that no longer exist.
