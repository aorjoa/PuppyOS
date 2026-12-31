#!/bin/zsh
# Opens the isolated test phone provisioned on this Mac.
set -eu
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
AVD=PuppyOS_Launcher_API36
if [[ ! -f "$HOME/.android/avd/$AVD.ini" ]]; then
    echo "The PuppyOS test phone isn't configured. See README.md for APK installation."
    exit 1
fi
if "$SDK/emulator/emulator" -list-avds | grep -Fxq "$AVD"; then
    exec "$SDK/emulator/emulator" -avd "$AVD" -no-snapshot -gpu host -no-boot-anim -no-metrics
fi
echo "Set ANDROID_HOME to the SDK containing the Android 16 ARM64 image."
exit 1
