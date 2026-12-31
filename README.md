# PuppyOS

PuppyOS turns your Android home screen into a 3D living room shared with a puppy. Toss the ball for her to fetch, hold her to open the care menu, or tap the coral desk phone to make a call.

<p align="center">
  <img src="docs/images/home.png" width="30%" alt="The puppy waiting on a blue rug beside her orange ball">
  <img src="docs/images/settings.png" width="30%" alt="Puppy Settings with Developer Mode selected">
  <img src="docs/images/incoming-call.png" width="30%" alt="Simulated call with a ringing desk phone and a single green and red paw slider">
</p>

## Choose a build

| Build | What you get | Where to run it |
| --- | --- | --- |
| [PuppyOS System](#run-the-system-preview) | Android 16 with PuppyOS preinstalled, puppy-themed Settings, Control center and call previews | Android Emulator on an Apple silicon Mac |
| [Standalone launcher](#build-and-install-the-standalone-launcher) | The 3D room, puppy care, app drawer and optional phone interface | Android 10 or later with OpenGL ES 3.0 |

The room and puppy care work offline. The project includes the [ready-to-use 3D scene](app/src/main/assets/puppy.glb) and [editable Blender file](art/Puppy.blend).

## Run the system preview

Check the [build prerequisites](os/README.md#rebuild-on-an-apple-silicon-mac) first. You’ll need JDK 21, the Android SDK, the macOS build tools and about 10 GB of free space.

```sh
git clone https://github.com/aorjoa/PuppyOS.git
cd PuppyOS
./Open\ PuppyOS\ System.command
```

The first launch downloads the Android 16 ARM64 SDK image and builds the preview. Leave Terminal open while the emulator runs. Later launches reuse the image and your virtual device. After changing the app or its assets, close the emulator and run `./os/build.sh` before launching again.

**Use test data only.** The preview uses local test keys and the base image’s July 2025 security patch. It has no Play Store or production update service.

### First things to try

In three-button mode, tap the bone arrow for **Back**, the paw for **Home**, and the heart cards for **Recents**. The room extends behind the buttons. These icons come with the [system preview](os/README.md#three-button-navigation). The standalone launcher keeps your device’s icons.

| In the system preview | What happens |
| --- | --- |
| Swipe up on the lock screen | Unlock Android. The puppy greets you on Home when awake. |
| Swipe down in the room | Open Control center. Adjust brightness, volume, auto-rotate and bark sound. |
| Swipe up in the room, then tap Settings | Open Puppy Settings. Choose **Your puppy** for greetings, bark sound and optional care reminders. |
| Settings → Developer Mode → Test incoming call | [Try the paw slider](#test-an-incoming-call) using a sample number. |
| Pull down from the top edge | Use Android notifications and the Puppy controls tile. |
| Open Android Settings and scroll down | Choose Puppy Settings to return to the same controls. |
| Tap All Android settings in Puppy Settings | Manage the rest of Android, including accounts, permissions and security. |

Rotate the phone sideways for a two-pane view with categories on the left and details on the right. In portrait, tap a category to open its details and tap the arrow to return. Search matches category names and individual options. Try **VPN**, **screen timeout** or **bark**. The matching option appears first when you open its category.

The cream-and-tan puppy header and pastel icons are part of Puppy Settings and Control center. Internet, Bluetooth and other device options open Android's own panels. Auto-rotate resets on emulator startup. Android still provides the lock screen and notification shade. The lock screen uses a still of the sleeping puppy. The interactive room appears after unlock.

## The puppy

A small cream-and-tan dog stands on an oval blue rug in a sunlit living room. The 3D model follows the reference photo, including a white blaze, tan ears, a short muzzle, a pink tongue and a curled plume tail. The far side of the coat was inferred from the visible markings. The oak floor, walls, divided window, curtains, plants, furniture and ball are 3D objects.

Drag sideways across the room to see the TV opposite the sofa. From the sofa, the bookshelves are on the right of the TV. The TV is a piece of scenery. Open YouTube from the app drawer to watch videos.

## Controls

| Gesture | Result |
| --- | --- |
| Tap the puppy | Pet it, or wake it if asleep |
| Tap the coral telephone | Open Puppy phone. Enter a number and press Call |
| Hold the puppy | See fullness, joy and energy, then choose Feed, Play, Sleep, Wake, Sit, Stand, Run or Bark, or toggle Sound |
| Flick up from the orange ball | Throw it into the room. Aim left or right and swipe faster or farther for a stronger throw |
| Tap the ball or select Play | Make a preset throw |
| Drag sideways away from the ball | Orbit the puppy and room |
| Swipe up away from the ball | Open the app drawer |
| Apps → YouTube | Browse, search and watch above the puppy |
| YouTube → Share → PuppyOS | Bring a video straight into the launcher |
| Home | Close the player and return to the puppy in the original three-quarter view |
| Back | Close a panel or reset the camera |

Hold the puppy and choose **Sit**. She plants her front paws, tucks her back legs and stays seated on the rug, looking around and wagging her tail. Hold her again and choose **Stand** to let her roam. Tapping her or starting another activity also ends the sit. Sitting is an awake pose and lasts for the current Home session.

Hold the puppy and choose **Sleep** to start a two-hour nap. The puppy turns, folds its paws under its body and lowers its chin onto the rug beside its tail. The ears fold back against the cheeks as the head tilts in towards the tail. The eyelids close as the chin settles. Only the rib cage rises noticeably with each breath. The camera rises gently as the puppy settles and returns when it stands up. Tap to wake it early. Short spontaneous rests use the same pose.

Leave the puppy alone on Home and it will run a circuit past the sofa, sideboards and shelves, then come back to the rug. The first run starts after 7–10 seconds of idle time, excluding tricks and naps. Later runs are spaced 20–34 idle seconds apart. The camera follows the puppy around the room. Tap the puppy to call it back, throw the ball to switch to fetch, or hold the puppy and choose **Run** to start a lap yourself.

The puppy runs after the ball as it bounces and rolls. The camera follows the chase. When the ball slows within reach, the puppy bends down, picks it up, runs to the rug and releases it. The ball rolls to rest under gravity and friction. Start the next throw from wherever it stopped. Each throw counts as one Play action. If the ball is hidden behind the puppy after orbiting, use Play in the care panel.

To change launchers, swipe up and choose **Home app**. Select the previous launcher, such as Pixel Launcher.

Food and joy decline gently and sleep replenishes energy. Elapsed time is calculated when you return. The launcher calculates care locally without an account. In the system preview you can opt into a quiet notification check about every six hours. It skips naps and never reads other apps’ notifications.

## Puppy phone

From the starting view, drag left about half the width of the screen. Tap the coral phone on the cabinet beside the vases, below the teal print. You can also open **Puppy phone** in Apps. Long-press zero for a plus sign or hold delete to clear the number. Opening a number never places a call automatically.

On Home, an incoming call turns the camera toward the ringing handset. Use the single slider. Drag the green paw from left to right to answer, or drag the crossed-out red paw from right to left to decline. Release early and the paw springs back. Android controls the ringtone and silent mode. Tap the call notification to return to the call screen from another app.

The system emulator uses Android Telecom with a simulated cellular network. It cannot call a real phone. On a separate launcher install, choose PuppyOS as the default phone app when prompted for the custom incoming screen. To change this later, open Android Settings → Apps → Default apps → Phone app.

### Test an incoming call

Open **Puppy Settings → Developer Mode** in the system preview. Turn on **Developer Mode** and choose **Test incoming call** to see the desk phone ring in the room. Choose **Lock screen preview** to try the full-screen layout without locking the device. Turn off **Play ringtone** for a silent test.

Slide the green paw right to answer, then tap **End test**. Slide the red paw left to decline. Back cancels a ringing test. The result appears under **Last test**. Ringing stops after 30 seconds and a connected preview ends after one minute. Leaving the preview stops the test.

Developer Mode starts off and remembers your choice separately from Android developer options. The preview uses a sample number, leaves the microphone off and creates no call history.

## Watch YouTube with the puppy

Swipe up on the room and tap **YouTube**. PuppyOS opens [YouTube’s mobile website](https://m.youtube.com/) above the puppy. Use the magnifying glass to search. The Home feed can be empty until YouTube has viewing history. The website has its own session, separate from the installed YouTube app.

Use the four corners below the site to expand the window or shrink it back above the puppy. The arrow pointing out of a square opens the current page in the installed YouTube app, with a browser fallback. Use this for account features or videos that require the app.

Choose a video and use the site’s controls. If the site asks you to sign in, you can also tap **Play here** below the video and press Play in [YouTube’s embedded player](https://developers.google.com/youtube/iframe_api_reference). This works only for videos YouTube allows in embedded players. Back exits full screen first, then returns to the previous page. Close or Home stops playback. Switching apps pauses playback.

**Paste link** and **Share → PuppyOS** still open a video directly. Supported links include watch, Shorts, live, embed and youtu.be URLs with optional start times such as `?t=1m15s`. The launcher reads the clipboard only when you tap **Paste link**.

You can pet the puppy, toss the ball and turn the room below the window. Barks are muted while it is open. Opening the care panel or app drawer closes YouTube. The room and pet care work offline. YouTube requires internet access and Android System WebView. The launcher contacts YouTube when you open the window after unlock. Standard YouTube and WebView storage may apply. PuppyOS keeps its navigation state in memory while the panel is open. No Data API key is required.

## Build and install the standalone launcher

The project uses JDK 21, Android SDK Platform 36.1, Build Tools 36.0.0 and the included Gradle wrapper. The app targets Android 16, with a minimum of Android 10 and OpenGL ES 3.0. It uses Vulkan on devices advertising Vulkan 1.3. Testing was on an Android 16 ARM64 emulator.

Set `JAVA_HOME` and `ANDROID_HOME` to your local installations. For example, on an Apple silicon Mac with Homebrew and Android Studio, run

```sh
export JAVA_HOME="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew testDebugUnitTest lintDebug assembleDebug
```

With one test device connected, install the APK and open its launcher entry.

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n dev.puppyos.home/.HomeActivity
```

Tap **Set PuppyOS as Home**, select PuppyOS and confirm in Android. Reboot to verify that the puppy is the first Home screen. The first frame is a local still from the renderer while the graphics driver prepares the live scene. Home is Direct Boot aware. The launcher only opens its private DataStore and enables interaction once Android unlocks user storage.

If you already have an Android virtual device named `PuppyOS_Launcher_API36`, [Open PuppyOS.command](<Open PuppyOS.command>) starts it with separate storage from the system preview. Install the launcher APK on that device using the commands above.

## Edit the 3D scene

Open [Puppy.blend](art/Puppy.blend) in Blender 5.3. The portrait camera and lights are configured for a Cycles preview. Select the Puppy armature and choose an action in the Action Editor. The Android renderer uses fourteen actions named Idle, Pet, Feed, Play, Run, SitDown, Sit, Settle, Sleep, Stretch, Bow, Sniff, Shake and Bark. SitDown plays forward to sit and in reverse to stand. Sit is a nine-second loop whose first and last poses match the end of SitDown. Settle turns the dog and lowers it to the rug. It plays in reverse when the dog wakes. Sleep runs for 18 seconds with five slightly different breaths, small independent ear twitches and a tail flick. The first and last poses match the end of Settle. The app blends out of the current breath when the puppy wakes. The Run cycle is driven by distance travelled. The Android app controls the route, grasp and release.

For a separate dog export use the Puppy armature with its children, excluding the toy props. Use the same active vertex color and base color texture settings as the script.

The checked-in [GLB](app/src/main/assets/puppy.glb) is ready to package. To regenerate the scene from its source assets, run the command below from the project root. It replaces the editable Blender file, Android GLB and collision data. Save hand edits separately first.

```sh
/Applications/Blender.app/Contents/MacOS/Blender --background --factory-startup --python-exit-code 1 --python art/build_scene.py
```

After rebuilding the scene, check the seated pose, resting pose and breathing loop. The chin check verifies that the lower jaw stays connected to both the cheek and the lip during movement.

```sh
/Applications/Blender.app/Contents/MacOS/Blender --background art/Puppy.blend --python-exit-code 1 --python art/check_sit.py --python art/check_sleep.py --python art/check_chin.py
```

[room.py](art/room.py) builds the room and writes [room.csv](app/src/main/assets/room.csv) in room-local coordinates. Each row contains a label followed by minimum and maximum corners in (right, depth, height) order. The first row sets the room limits. The other rows approximate the main furniture with boxes. Decorative items such as leaves and books have no individual collision geometry. When changing the layout, update the corresponding solid bounds, run the generator and rerun the unit tests.

[Fetch.kt](app/src/main/java/dev/puppyos/home/Fetch.kt) integrates gravity, impacts and rolling resistance in small time steps. Free motion continues until the muzzle reaches the ball. The grip constrains the ball to the jaw until release, when physics resumes. [RoomPath.kt](app/src/main/java/dev/puppyos/home/RoomPath.kt) plans the approach and the route back around furniture. The navigation grid approximates the body width, so the coat can overlap cushions and other soft edges. [PuppyScene.kt](app/src/main/java/dev/puppyos/home/PuppyScene.kt) moves the Puppy rig, FetchBall and contact shadows and adjusts head pose before skinning. For a standalone room scene with all props use the full GLB. The app supplies touch input and physics.

The Android startup still is stored separately in `app/src/main/res/drawable-nodpi/puppy_start.webp`. Update it if the default framing or artwork changes.

## Credits

- The dog is modelled in Blender from the supplied photo. The script builds a standing body, eyelids, jaw, tongue, paws and groomed locks of fur. The reference photo is not distributed with the app.
- The portrait texture and fine coat texture were generated for this project. The portrait was derived from a front render of the Blender sculpture. The eyes and tongue have individual UV maps. The nose has a sculpted rim, recessed nostrils and its own vertex colors so the forehead texture stays off the nose when viewed from above. Coat markings use vertex colors and tapered geometry over the base texture. The rug weave, wood grain and window light are procedural. The room meshes use baked vertex colors for indirect light and occlusion.
- The original puppy sound effect was generated with Sound. The source waveform and matching generation data are in art. The app plays the trimmed mono sample in app/src/main/res/raw.
- [Google Filament](https://github.com/google/filament) renders the scene. Kotlin, Jetpack Compose and Preferences DataStore provide the launcher, controls and local persistence.
