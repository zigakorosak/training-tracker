# iPhone: notes (deferred)

Status: **deferred** until the Android app is fleshed out. Nothing here is built yet. Researched December 2026.

## Decision

For people we know (not the public):

1. **A self-signed app from the same source.** It uses the shared Kotlin parser plus most of the Android screens through Compose Multiplatform (stable on iOS since 1.8, May 2025). It is built on GitHub Actions macOS runners, which are free for this public repo and needed because there is no Mac. Each release gets an unsigned `training.ipa` next to `training.apk`. Each person installs it with SideStore or AltStore and their own free Apple ID.
2. **The Obsidian plugin** (`tracker/obsidian`). It runs inside Obsidian on iPhone too, with no Apple account.

## Constraints found

- **Free signing.**
  - Apps expire after 7 days and need re-signing; SideStore can do it on the phone.
  - A free Apple ID can have at most 3 sideloaded apps active. App extensions (Live Activity, widget) probably count against that limit.
  - There are no in-app updates; a SideStore source file in the repo can announce new versions instead.
- **Paid fallback.** For $99/yr, TestFlight reaches up to 100 people from the same build. Each build lasts 90 days.
- **Files.**
  - There is no free file access. Pick the folder once with the document picker and keep a bookmark. Check that write access survives a restart.
  - Syncthing on iPhone: Synctrain (free, folders shown in Files) or Mobius Sync (paid, can sync into Obsidian's folder). Both sync only while open, or for long jobs while charging.
- **Rest timer.**
  - There is no foreground service. Schedule a local notification for the end of rest and show the countdown in the app.
  - A Live Activity / Dynamic Island countdown (`Text(timerInterval:)`) or AlarmKit (iOS 26) would be better. Both need Swift extensions.
  - Keep-screen-on: `isIdleTimerDisabled`.
- **No web app.** Safari has no folder access (showDirectoryPicker unsupported, WebKit opposes it).
- **Parser.** `core` is common Kotlin. It already builds for JS (the plugin), and an iOS target needs no code changes.

## Steps when it is time

1. Add iOS targets to `core` and run the tests on them.
2. Move the Android screens into shared Compose code; Android behaviour stays identical.
3. Add iOS versions of the phone-specific parts: folder bookmark, notifications, keep-screen-on, share.
4. Add a GitHub Actions macOS job that builds the IPA and attaches it to the release, plus a SideStore source file.
5. Write a one-page install guide for friends.
