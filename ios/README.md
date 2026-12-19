# Training on iPhone

The iPhone app is the Android app's screens and logic (`../shared/`), built for iOS. You build it yourself on a Mac and install it with your own Apple ID. No paid developer account is needed.

## What you need

- A Mac with Xcode (free, from the App Store).
- Java 21: `brew install openjdk@21`, or any JDK 21.
- XcodeGen, which makes the Xcode project: `brew install xcodegen`.
- An iPhone with iOS 18.5 or later, and a USB cable (the first time).

## Build and install

1. Get the code: `git clone https://github.com/zigakorosak/training-tracker.git`
2. Make the Xcode project: `cd training-tracker/ios && xcodegen`
3. Open `Training.xcodeproj` in Xcode.
4. In Xcode, Settings > Accounts: add your Apple ID.
5. Select the Training target > Signing & Capabilities: pick your team ("Personal Team").
6. Change the bundle identifier to something only you use, e.g. `training.app.yourname`. You can also set `TRAINING_TEAM` and `TRAINING_BUNDLE_ID` in a file `ios/Local.xcconfig`, which git ignores.
7. Connect the iPhone, pick it as the run destination, and press Run. The first build takes a while: it downloads Gradle and Kotlin/Native.
8. On the iPhone: Settings > General > VPN & Device Management > trust your Apple ID. Turn on Developer Mode when iOS asks (Settings > Privacy & Security).

**With a free Apple ID the app runs for 7 days.** Then connect the phone and press Run again; your data stays, because it lives in your own folder. A free Apple ID can have 3 such apps installed at once.

## Your data

The app reads and writes the same plain files as the Android app and the Obsidian plugin: a folder with `programs/`, `logs/` and `body/`.

- On first start, tap **Pick folder** and choose the folder in the Files app. The app remembers it.
- To share the folder with a computer, use a sync app that shows its folders in Files, such as Synctrain (Syncthing, free) or Möbius Sync. They sync while open.

## What differs from Android

- **Rest timer:** the countdown shows in the app, and a notification says when the rest is over. There is no countdown in the notification area and no floating timer.
- **Workout clock:** shown in the app only, not as a notification.
- **No widgets, no backups, no in-app updates.** To update, pull the code and press Run again.

## Updating

```
git pull
cd ios && xcodegen
```

then Run in Xcode.

## Checked by GitHub

Every change to the app is built on a GitHub macOS runner (`.github/workflows/ios.yml`). It proves the app compiles, and keeps an unsigned build as a download (`training-unsigned-ipa`). That build must be signed before it installs, for example with SideStore or AltStore.
