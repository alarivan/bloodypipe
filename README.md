# Bloodypipe

A calm, minimal YouTube client for Android, iPhone and iPad. No account and no ads, in the spirit of [NewPipe](https://newpipe.net).

<p>
  <img src="design/screen-home.png" width="24%" alt="The start page: the word search on black, with subscriptions and history below">
  <img src="design/screen-channel.png" width="24%" alt="A channel's page with its videos">
  <img src="design/screen-video.png" width="24%" alt="A video, with its description and the menu below">
  <img src="design/screen-speed.png" width="24%" alt="Sliders for speed and pitch">
</p>

- Search, or paste a YouTube link
- Subscriptions, playlists, a queue and watch history, all kept on the phone
- Plays on with the screen off, as a small player or in a popup
- Downloads of video, sound or subtitles
- Quality, subtitles, speed and pitch; swipe for brightness and volume in fullscreen
- For the right or the left hand: what you tap most stands on the side of your thumb

What the app knows and decides is written in [Blood](https://blood-lang.org) (`core/`). A thin layer of Java (`app/`) draws and plays on Android, one of Swift (`ios/`) on an iPhone.

## Install

### Android

You need Android 11 or newer on a 64-bit ARM phone.

1. On the phone, download the APK from the [latest release](https://github.com/alarivan/bloodypipe/releases/latest).
2. Open it. Android asks once whether your browser may install apps.

A newer version installs over the old one and keeps your data.

### iPhone and iPad

There is nothing to download: Apple lets an app from outside its store run only on the devices of whoever signed it. You build it yourself, on a Mac or on Linux, and sign it with your own Apple ID, as described [below](#iphone-and-ipad-1). You need iOS 17 or newer.

## Run it locally

### Android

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

### iPhone and iPad

This builds on a Mac with Xcode, or on Linux without a Mac.

> So far the app has only run in the simulator, not on a real iPhone, and it was only built on Linux: nobody has tried the steps for a Mac yet. Apple's terms allow its simulator and SDK only on Apple computers; whether to use them on Linux is your decision.

You need:

- [Blood](https://github.com/anomalyco/blood) 0.0.22
- An Apple ID; a free one is enough

On a Mac also:

- An Apple chip (M1 or newer) and macOS 26.6 or newer
- [Xcode](https://apps.apple.com/app/xcode/id497799835) 27, from the App Store

On Linux also:

- [x86sim](https://github.com/x86sim/x86sim) 0.20 or newer, which brings Apple's simulator and Swift to Linux
- `bwrap` (bubblewrap), `llvm-libtool-darwin` (LLVM) and `/usr/bin/libtool`, from your distribution

Set up the tools once. On a Mac, open Xcode and let it install iOS; if it does not offer to, click Get next to iOS under Xcode > Settings > Components. Then make it the one the Terminal uses:

```sh
sudo xcode-select --switch /Applications/Xcode.app
```

On Linux this downloads Xcode for its SDK, which is large:

```sh
x86sim account agree        # Apple's terms
x86sim account login        # your Apple ID
x86sim dev setup            # Swift and the build tools
x86sim dev setup xcode      # the iOS SDK
x86sim dev status           # says what is still missing
```

Then get the code:

```sh
git clone https://github.com/alarivan/bloodypipe
cd bloodypipe
```

#### In the simulator

On a Mac, run `ios/build.sh`. It builds the part written in Blood and opens the app's project in Xcode. At the top of the window choose Bloodypipe and an iPhone from the list, and click Run.

On Linux, create an iPhone in x86sim's window first (`x86sim open`). With one called `phone`:

```sh
x86sim start phone
ios/build.sh run phone      # builds, installs and opens it
```

#### On your iPhone or iPad

1. Connect it by USB, unlock it and tap Trust.
2. Build and install it.
   - On a Mac, run `ios/build.sh`, which opens Xcode. Sign in with your Apple ID under Xcode > Settings > Apple Accounts. Click Bloodypipe at the top of the list on the left, then Signing & Capabilities, and choose your team twice: for Bloodypipe and for BloodypipeShare. Leave the bundle identifiers as they are. At the top of the window choose Bloodypipe and your iPhone, and click Run.
   - On Linux, run `ios/build.sh device`. It builds the app, signs it with your Apple ID, installs it and opens it.
3. If the phone asks for Developer Mode, turn it on under Settings > Privacy & Security > Developer Mode. The phone restarts; then repeat step 2.
4. If it says the developer is not trusted, allow your Apple ID under Settings > General > VPN & Device Management.

With a free Apple ID the app stops opening after 7 days. Repeat step 2 before or after that; installing over the old one keeps your data. Apple also allows only 3 such apps on a device at a time.

YouTube links open in the app from the share sheet: Share, then Bloodypipe.

### Tests

The tests of `core/` need no phone:

```sh
blood test
```

---

[MIT licence](LICENSE). Not affiliated with YouTube or Google.
