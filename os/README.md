# PuppyOS System for Android Emulator

Follow the [Mac prerequisites](#rebuild-on-an-apple-silicon-mac), then double-click [Open PuppyOS System.command](<../Open PuppyOS System.command>) at the project root. Keep Terminal open until you close the emulator. First launch builds the image and sets up the device. Later launches preserve your settings.

The preview runs on Apple silicon and uses port `5584`. The virtual device lives in `.work/os/avd/`. Keep `.work/os/image/system.img` with its kernel, vendor image, boot metadata and SDK notices. Physical phones require device-specific builds.

**Use test accounts and data only.** The image uses a local emulator signing key and the Android debug signing identity. Run `./os/check.sh` after boot to see the base image’s Android security patch level.

## Android base image

[build.py](build.py) selects the base each time you rebuild. The launch script reuses an existing PuppyOS image until you rebuild it.

| Available SDK image | What the builder uses |
| --- | --- |
| `$ANDROID_HOME/system-images/android-36/google_apis_playstore/arm64-v8a/system.img` | The installed Google Play image, preserving its bundled Google apps and services. The builder repacks the product partition as EROFS. |
| No Google Play image at that path | The [Android 16 AOSP ARM64 image, revision 2](https://dl.google.com/android/repository/sys-img/android/arm64-v8a-36_r02.zip). The builder downloads and verifies the archive on first use and expands the ext4 product partition. |

Both paths leave the SDK image intact. The builder installs the ARM64 APK at `/product/priv-app/PuppyOS/PuppyOS.apk`, adds the [privileged permission allowlist](privapp-permissions-puppyos.xml), overlays, boot animation and wallpaper, and sets the model name to **PuppyOS One**. It rebuilds and verifies the signed product image and updates the boot metadata.

## What the system adds

- [Boot.swift](Boot.swift) uses [BootPuppy.metal](BootPuppy.metal) on the Mac to animate the [Settings portrait](../app/src/main/res/drawable-nodpi/settings_puppy.png). Android plays the rendered PNG frames. Run `swift os/Boot.swift .work/boot-preview` from the repository root to preview the wake and idle sequences before rebuilding.
- The [SystemUI overlay](lockscreen/res/xml/lockscreen.xml) adjusts the lock screen clock over [the sleeping portrait](lock.png). Android manages unlocking, PIN prompts and notifications.
- [first-boot.sh](first-boot.sh) verifies the emulator identity, assigns the Home and Phone roles, sets up the TV’s companion association and configures swipe unlock, a 24-hour clock and the Puppy controls tile. It attempts to grant YouTube notification permission if installed. The script records completion in the virtual device directory, so rebuilding the image alone does not rerun setup.
- The [system variant](../app/src/puppy/) includes Puppy Settings, Control center, the Quick Settings tile and optional care reminders. The emulator resets auto-rotate at startup. The wall clock format and weather city have separate [wall display settings](../README.md#lights-curtains-and-wall-displays).
- The [living room TV](../README.md#on-the-living-room-tv) can show a supported Android YouTube app using a virtual display. Without a supported app or the system streaming permission, the launcher uses Android System WebView. The standalone APK uses the web player and requests no privileged TV permissions.
- **Puppy Settings → Your puppy → Care reminders** requests notification permission and schedules a check about every six hours. It posts at most one quiet alert when an awake puppy’s fullness, energy or joy falls below 35%. Turn reminders off to cancel the job and clear the alert.

## Three-button navigation

The Android 16 emulator uses Quickstep to draw the navigation buttons. The [navigation overlay](navigation/res/xml/navigation.xml) replaces the three icons and their light and dark colors. Android keeps the original touch targets, accessibility labels and navigation actions. Switching to gesture navigation hides the three buttons.

[Navigation.kt](../app/src/main/java/dev/puppyos/home/Navigation.kt) lets the room and other PuppyOS screens extend behind the controls. Other apps control their own bar backgrounds. The standalone launcher uses the icon shapes provided by the device.

To change an icon, edit the [vector drawables](navigation/res/drawable/), close the emulator and rebuild the system image. Run `./os/check.sh` after boot to verify all three resources.

## Phone integration

First boot assigns the Phone role to PuppyOS on the project emulator. [PuppyCalls](../app/src/main/java/dev/puppyos/home/PuppyCalls.kt) binds to Android Telecom as the in-call UI. Android handles the ringtone. The app does not maintain a separate call log. The two ends of a single paw slider control the current ringing call only.

To test the ringtone and paw slider from the device, open **Puppy Settings → Developer Mode**, turn it on and choose **Test incoming call** or **Lock screen preview**. This local preview runs independently of Telecom. See [test instructions](../README.md#test-an-incoming-call).

For a full Android Telecom test with the system emulator running, use `adb -s emulator-5584 emu gsm call 6505550123`. Check the state with `adb -s emulator-5584 emu gsm list`. Use the on-screen controls or end the simulation with `adb -s emulator-5584 emu gsm cancel 6505550123`.

## Settings theme

[SettingsLayout.kt](../app/src/puppy/java/dev/puppyos/home/SettingsLayout.kt) switches from stacked navigation to two panes when at least 620 dp of content width is available. [SettingsCatalog.kt](../app/src/puppy/java/dev/puppyos/home/SettingsCatalog.kt) defines the categories, search terms and Android destinations. Network and battery information refreshes when the screen resumes. [SettingsTheme.kt](../app/src/puppy/java/dev/puppyos/home/SettingsTheme.kt) draws the icons, warm background and paw details around the [puppy artwork](../art/Settings-puppy.md). Android system screens opened from these rows keep their native appearance.

## Rebuild on an Apple silicon Mac

Use an Android SDK with its license accepted, Platform 36.1, Build Tools 36.0.0, platform-tools, and Android Emulator. The tested emulator is 37.3.10. The build uses JDK 21, Python 3.11 or newer, Swift with AppKit, OpenSSL and Homebrew with gettext. The build script fetches missing filesystem tools through Homebrew and unpacks them under `.work/os/`. These include e2fsprogs, erofs-utils, lz4 and xz. You can point `E2FSPROGS` and `EROFS_TOOLS` at existing tool directories. Allow about 10 GB for the build and temporary files, plus room for the virtual device.

Close the system emulator before rebuilding. Run these commands from the repository root.

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME="$HOME/Library/Android/sdk"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
./gradlew test lintDebug lintPuppy assembleDebug
./os/build.sh
./Open\ PuppyOS\ System.command
```

On first use, the builder downloads [AOSP avbtool](https://android.googlesource.com/platform/external/avb/+/refs/tags/android-16.0.0_r1/avbtool.py). It checks that tool and the optional AOSP archive against pinned SHA-256 values. Keep the signing key, virtual device and SDK files local. Changing the SDK revision may require changes to partition offsets, sizes or boot metadata.

## Verify a running preview

After boot, run `./os/check.sh` from a second Terminal window. The checks are read-only. The script reports the current Home role and Quick Settings list so you can see any personal changes.

For a hands-on persistence check, change brightness and **Puppy sounds** in Control center. Close the virtual phone, reopen it with the same command and swipe up to unlock. Reopen Control center and compare both values. To check notifications, turn on Care reminders, allow the Android prompt, then open the notification shade. Turn reminders off to cancel them.

A full platform source build is a separate step requiring a [Linux AOSP build environment](https://source.android.com/docs/setup/start/requirements). This local builder creates a customized emulator image from SDK binaries and the project's compiled software.
