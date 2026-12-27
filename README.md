# Bloodypipe

A calm, minimal YouTube client for Android, iPhone and iPad. No account and no ads, in the spirit of [NewPipe](https://newpipe.net).

<p>
  <img src="design/screen-home.png" width="24%" alt="The start page: the word search on black, with subscriptions and history below">
  <img src="design/screen-channel.png" width="24%" alt="A channel's page with its videos">
  <img src="design/screen-video.png" width="24%" alt="A video, with its description and the menu below">
  <img src="design/screen-speed.png" width="24%" alt="Sliders for speed and pitch">
</p>

- Search, or paste a YouTube link
- Subscriptions, playlists and watch history, all kept on the phone
- A queue, still there after the phone closed the app
- Plays on with the screen off, as a small player or in a popup
- 10 seconds back and forward on the lock screen, also with a queue
- A video goes on by itself after a lost connection, for up to nine minutes. On a locked iPhone it may wait until you open the app
- A sleep timer: 15 to 60 minutes, or the end of the video
- Downloads of video, sound or subtitles, with a notice when one is done
- Quality, subtitles, speed and pitch; swipe for brightness and volume in fullscreen. On an iPhone, the pitch of a stream needs iOS 27
- A switch under Remember keeps the speed you chose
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

Set up the tools once. On a Mac, open Xcode and let it install iOS; if it does not offer to, click Get next to iOS under Xcode > Settings > Components. Then make it the one the Terminal uses. This asks for your Mac's password, and shows nothing while you type it:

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

**On a Mac**

1. Connect the iPhone by USB, unlock it and tap Trust. Run `ios/build.sh`; Xcode opens.
2. Sign in with your Apple ID under Xcode > Settings > Apple Accounts.
3. At the top of the window open the list of devices and choose Manage Devices. Select your iPhone and follow what it says; if there is a Pair button, click it.
4. On the iPhone, turn on Settings > Privacy & Security > Developer Mode. It restarts; then swipe up, tap Enable and enter your passcode.
5. In Xcode, click Bloodypipe at the top of the list on the left, then Bloodypipe under Targets, then Signing & Capabilities. Choose your team. If there is a Set Up Signing button instead, click it, choose the team there and click Set Up. Do the same for BloodypipeShare.
6. The bundle identifiers should now be `app.bloodypipe` with your team's ID behind it, and the same with `.BloodypipeShare` at the end. If they are not, or Xcode refuses them, enter your own, the second again with `.BloodypipeShare` at the end, and note them: a newer version keeps your data only under the same ones.
7. At the top choose Bloodypipe and your iPhone. If a Register button appears under Signing, click it. Then click Run. If your Mac asks whether codesign may use a key, enter the Mac's password and click Always Allow.
8. If the iPhone says the developer is not trusted, allow your Apple ID under Settings > General > VPN & Device Management. Then open the app.

For a newer version, quit Xcode, run this, do steps 5 and 6 again, and click Run:

```sh
git checkout ios/Bloodypipe.xcodeproj   # Xcode wrote your team into it
git pull
ios/build.sh
```

**On Linux**

1. Connect the iPhone by USB, unlock it and tap Trust.
2. Run `ios/build.sh device`. It builds the app, signs it with your Apple ID, installs it and opens it.
3. If the iPhone asks for Developer Mode, turn it on under Settings > Privacy & Security > Developer Mode. It restarts; then swipe up, tap Enable, enter your passcode, and run the command again.
4. If it says the developer is not trusted, allow your Apple ID under Settings > General > VPN & Device Management.

**On both**

With a free Apple ID the app stops opening after 7 days. Then install it again: on a Mac run `ios/build.sh` and click Run, on Linux run `ios/build.sh device`. Installing over the old one keeps your data. Apple also allows only 3 such apps on a device at a time. An app installed from a Mac and one from Linux are two apps, each with its own data.

YouTube links open in the app from the share sheet: Share, then Bloodypipe.

### Tests

The tests of `core/` need no phone:

```sh
blood test
```

---

[MIT licence](LICENSE). Not affiliated with YouTube or Google.
