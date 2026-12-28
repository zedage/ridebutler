#!/usr/bin/env bash
# Publishes the version in app/build.gradle.kts as a release on GitHub. Only when the operator asks for it.
set -euo pipefail
cd "$(dirname "$0")/.."
git fetch -q origin main
[ -z "$(git status --porcelain)" ] || { echo "There are changes that are not committed" >&2; exit 1; }
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || { echo "Not on the newest main" >&2; exit 1; }
version=$(sed -n 's/.*versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
[ -z "$(git ls-remote --tags origin "v$version")" ] || { echo "Version $version is already published" >&2; exit 1; }
scripts/check.sh
scripts/release.sh
cd app/build/outputs/apk/release
sha256sum "ridebutler-$version.apk" > "ridebutler-$version.apk.sha256"
gh release create "v$version" "ridebutler-$version.apk" "ridebutler-$version.apk.sha256" --target "$(git rev-parse HEAD)" \
  --title "RideButler $version" --generate-notes
