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
./gradlew assemblePetty
python3 os/build.py
