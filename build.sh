#!/bin/sh
# Builds the app; `./build.sh run` also installs and opens it on the connected phone or emulator.
set -eu
cd "$(dirname "$0")"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
# Gradle 8.14 needs JDK 21, not the newer default.
export JAVA_HOME="${JAVA_21_HOME:-$HOME/.local/share/mise/installs/java/21}"
mkdir -p app/build/blood/arm64-v8a
blood build bloodypipe.android --emit cdylib --target android-arm64 -o app/build/blood/arm64-v8a/libbloodypipe.so
./gradlew --quiet :app:assembleRelease
if [ "${1:-}" = run ]; then
    adb=adb
    if command -v android-dev >/dev/null; then adb="android-dev adb"; fi
    $adb install -r app/build/outputs/apk/release/app-release.apk
    $adb shell am start -W -n app.bloodypipe/.MainActivity
fi
