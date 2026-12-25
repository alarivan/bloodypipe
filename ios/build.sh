#!/bin/sh
# Builds the iPhone app. On a Mac it makes the library and opens Xcode, which does the rest. On Linux, with x86sim's
# toolchain (https://github.com/x86sim/x86sim):
#   ios/build.sh            the library for the simulator and the iPhone, and the app for the simulator
#   ios/build.sh run NAME   also installs and opens it on the simulator NAME, which has to be running
#   ios/build.sh device     builds for the iPhone on USB, installs and opens it
# There it also needs blood, bwrap, LLVM (llvm-libtool-darwin), and some /usr/bin/libtool, which is covered but not used.
set -eu
cd "$(dirname "$0")/.."
kit=ios/app/BloodypipeCore.xcframework
mkdir -p ios/build/sdk/usr/include
# Blood calls Apple's libtool by its full path; LLVM's stands in for it, seen by Blood alone. Nothing of ours needs
# the SDK's headers, so an empty one does.
blood_ios() {
    # On a Mac it finds Xcode's own. What is wrong with Xcode only Apple's tool says.
    if [ "$(uname)" = Darwin ]; then
        xcrun --sdk iphoneos --show-sdk-path > /dev/null
        blood build bloodypipe.ios --emit staticlib --target "$1" -o "$2"
        return
    fi
    BLOOD_IOS_SDK="$PWD/ios/build/sdk" BLOOD_IOS_SIMULATOR_SDK="$PWD/ios/build/sdk" \
        bwrap --dev-bind / / --ro-bind "$(readlink -f "$(command -v llvm-libtool-darwin)")" /usr/bin/libtool \
        blood build bloodypipe.ios --emit staticlib --target "$1" -o "$2"
}
for slice in ios-arm64:ios-arm64 ios-sim-arm64:ios-arm64-simulator; do
    to="$kit/${slice#*:}"
    mkdir -p "$to/Headers"
    blood_ios "${slice%%:*}" "$to/libbloodypipe.a"
    cp ios/app/Core/bloodypipe.h ios/app/Core/module.modulemap "$to/Headers/"
done
cp ios/app/Core/Info.plist "$kit/Info.plist"
if [ "$(uname)" = Darwin ]; then
    # Xcode wants the version as settings, and would leave the one in Info.plist out.
    info() { plutil -extract "$1" raw ios/app/Info.plist; }
    printf 'MARKETING_VERSION = %s\nCURRENT_PROJECT_VERSION = %s\n' \
        "$(info CFBundleShortVersionString)" "$(info CFBundleVersion)" > ios/build/version.xcconfig
    open ios/Bloodypipe.xcodeproj
    exit
fi
case "${1:-}" in
    run) x86sim dev run ios/app --phone "$2" ;;
    device) x86sim dev device ios/app ;;
    *) x86sim dev build ios/app ;;
esac
