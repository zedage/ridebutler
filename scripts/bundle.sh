#!/usr/bin/env bash
# Builds the bundle for Google Play and signs it with the upload key. The first run creates that key. Only needed for the very first
# upload by hand, later .github/workflows/release.yml does it. Google replaces a lost upload key, so it may be a secret on GitHub.
set -euo pipefail
cd "$(dirname "$0")/.."
keys="${RIDEBUTLER_KEYS:-$HOME/.config/ridebutler-signing}"
run() { docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/src" -v "$keys:/keys" -w /src ridebutler-build "$@"; }

./gradle.sh -q :app:lintRelease :app:bundleRelease
if [ ! -f "$keys/upload.jks" ]; then
  mkdir -p "$keys" && chmod 700 "$keys"
  (umask 077 && head -c 24 /dev/urandom | base64 | tr -d '/+=\n' > "$keys/upload-password")
  run keytool -genkeypair -keystore /keys/upload.jks -storetype PKCS12 -storepass:file /keys/upload-password \
    -alias upload -keyalg RSA -keysize 4096 -validity 18250 -dname "CN=RideButler upload"
  chmod 600 "$keys/upload.jks"
  echo "New upload key in $keys"
fi
run keytool -exportcert -rfc -keystore /keys/upload.jks -storepass:file /keys/upload-password -alias upload -file /keys/upload-certificate.pem 2> /dev/null
bundle="app/build/outputs/bundle/release/ridebutler-$(python3 scripts/play.py version).aab"
run jarsigner -keystore /keys/upload.jks -storepass:file /keys/upload-password -signedjar "$bundle" \
  app/build/outputs/bundle/release/app-release.aab upload > /dev/null
run jarsigner -verify "$bundle" | grep '^jar verified'
ls -lh "$bundle"
