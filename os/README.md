# PettyOS System for Android Emulator

Double-click [Open PettyOS System.command](<../Open PettyOS System.command>) at the project root. Leave the Terminal window open until the emulator closes. Initial setup takes longer than subsequent cold boots. When setup completes, swipe down in the room to open Control center. The system preview uses port 5584 and keeps its own virtual device under `.work/os/avd/`. Closing the virtual phone preserves your settings.

The built image lives at `.work/os/image/system.img` alongside the kernel, vendor image, boot metadata and SDK notices. Keep the directory together. It targets Android Emulator on Apple silicon. Physical phones require device-specific builds. Use test accounts and data only. This development image uses a userdebug SDK base with a 2025-07-05 patch level, a local emulator signing key and the Android debug signing identity for the APK. It has no Google Play services or OTA updates.

## What changed

- The base is the Android 16 default ARM64 SDK image revision 2, built from AOSP. The build reuses its kernel, framework, Android Settings, SystemUI and WebView.
- [build.py](build.py) checks the downloaded archive and AOSP avbtool against pinned SHA-256 values. It expands the product filesystem into free space in the emulator's dynamic partition layout. It installs the ARM64 APK at `/product/app/PettyOS/PettyOS.apk`, adds the boot animation and wallpaper, and sets the product name displayed as PettyOS One. The script rebuilds the product hash tree and boot metadata, checks the signed product image and updates the emulator's boot parameters. The original SDK image stays separate.
- [Boot.swift](Boot.swift) draws the wake and idle animation frames. [lock.png](lock.png) is a clean capture from the project's 3D renderer. Android manages the clock, lock security, PIN prompts and notifications.
- [first-boot.sh](first-boot.sh) verifies the emulator identity and provisions the Home role, swipe lock, compact clock and Petty controls tile once. It records completion in the virtual device directory. You can switch to Quickstep in Home app settings. Android's tile editor can add or remove Petty controls.
- The [system variant](../app/src/petty/) provides a Settings entry, controls, a Quick Settings service and optional puppy reminders. The ordinary launcher build retains its own behavior and permissions. Android stores device settings. Puppy care and sound preferences stay in the app. The emulator sets rotation back to automatic on launch.
- Care reminders start disabled. In **Settings → Your puppy**, turning them on requests Android notification permission and schedules a persisted job approximately every six hours. It posts at most one quiet alert when an awake puppy's fullness, energy or joy falls below 35%. Turn reminders off to cancel the job and clear the alert.

## Three-button navigation

The Android 16 emulator uses Quickstep to draw the navigation buttons. The [navigation overlay](navigation/res/xml/navigation.xml) replaces the three icons and their light and dark colors. Android keeps the original touch targets, accessibility labels and navigation actions. Switching to gesture navigation hides the three buttons.

[Navigation.kt](../app/src/main/java/dev/pettyos/home/Navigation.kt) lets the room and other PettyOS screens extend behind the controls. Other apps control their own bar backgrounds. The standalone launcher uses the icon shapes provided by the device.

To change an icon, edit the [vector drawables](navigation/res/drawable/), close the emulator and rebuild the system image. Run `./os/check.sh` after boot to verify all three resources.

## Phone integration

First boot assigns the Phone role to PettyOS on the project emulator. [PuppyCalls](../app/src/main/java/dev/pettyos/home/PuppyCalls.kt) binds to Android Telecom as the in-call UI. Android handles the ringtone. The app does not maintain a separate call log. The two ends of a single paw slider control the current ringing call only.

To test the ringtone and paw slider from the device, open **Petty Settings → Developer Mode**, turn it on and choose **Test incoming call** or **Lock screen preview**. This local preview runs independently of Telecom. See [test instructions](../README.md#test-an-incoming-call).

For a full Android Telecom test with the system emulator running, use `adb -s emulator-5584 emu gsm call 6505550123`. Check the state with `adb -s emulator-5584 emu gsm list`. Use the on-screen controls or end the simulation with `adb -s emulator-5584 emu gsm cancel 6505550123`.

## Settings theme

[SettingsLayout.kt](../app/src/petty/java/dev/pettyos/home/SettingsLayout.kt) switches from stacked navigation to two panes when at least 620 dp of content width is available. [SettingsCatalog.kt](../app/src/petty/java/dev/pettyos/home/SettingsCatalog.kt) defines the categories, search terms and Android destinations. Network and battery information refreshes when the screen resumes. [SettingsTheme.kt](../app/src/petty/java/dev/pettyos/home/SettingsTheme.kt) draws the icons, warm background and paw details around the [puppy artwork](../art/Settings-puppy.md). Android system screens opened from these rows keep their native appearance.

## Rebuild on an Apple silicon Mac

Use an Android SDK with its license accepted, Platform 36.1, Build Tools 36.0.0, platform-tools, and Android Emulator. The tested emulator is 37.3.10. The build uses JDK 21, Python 3.11 or newer, Swift with AppKit, OpenSSL and Homebrew with gettext. If e2fsprogs is missing, the build downloads and unpacks its Homebrew bottle in the project. It does not mount disk images or need administrator access. Allow about 10 GB for a fresh build and temporary files.

Close the system emulator before rebuilding. From the repository root run

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew test lintDebug lintPetty assembleDebug
./os/build.sh
./Open\ PettyOS\ System.command
```

The build downloads the [Android SDK image](https://dl.google.com/android/repository/sys-img/android/arm64-v8a-36_r02.zip) and [AOSP avbtool](https://android.googlesource.com/platform/external/avb/+/refs/tags/android-16.0.0_r1/avbtool.py) on its first run. Keep the signing key, virtual device and downloaded SDK files local. Changing the SDK revision requires reviewing the partition offsets, sizes and boot metadata in the builder.

## Verify a running preview

After boot, run `./os/check.sh` from a second Terminal window. The checks are read-only. The script reports the current Home role and Quick Settings list so you can see any personal changes.

For a hands-on persistence check, change brightness and bark sound in Control center. Close the virtual phone, reopen it with the same command and swipe up to unlock. Reopen Control center and compare both values. To check notifications, turn on Care reminders, allow the Android prompt, then open the notification shade. Turn reminders off to cancel them.

A full platform source build is a separate step requiring a [Linux AOSP build environment](https://source.android.com/docs/setup/start/requirements). This local builder creates a customized emulator image from SDK binaries and the project's compiled software.
