#!/bin/zsh
# Project-local AVD. Keep the user's other virtual devices separate.
set -eu
cd "${0:A:h}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export ANDROID_AVD_HOME="$PWD/.work/os/avd"
name=PuppyOS_System_API36
image="$PWD/.work/os/image"
avd="$ANDROID_AVD_HOME/$name.avd"
if [[ ! -f "$image/system.img" ]]; then
    ./os/build.sh
fi
if ./os/is-running.sh; then
    echo "PuppyOS System is already running."
    exit 0
fi
mkdir -p "$avd"
printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-36\n' "$avd" > "$ANDROID_AVD_HOME/$name.ini"
cat os/config.ini > "$avd/config.ini"
printf 'image.sysdir.1=%s/\n' "$image" >> "$avd/config.ini"
port_in_use() { "$ANDROID_HOME/platform-tools/adb" devices | grep -q '^emulator-5584[[:space:]]'; }
# ADB can hold on to the previous transport for a moment after a cold shutdown.
if port_in_use && sleep 2 && port_in_use; then
    echo "Emulator port 5584 is already in use."
    exit 1
fi
if [[ ! -e "$avd/puppy-configured" ]]; then
    echo "Setting up PuppyOS on first boot…"
    ./os/first-boot.sh &
fi
exec "$ANDROID_HOME/emulator/emulator" -port 5584 -avd "$name" -sysdir "$image" -no-snapshot -gpu host -no-metrics "$@"
