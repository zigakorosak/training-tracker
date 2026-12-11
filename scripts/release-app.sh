#!/usr/bin/env bash
# Build the signed release APK and publish it as a GitHub release, so the phone can install
# or update from https://github.com/zigakorosak/training-tracker/releases/latest/download/training.apk
#
# Before each release bump versionCode and versionName in app/build.gradle.kts
# (Android only installs an update with a higher versionCode, signed with the same key).
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)
tag="app-v$version"
if gh release view "$tag" >/dev/null 2>&1; then
  echo "Release $tag exists: bump versionCode and versionName in app/build.gradle.kts first." >&2
  exit 1
fi
if ! grep -q '^trainingStoreFile=' ~/.gradle/gradle.properties 2>/dev/null; then
  echo "No signing key configured (trainingStoreFile/trainingStorePassword in ~/.gradle/gradle.properties)." >&2
  exit 1
fi
(cd parser && ./gradlew -q test :app:assembleRelease)
apk=app/build/outputs/apk/release/app-release.apk
out=$(mktemp -d)/training.apk
cp "$apk" "$out"
gh release create "$tag" "$out" --title "App $version" \
  --notes "Install on the phone: open this link on the phone, download training.apk and open it (allow installing from your browser when Android asks). Updates install over the old version and keep your data."
url="https://github.com/zigakorosak/training-tracker/releases/latest/download/training.apk"
echo "Published $tag: $url"
command -v qrencode >/dev/null && qrencode -t ansiutf8 "$url" || true
