#!/bin/bash
# Read-only smoke test for the provisioned emulator.
set -euo pipefail
cd "$(dirname "$0")/.."
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
device() { "$sdk/platform-tools/adb" -s emulator-5584 "$@"; }
expect() {
    if [[ "$2" != "$3" ]]; then
        echo "Check failed for $1. Expected '$3', got '$2'." >&2
        exit 1
    fi
    echo "OK  $1"
}
expect "Virtual device" "$(device emu avd name | head -1 | tr -d '\r')" "PuppyOS_System_API36"
expect "Boot complete" "$(device shell getprop sys.boot_completed)" 1
expect "Android 16" "$(device shell getprop ro.build.version.sdk)" 36
expect "Product model" "$(device shell getprop ro.product.model)" "PuppyOS One"
expect "System installation" "$(device shell pm path dev.puppyos.home)" "package:/product/priv-app/PuppyOS/PuppyOS.apk"
for key in back home recent; do
    case "$key" in
        back) icon=bone_back ;;
        home) icon=paw_home ;;
        recent) icon=heart_recents ;;
    esac
    resolved="$(device shell cmd overlay lookup com.android.launcher3 "com.android.launcher3:drawable/ic_sysbar_$key")"
    expect "Navigation $key" "$resolved" "res/drawable/$icon.xml"
done
expect "Boot animation" "$(device shell 'test -s /product/media/bootanimation.zip && echo yes')" yes
expect "Default wallpaper" "$(device shell getprop ro.config.wallpaper)" /product/media/puppy-wallpaper.png
expect "Puppy Settings" "$(device shell cmd package resolve-activity --brief -a dev.puppyos.home.SETTINGS | tail -1)" dev.puppyos.home/.PuppySettings
expect "Control center" "$(device shell cmd package resolve-activity --brief -a dev.puppyos.home.CONTROLS | tail -1)" dev.puppyos.home/.PuppySettings
echo "Current Home: $(device shell cmd role get-role-holders android.app.role.HOME)"
echo "Current phone app: $(device shell cmd telecom get-default-dialer)"
expect "Puppy phone" "$(device shell cmd package resolve-activity --brief -a android.intent.action.DIAL -d tel: -p dev.puppyos.home | tail -1)" dev.puppyos.home/.PhoneActivity
echo "Quick Settings: $(device shell settings get secure sysui_qs_tiles)"
echo "Android security patch: $(device shell getprop ro.build.version.security_patch)"
