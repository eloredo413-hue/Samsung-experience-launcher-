# Samsung Experience Home 10.0 for the Galaxy S9 (Android 10 / One UI 2.5)

> Also in this repository: [Early Android](classic/README.md), an emulator app that boots Android m3 (2007) to 1.5 inside phones of their era.

`patch.sh` turns the App Cloner build of **Samsung Experience Home 10.0.00.51**
(package `com.sec.android.app.launches`, originally `com.sec.android.app.launcher`)
into a plain third-party launcher APK for the Galaxy S9/S9+ on its final firmware
(Android 10, One UI 2.5).

This repository contains only the patch script. It does not contain Samsung's APK
or any code decompiled from it.

## What the patch changes

| Problem in the input APK | Fix |
|---|---|
| App Cloner 1.5.3 injected **AndHook**, a 2018 native ART hooking library, plus a `DefaultProvider` that starts it before the app. Hooks of this kind patch ART internals that changed in Android 10, which typically crashes the app at start. | Removes the provider, receiver and activity entries, the App Cloner metadata, the `com.applisto.*` and `andhook.*` code, and the native `libAK`, `libAKCompat` and `libappcloner` libraries. The launcher's own code never referenced them. |
| Encrypted `cloneSettings.json` was used only by App Cloner. | Removed. |
| Samsung's launcher writes protected system settings, reads Samsung-only content providers and force-stops apps. On Android 10 a normal app that tries this is killed with a `SecurityException`. | `compat/inject.py` routes those 164 call sites through generated wrappers (`sehome.compat.Safe`). Each wrapper catches the error, logs it under the tag `SEHomeCompat`, and returns a neutral value. |
| A crash can't be diagnosed without a PC. | A built-in crash reporter shows the error on screen with **Share crash report** and **Switch Home app** buttons. It also saves the report to `Android/data/com.sec.android.app.launches/files/crash.txt`. |
| The clone was signed with v1 only and the public AOSP test key. | Rebuilt, zipaligned, and signed with v2 and v3 signatures using a fresh debug key. |

These are kept as they were:
* The package name `com.sec.android.app.launches`, so the APK installs **next to** the stock One UI Home without replacing it.
* The renamed provider authorities and preference names.
* `targetSdk 27`, which keeps the most lenient hidden-API rules on Android 10.

## Build

```bash
./patch.sh path/to/com.sec.android.app.launches_10.0.00.51.apk
# -> out/SamsungExperienceHome-10.0.00.51-android10.apk
```

Requires Java 11+, Python 3 and curl. Apktool and uber-apk-signer are downloaded into `tools/`.

## Install

1. Uninstall any earlier `com.sec.android.app.launches` build first. Its signature is different, so the new APK cannot be installed over it.
2. `adb install -r out/SamsungExperienceHome-10.0.00.51-android10.apk`, or open the APK on the phone.
3. Go to Settings → Apps → Choose default apps → Home app → **Samsung Experience Home**.

## Known limitations (no patch can fix these)

The APK is no longer signed by Samsung and is installed as a user app, not as a system app. As a result:

* **Recents and gesture navigation stay with One UI Home.** Android 10 hands recents only to the system launcher. With full-screen gestures enabled, One UI 2.5 may also refuse a third-party home app or fall back to buttons.
* **Samsung-only permissions are not granted.** These include `WRITE_SECURE_SETTINGS`, `BIND_APPWIDGET`, `INTERACT_ACROSS_USERS`, `FORCE_STOP_PACKAGES`, Smart Switch/Samsung Cloud backup, Secure Folder and Bixby Home hooks. Features that need them may be greyed out or do nothing. Android asks you to allow widgets the first time you add one.
* This is a 2018 Android 9 beta build. Some Samsung framework (`sem*`) calls may have changed in One UI 2.5. If it still crashes, use **Share crash report** on the crash screen, or run `adb logcat -b crash`.

Optional: `adb shell pm grant com.sec.android.app.launches android.permission.WRITE_SECURE_SETTINGS`
lets the settings that use it work, because it is a development permission that adb can grant.

## Samsung Experience Home 9 (`sehome9/`)

The Samsung Experience 9 launcher itself (SE Home 9.0.15.105, the Galaxy S8/S9
Oreo version; it is on the Internet Archive) can be patched like the other apps,
with a home screen laid out as on Samsung Experience 9: the weather widget, the
Google search bar, Gallery, Calendar, Play Store and Camera, and a dock with
Phone, Contacts, Messages and Internet that opens the patched `.se` apps (Samsung Internet 7.2 comes from the system image of a Samsung Experience 9.5 ROM port on the Internet Archive).

```bash
OVERLAY=sehome9 ./patch-app.sh "Samsung Experience Home_9.0.15.105.apk" com.sec.android.app.launcher.se out/SamsungExperienceHome9.apk
```

It installs next to One UI Home and the SE Home 10 build. Choose it in Settings →
Apps → Choose default apps → Home app. Android asks before the launcher may add
the two widgets.

## Samsung Experience, all in one (`experience/`)

`./build-app.sh experience SamsungExperience.apk` builds one app with the
notification panel, the navigation buttons, the keyboard, the Samsung Experience 9
Recents screen and its shutdown prompt. It uses the sources of `panel/`,
`navbar/app/` and `keyboard/` (listed in `experience/sources`) and one
accessibility service for everything. Uninstall the separate Panel, Nav Bar and
Keyboard apps first; the app's home screen offers to.

- The nav bar darkens with the panel's dim when the panel is pulled down.
- Recents: cards stacked as on Samsung Experience 9, swipe sideways or tap X to
  close, CLOSE ALL, the split-screen button, and ⋮ for One UI's own Recents. Android
  10 does not give other apps the system's recent list, so the list is built from
  the apps the service sees open. Tapping a card starts the app while Recents is
  still on screen (Android 10 blocks apps that have no window showing from opening
  others); if the app still isn't in front, it is picked from One UI's own Recents.
- **Pictures of apps in Recents** (optional, in the app): turns on screen capture
  at a third of the screen size and keeps the last picture of each app, drawn on
  its card below the header as Samsung Experience did. Android shows its
  screen-sharing icon while this is on and asks again after each restart.
- After a restart the nav bar looks at what's on screen, so it shows the wallpaper
  on the home screen straight away, and tries again if the wallpaper isn't
  readable yet. In the app drawer it uses a darker dim fitted to a recording of
  the drawer, so it matches the bottom of the drawer.
- Shutdown prompt: shown over One UI's power menu (hold the side key). Tap, then
  tap again to confirm; the app then presses One UI's own Power off / Restart
  button, because only the system can turn the phone off. English menus only.

## Experience Panel (`panel/`)

This is a separate, original app. It shows a Samsung Experience-style notification panel when you swipe down from the top of the screen:
* a header with the time and date, plus a settings gear
* quick toggles: a row of six that expands to ten with labels
* a brightness slider
* notification cards with actions, swipe-to-dismiss and **Clear**
* light and dark themes

One UI's real panel is part of SystemUI, which can't be replaced without root. Instead, this app uses an accessibility service to put an invisible strip over the status bar, and a notification listener to read your notifications. On the lock screen it opens One UI's own panel, so notification contents stay private.

Build it with `panel/build.sh`, which writes `out/ExperiencePanel.apk`. It needs only Java; aapt2, the Android 10 SDK stubs and dx are downloaded into `tools/`. After installing, open **Experience Panel** and follow the four setup steps.

Android 10 doesn't let apps switch some settings directly. **Mobile data**, **Airplane mode**, **Location** and **Power saving** open their system pages instead. Wi-Fi, Bluetooth, Sound, Flashlight, Auto rotate and Do not disturb switch directly.

## Experience Keyboard (`keyboard/`)

This is an original keyboard app in the Samsung Experience style:
* white rounded keys on a light grey background, with darker grey function keys
* the long-press symbol shown in each key's corner, and a pop-up preview of the key you press
* a top bar with emoji, settings, a 123 number pad and a hide button
* two symbol pages (1/2, 2/2), and number and phone pads for number fields
* an Enter key that changes to Go, Search, Send, Next or Done to match the app
* Shift and caps lock, auto-capitalise, double-space for a full stop, hold Delete to repeat
* light and dark themes, plus an optional number row

Build it with `./build-app.sh keyboard ExperienceKeyboard.apk`.

## Navigation buttons (`navbar/`)

`navbar/make_icons.py` draws Samsung Experience-style Recents, Home and Back buttons as 192 px PNGs, in white and in black. They're for **Good Lock → NavStar → Navigation buttons → Custom**, which is Samsung's own way to change the real nav bar's icons on One UI 2.5.

### Experience Nav Bar app (`navbar/app/`)

An accessibility service that draws a Samsung Experience-style Recents · Home · Back bar and presses the buttons with `performGlobalAction`. Long-press Home for the assistant and Recents for split screen.

- **With One UI on navigation buttons (recommended):** the bar is drawn exactly over One UI's own bar (same size; on the side in landscape). Apps keep their space above it, it hides with the system bar in full-screen apps, and Back turns into a down arrow while the keyboard is open.
- **With full screen gestures:** it sits at the bottom on top of apps and hides while the keyboard is open.
- **Home screen:** the bar shows the wallpaper behind it with white buttons (needs the storage permission to read the wallpaper).

Options: dark bar, Back on the left, vibration.

Build: `navbar/app/build.sh` → `out/ExperienceNavBar.apk`.

## Other Samsung apps (`patch-app.sh`)

```sh
./patch-app.sh <samsung-app.apk> <new.package.name> [out.apk] [--light]
# e.g. ./patch-app.sh gallery.apk com.sec.android.gallery3d.se out/SE-Gallery.apk
#      ./patch-app.sh music.apk - out/SE-Music.apk --light   # keep the package name
```

Samsung's own apps are system apps on the S9, so an older version can't replace them without root. `patch-app.sh` makes a copy that installs next to the One UI version (`compat/clone.py`):

- gives the app a new package name and renames its content provider authorities and declared permissions, in the manifest, string resources and code;
- points code that names its own package at the new one;
- makes every `<uses-library>` optional and drops split-APK requirements;
- routes Settings/ContentResolver/WallpaperManager calls through the same Android 10 safety wrappers as the Home app (`compat/inject.py --generic`);
- catches SecurityException when the app starts or binds another app's service (Samsung protects many), on any Context subclass;
- adds a crash reporter (`compat/appcrash/*.java`, compiled to `compat/smali-app`) that shows the crash trace with a Share button. Its process skips the app's own `Application.onCreate`, so apps that crash while starting can still report.
- keeps that crash screen in front: the app's own calls to `Thread.setDefaultUncaughtExceptionHandler` (analytics and map libraries make many) go through `AppCrash.setDefault`, and the reporter is also installed from the app's Application class so its other processes are covered;
- asks for the app's runtime permissions the first time it opens (built-in apps never ask, because the system grants them), and turns "make this the default SMS app" requests into Android 10's role request;
- if the build fails because a layout uses a framework resource that is private in the stock SDK, rewrites it to the `@*android:` form and builds again.

SE 9-era builds of Contacts/Phone, Clock, My Files, Email and Camera are on the Internet Archive's APK collection (items named like `com-samsung-android-contacts-3-8-20-13-...`).

- wraps every call into Samsung's own system code (`com.samsung.android.*`, `com.sec.*`, `com.android.internal.*` and Samsung's `sem…` methods on Android classes) that isn't part of the app itself: a class or method that changed between Android 8 and 10 is skipped instead of crashing the app;

Use `-` as the package name to keep it (for apps that aren't preinstalled, such as Samsung Music) and `--light` to add only the crash reporter and the service guards.

Apps that need Samsung's platform signature (Settings, SystemUI) or the phone's camera HAL (Camera) can't be made to work this way.
