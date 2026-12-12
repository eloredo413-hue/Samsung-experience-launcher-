# Samsung Experience Home 10.0 for the Galaxy S9 (Android 10 / One UI 2.5)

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
* This is a 2018 Android 9 beta build. Some Samsung framework (`sem*`) calls may have changed in One UI 2.5. If it crashes, run `adb logcat -b crash` and open an issue with the stack trace.

Optional: `adb shell pm grant com.sec.android.app.launches android.permission.WRITE_SECURE_SETTINGS`
lets the settings that use it work, because it is a development permission that adb can grant.
