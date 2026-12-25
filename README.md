# Bloodypipe

A calm, minimal YouTube client for Android. No account and no ads, in the spirit of [NewPipe](https://newpipe.net).

<p>
  <img src="design/screen-home.png" width="24%" alt="The start page: the word search on black, with subscriptions and history below">
  <img src="design/screen-channel.png" width="24%" alt="A channel's page with its videos">
  <img src="design/screen-video.png" width="24%" alt="A video playing, with its description below">
  <img src="design/screen-speed.png" width="24%" alt="Sliders for speed and pitch">
</p>

- Search, or paste a YouTube link
- Subscriptions, playlists, a queue and watch history, all kept on the phone
- Plays on with the screen off, as a small player or in a popup
- Downloads of video, sound or subtitles
- Quality, subtitles, speed and pitch; swipe for brightness and volume in fullscreen

What the app knows and decides is written in [Blood](https://blood-lang.org) (`core/`). A thin layer of Java (`app/`) draws and plays.

## Install

You need Android 11 or newer on a 64-bit ARM phone.

1. On the phone, download the APK from the [latest release](https://github.com/alarivan/bloodypipe/releases/latest).
2. Open it. Android asks once whether your browser may install apps.

A newer version installs over the old one and keeps your data.

## Run it locally

You need:

- [Blood](https://github.com/anomalyco/blood) 0.0.22
- JDK 21
- The Android SDK with platform 36 and the NDK

Then:

```sh
git clone https://github.com/alarivan/bloodypipe
cd bloodypipe
export ANDROID_HOME=/path/to/Android/Sdk
export JAVA_21_HOME=/path/to/jdk-21

./build.sh        # builds app/build/outputs/apk/release/app-release.apk
./build.sh run    # builds, installs and opens it on the connected phone or emulator
```

For your phone, turn on USB debugging first. An APK you built is signed with your own key, so the released app has to be uninstalled first, which deletes its data.

The tests of `core/` need no phone:

```sh
blood test
```

---

Not affiliated with YouTube or Google.
