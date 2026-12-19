# iPhone: research and plan

**Status:** started 2026-12-19. Build and install: [ios/README.md](../ios/README.md). Researched in December 2026.

Done: shared screens (`shared/`), iOS platform code, Xcode project (XcodeGen), GitHub Actions build. You build it on a Mac and sign it with your own free Apple ID; no paid developer account.

Until then, the [Obsidian plugin](../obsidian/README.md) already works on iPhone, inside the Obsidian app, with no Apple account needed.

## Plan

**A sideloaded app from the same source code.**
- The app reuses the shared Kotlin parser, and most of the Android screens through Compose Multiplatform (stable on iOS since version 1.8, May 2025).
- It is built on GitHub Actions macOS runners, which are free for public repositories, so no Mac is needed.
- Each release gets an unsigned `training.ipa` next to `training.apk`.
- You install it with SideStore or AltStore, signed with your own free Apple ID.

## What we found

**Free signing:**
- Apps expire after 7 days and need re-signing. SideStore can do this on the phone.
- A free Apple ID can have at most 3 sideloaded apps active. App extensions (a Live Activity, a widget) probably count against that limit.
- There are no in-app updates. A SideStore source file in the repository can announce new versions instead.

**Paid option:** with a developer account ($99 a year), TestFlight reaches up to 100 testers from the same build. Each build lasts 90 days.

**Files:**
- There is no "all files" access. You pick the data folder once with the document picker, and the app keeps a bookmark to it. Write access needs to be checked after a restart.
- Syncthing on iPhone: Synctrain is free and shows its folders in Files. Mobius Sync is paid and can sync into Obsidian's folder. Both sync only while open, or while charging for long jobs.

**Rest timer:**
- There is no foreground service. The app schedules a local notification for the end of rest and shows the countdown while open.
- A Live Activity / Dynamic Island countdown (`Text(timerInterval:)`) or AlarmKit (iOS 26) would be better. Both need small Swift extensions.
- Keeping the screen on: `isIdleTimerDisabled`.

**No web app:** Safari cannot open a folder (`showDirectoryPicker` is unsupported, and WebKit opposes it).

**Parser:** `core` is common Kotlin. It already builds for JavaScript for the plugin, and an iOS target needs no code changes.

## Steps

1. Add iOS targets to `core` and run the tests on them.
2. Move the Android screens into shared Compose code, keeping Android behaviour identical.
3. Write iOS versions of the phone-specific parts: folder bookmark, notifications, keep-screen-on, share.
4. Add a GitHub Actions macOS job that builds the IPA and attaches it to each release, plus a SideStore source file.
5. Write a one-page install guide.
