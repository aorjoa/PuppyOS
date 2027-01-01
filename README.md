# PuppyOS

PuppyOS turns your Android home screen into a 3D living room shared with a puppy. Stroke her ears, tap the floor to call her over, or flick the orange ball for a game of fetch. The coral desk phone opens the dialer, and the TV across from the sofa plays YouTube.

<p align="center">
  <img src="docs/images/home.png" width="30%" alt="The puppy waiting on a blue rug beside her orange ball">
  <img src="docs/images/settings.png" width="30%" alt="Puppy Settings with Developer Mode selected">
  <img src="docs/images/incoming-call.png" width="30%" alt="Simulated call with a ringing desk phone and a green and red paw slider">
</p>

## Choose a build

| Build | Where to run it | What you get |
| --- | --- | --- |
| [PuppyOS System](#run-the-system-preview) | Android Emulator on an Apple silicon Mac | Android 16 with the launcher preinstalled, Puppy Settings, Control center, themed navigation and call previews |
| [Standalone launcher](#build-and-install-the-standalone-launcher) | Android 10 or later with OpenGL ES 3.0 | The interactive room, puppy care, app drawer, web TV and optional phone interface |

Both builds include the [3D scene](app/src/main/assets/puppy.glb). Puppy care and room controls work offline. You’ll need internet access for [live weather and air quality](#lights-curtains-and-wall-displays) and [YouTube](#watch-youtube-with-the-puppy).

## Run the system preview

Check the [Mac build prerequisites](os/README.md#rebuild-on-an-apple-silicon-mac) first. You’ll need JDK 21, the Android SDK, macOS build tools and space for the image and virtual device.

```sh
git clone https://github.com/aorjoa/PuppyOS.git
cd PuppyOS
./Open\ PuppyOS\ System.command
```

The first launch builds the preview using your installed Android 16 ARM64 Google Play image if available. Otherwise it downloads the [AOSP image](os/README.md#android-base-image). Leave Terminal open while the emulator runs. Later launches reuse the image and your virtual device. After changing the app, assets or system overlays, close the emulator and run `./os/build.sh` before launching again.

**Use test accounts and data only.** The preview uses local development keys. Its security patch level and bundled Google apps depend on the base image.

### First things to try

1. **Swipe up to unlock.** The sleeping portrait fades into the room as the puppy gets up. If you put her down for a nap, she keeps sleeping until you wake her or the nap ends.
2. **Swipe down on an empty part of the room** for Control center. Adjust brightness, volume, auto-rotate or **Puppy sounds**. Pull down from the top edge for Android notifications and the **Puppy controls** tile.
3. **Swipe up in the room and tap Settings.** Open **Your puppy** for the unlock greeting, sounds and optional care reminders. Open **Developer Mode** to [test an incoming call](#test-an-incoming-call).

In three-button mode, the bone arrow is **Back**, the paw is **Home** and the heart cards are **Recents**. The room extends behind the [navigation buttons](os/README.md#three-button-navigation). The standalone launcher keeps your device’s icons.

Puppy Settings shows categories and details side by side on wider screens. Search for **VPN**, **screen timeout** or **bark** to bring a matching option to the top of its category. Choose **All Android settings** for the full device settings.

## Controls

Start camera and app drawer swipes on an empty part of the room. Swiping on the puppy strokes her fur, and swiping on the ball throws it.

| Gesture | Result |
| --- | --- |
| Tap the puppy | Pat her where she stands, or wake her from a nap |
| Stroke her head, ears, back or tail | A 3D hand follows your finger as she leans in, twitches an ear or wags her tail |
| Tap a front paw | She looks down and lifts that paw |
| Hold still on the puppy | Open the [care menu](#puppy-care) |
| Tap an open spot on the floor | A ripple marks where she’ll walk |
| Flick up from the orange ball | Throw it left, right or straight ahead |
| Tap the ball or choose **Play** | Make a preset throw |
| Drag sideways across the room | Turn the camera around the puppy |
| Swipe up in the room | Open the app drawer |
| Tap the wall switch | Adjust the [lights and curtains](#lights-curtains-and-wall-displays) |
| Tap a display above the TV | See the clock, air quality and three-day forecast |
| Hold the TV screen | Open the [TV menu](#on-the-living-room-tv) |
| Tap the coral desk phone | Open [Puppy phone](#puppy-phone) |
| Press **Back** in the room | Reset the camera |

### Puppy care

Hold the puppy to see her fullness, joy and energy. Tap **Feed**, **Play** or **Sleep** on the three gauges. **Feed** sends her to the paw-print bowl beside the red telephone cabinet. She empties the bowl in three bites. Tap the bowl or choose **Feed** again to refill it and call her over. The smaller buttons let you ask her to **Sit**, **Stand**, **Run** or **Bark**, or toggle puppy sounds.

- **Petting.** Rub an ear or brush her tail. Each pat or continuous stroke adds joy once. With sound on, you’ll hear soft pants, chuffs and yips. Choose **Sit** and she’ll stay seated for petting until you select **Stand** or start another activity.
- **Exploring.** Left alone, she wanders between spots in the room and pauses to look around. The camera follows her. Tap her to stop for a pat, tap the floor to redirect her, or choose **Run** to start exploring right away.
- **Fetch.** Drag the ball to lift it, then flick farther or faster for a stronger throw. She chases the bouncing ball, picks it up and drops it on the rug. Throw again from wherever it rolls to a stop. If the ball is out of sight, use **Play**.
- **Sleep.** She curls up on the rug for a two-hour nap. Tap her or choose **Wake** to end it early. She also takes short rests on her own.

Care is saved locally and updated for elapsed time when you return. In the system preview, **Puppy Settings → Your puppy → Care reminders** enables a quiet check about every six hours. Reminders skip naps.

### Lights, curtains and wall displays

Find the switch on the cream wall between the bookcase and the sideboard. Tap **Ceiling** or **Lamp** to change one light, or **All Lights** to change both. Use **Open**, **Close** or the slider to adjust the curtains. The room remembers these settings.

Tap any of the three displays above the TV for air quality, the device clock, current weather and a three-day forecast. Tap **Refresh** to update the readings. In the system preview, choose **Display settings** or **Puppy Settings → Wall displays** to pick a preset city and switch between 12-hour and 24-hour time.

Both builds select an initial city from the device time zone, with Bangkok as the fallback. While Home is active, it checks every 15 minutes for stale data. To refresh the readings, PuppyOS sends the preset city’s coordinates to [Open-Meteo](https://open-meteo.com/). It doesn’t request device location. Offline, the displays show cached readings or, before the first successful refresh, sample values.

## Puppy phone

From the starting view, drag left about half the width of the screen. Tap the coral phone on the cabinet beside the vases, or open **Apps → Puppy phone**. Hold zero for a plus sign or hold delete to clear the number. Press **Call** to dial.

An incoming call on Home turns the camera toward the shaking handset. Golden sound waves and a glowing paw pulse even in silent mode. Drag the **green paw right** to answer or the **red paw left** to decline. Release early and the paw springs back. Android manages the ringtone. Tap the call notification to return from another app.

The emulator uses a simulated cellular network and cannot call a real phone. On a standalone installation, select PuppyOS as the default phone app to use the custom incoming screen. You can change this in **Android Settings → Apps → Default apps → Phone app**.

### Test an incoming call

In the system preview, open **Puppy Settings → Developer Mode** and enable **Developer Mode**. It’s separate from Android developer options.

1. Choose **Test incoming call** to ring the desk phone or **Lock screen preview** to try the full-screen layout. Turn off **Play ringtone** first for a silent test.
2. Answer and tap **End test**, decline, or press **Back** while ringing to cancel.
3. Check **Last test** for the result. Ringing stops after 30 seconds and a connected preview ends after one minute.

The preview uses a sample number, leaves the microphone off and creates no call history. For a test through Android Telecom, see the [emulator commands](os/README.md#phone-integration).

## Watch YouTube with the puppy

### On the living room TV

Turn toward the TV opposite the sofa. Hold the TV screen and choose **YouTube** to browse. To send a video from YouTube, choose **Share → Watch on PuppyOS TV**. During playback, hold the screen again to choose **Fullscreen**, **Room View**, **YouTube** or **Turn off**.

The system preview can run a supported YouTube app inside the TV using a virtual display. Tap outside the focused TV to keep it playing in the room. Tap the TV to focus it again. The standalone launcher and system images without a supported app use the web player.

### Above the puppy

Swipe up and choose **Apps → YouTube** to open [YouTube’s mobile site](https://m.youtube.com/) above the room. You can still pet the puppy, throw the ball and turn the camera. Puppy sounds are muted while the panel is open.

- Tap the four corners to expand or shrink the panel. The arrow out of a square opens the current page in the YouTube app or browser.
- Choose **Paste link** to open a copied video URL. The launcher reads the clipboard only when you tap that button. Shared and pasted links support watch, Shorts, live, embed and youtu.be URLs with optional start times such as `?t=1m15s`.
- **Play here** uses [YouTube’s embedded player](https://developers.google.com/youtube/iframe_api_reference) for videos that allow embedding. If playback is unavailable, use **Open YouTube**.
- **Back** exits full screen or returns to the previous page. Closing the panel or pressing **Home** stops panel playback. Switching apps pauses it.

Web playback requires internet access and Android System WebView. The web TV and the panel each use a WebView profile separate from the installed app. YouTube and WebView may store site data. No YouTube Data API key is required.

## Build and install the standalone launcher

Use JDK 21, Android SDK Platform 36.1, Build Tools 36.0.0, platform-tools and the included Gradle wrapper. The app targets Android 16 and supports Android 10 or later with OpenGL ES 3.0. It uses Vulkan on devices advertising Vulkan 1.3.

Run these commands from the repository root. The example paths assume Homebrew and Android Studio on an Apple silicon Mac. Adjust them to match your JDK and SDK.

```sh
export JAVA_HOME="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
./gradlew testDebugUnitTest lintDebug assembleDebug
```

With one test device connected, install and open the launcher.

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n dev.puppyos.home/.HomeActivity
```

Tap **Set PuppyOS as Home**, select PuppyOS and confirm in Android. To switch back, swipe up in the room, tap **Home app** and choose your previous launcher. Home supports Direct Boot and waits for Android to unlock user storage before loading private care data and enabling interaction.

If you already have a virtual device named `PuppyOS_Launcher_API36`, [Open PuppyOS.command](<Open PuppyOS.command>) starts it with separate storage from the system preview. Install the launcher APK there using the same commands.

## Edit the 3D scene

Open [Puppy.blend](art/Puppy.blend) in Blender 5.3. Select the **Puppy** armature and choose an action in the Action Editor. The portrait camera and lights are set up for a Cycles preview. The [petting hand](art/hand.py) is hidden in the default preview and included in the Android export.

The renderer uses 14 actions. `SitDown` leads into a nine-second `Sit` loop and plays backward to stand. `Settle` leads into an 18-second `Sleep` loop with five breaths and plays backward to wake. The app advances `Run` by distance traveled. The remaining actions are `Idle`, `Pet`, `Feed`, `Play`, `Stretch`, `Bow`, `Sniff`, `Shake` and `Bark`.

For a dog-only export, select the Puppy armature and its children, excluding the toy props. Use the active vertex color and base color texture settings from [build_scene.py](art/build_scene.py).

### Regenerate and verify the scene

The checked-in GLB is ready to package. **Save any manual edits separately** before running the generator from the repository root. It overwrites the Blender file, Android GLB and collision data.

```sh
/Applications/Blender.app/Contents/MacOS/Blender --background --factory-startup --python-exit-code 1 --python art/build_scene.py
```

After rebuilding the scene, check the seated pose, resting pose and breathing loop. The chin check verifies that the lower jaw stays connected to both the cheek and the lip during movement.

```sh
/Applications/Blender.app/Contents/MacOS/Blender --background art/Puppy.blend --python-exit-code 1 --python art/check_sit.py --python art/check_sleep.py --python art/check_chin.py
```

### How the scene works

- [room.py](art/room.py) builds the room and writes [room.csv](app/src/main/assets/room.csv). Each row names a box and gives its minimum and maximum corners in room coordinates (right, depth, height). The first row defines the room. The others describe furniture and touch targets. Update these bounds when moving objects, regenerate the scene and rerun the unit tests.
- [RoomPath.kt](app/src/main/java/dev/puppyos/home/RoomPath.kt) plans routes around furniture. Its grid approximates the puppy’s width, so fur can overlap soft edges. [Fetch.kt](app/src/main/java/dev/puppyos/home/Fetch.kt) handles gravity, bounces and rolling resistance. The ball follows the jaw between pickup and release.
- [PuppyTouch.kt](app/src/main/java/dev/puppyos/home/PuppyTouch.kt) identifies where a touch lands on the animated puppy. [PetHandRig.kt](app/src/main/java/dev/puppyos/home/PetHandRig.kt) positions the hand. [PuppyScene.kt](app/src/main/java/dev/puppyos/home/PuppyScene.kt) coordinates animation, lighting, shadows and the camera.

The system wallpaper and Home’s unlock transition share [os/lock.png](os/lock.png). The sleeping portrait occupies the central 900 × 2000 pixels, with 45 pixels on each side and 100 above and below for Android’s 1.10× wallpaper crop. Match the first frame of `Sleep` when updating the portrait, then rebuild the app and system image. The incoming call and developer previews use [puppy_start.webp](app/src/main/res/drawable-nodpi/puppy_start.webp).

## Credits

- The Blender model follows the supplied photo, with markings on the far side inferred from the visible coat. The script builds a standing body, eyelids, jaw, tongue, paws and groomed locks of fur. The reference photo is not distributed with the app.
- The portrait texture and fine coat texture were generated for this project. The portrait was derived from a front render of the Blender sculpture. The eyes and tongue have individual UV maps. The nose has a sculpted rim, recessed nostrils and its own vertex colors so the forehead texture stays off the nose when viewed from above. Coat markings use vertex colors and tapered geometry over the base texture. The rug weave, wood grain and window light are procedural. The room meshes use baked vertex colors for indirect light and occlusion.
- Sound generated the original [bark](art/bark.wav) and [generation data](art/bark.dat). [make_happy_sounds.py](art/make_happy_sounds.py) uses NumPy, SciPy and the bark recording to create the petting sounds in [res/raw](app/src/main/res/raw/).
- [Google Filament](https://github.com/google/filament) renders the scene. Kotlin, Jetpack Compose and Preferences DataStore provide the launcher, controls and local persistence.
