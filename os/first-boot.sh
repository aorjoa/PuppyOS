#!/bin/bash
# Initial preferences for this disposable project AVD only. Never target a connected phone.
set -eu
serial=emulator-5584
name=PuppyOS_System_API36
donefile="$ANDROID_AVD_HOME/$name.avd/puppy-configured"
adb_for_avd() { "$ANDROID_HOME/platform-tools/adb" -s "$serial" "$@"; }
for attempt in {1..150}; do
    if [[ "$(adb_for_avd shell getprop sys.boot_completed 2>/dev/null)" == 1 ]]; then
        break
    fi
    sleep 2
done
[[ "$(adb_for_avd emu avd name | head -1 | tr -d '\r')" == "$name" ]]
[[ "$(adb_for_avd shell getprop ro.product.model)" == "PuppyOS One" ]]
[[ "$(adb_for_avd shell pm path dev.puppyos.home)" == "package:/product/priv-app/PuppyOS/PuppyOS.apk" ]]
[[ "$(adb_for_avd shell getprop sys.boot_completed)" == 1 ]]
adb_for_avd shell cmd role add-role-holder android.app.role.HOME dev.puppyos.home
adb_for_avd shell cmd role add-role-holder android.app.role.DIALER dev.puppyos.home
adb_for_avd shell cmd companiondevice associate 0 dev.puppyos.home 02:00:00:50:55:50 android.app.role.COMPANION_DEVICE_APP_STREAMING true
adb_for_avd shell pm grant com.google.android.youtube android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb_for_avd shell locksettings set-disabled false
adb_for_avd shell settings put system time_12_24 24
adb_for_avd shell settings put secure lockscreen_use_double_line_clock 0
tile='custom(dev.puppyos.home/.ControlsTile)'
tiles="$(adb_for_avd shell settings get secure sysui_qs_tiles)"
if [[ "$tiles" == null || -z "$tiles" ]]; then
    tiles="internet,bt,flashlight,dnd,alarm,airplane,controls,wallet,rotation,battery,cast,screenrecord"
fi
if [[ "$tiles" != *"$tile"* ]]; then
    adb_for_avd shell "cmd statusbar set-tiles '$tile,$tiles'"
    sleep 1
fi
[[ "$(adb_for_avd shell cmd role get-role-holders android.app.role.HOME)" == dev.puppyos.home ]]
[[ "$(adb_for_avd shell locksettings get-disabled)" == false ]]
[[ "$(adb_for_avd shell settings get secure sysui_qs_tiles)" == *"$tile"* ]]
adb_for_avd shell input keyevent KEYCODE_HOME
touch "$donefile"
echo "PuppyOS is ready. Swipe down on the room for controls, up for apps."
