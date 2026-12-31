#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
if [[ ! -f "$ANDROID_HOME/licenses/android-sdk-license" ]]; then
    echo "Set ANDROID_HOME to a licensed Android SDK before building." >&2
    exit 1
fi
if [[ -z "${E2FSPROGS:-}" && ! -x /opt/homebrew/opt/e2fsprogs/sbin/debugfs ]]; then
    # Fetch without installing system-wide. Keep the unpacked tools in this project.
    export HOMEBREW_NO_AUTO_UPDATE=1
    if [[ ! -x .work/os/tools/sbin/debugfs ]]; then
        brew fetch e2fsprogs
        mkdir -p .work/os/tools
        tar -xzf "$(brew --cache e2fsprogs)" -C .work/os/tools --strip-components=2
    fi
    export E2FSPROGS="$PWD/.work/os/tools"
fi
./gradlew assemblePuppy
# Build a resource-only Quickstep overlay with the emulator's debug identity.
tools="$ANDROID_HOME/build-tools/36.0.0"
nav="$PWD/.work/os/navigation"
mkdir -p "$nav"
"$tools/aapt2" compile --dir os/navigation/res -o "$nav/res.zip"
"$tools/aapt2" link -I "$ANDROID_HOME/platforms/android-36.1/android.jar" \
    --manifest os/navigation/AndroidManifest.xml --min-sdk-version 36 --target-sdk-version 36 \
    --no-resource-deduping --no-resource-removal -o "$nav/unsigned.apk" "$nav/res.zip"
"$tools/zipalign" -f 4 "$nav/unsigned.apk" "$nav/aligned.apk"
"$tools/apksigner" sign --ks "${ANDROID_USER_HOME:-$HOME/.android}/debug.keystore" \
    --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android \
    --out "$nav/PuppyNavigation.apk" "$nav/aligned.apk"
python3 os/build.py
