#!/usr/bin/env bash
# Builds the APK for phones and signs it with a key outside of the repository. The first run creates the key.
# Keep a backup of the key: without it nobody can update the app, only remove and install it again.
set -euo pipefail
cd "$(dirname "$0")/.."
keys="${ROUTECOMPANION_KEYS:-$HOME/.config/routecompanion-signing}"
run() { docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/src" -v "$keys:/keys" -w /src routecompanion-build "$@"; }

./gradle.sh -q :app:lintRelease :app:assembleRelease
if [ ! -f "$keys/release.jks" ]; then
  mkdir -p "$keys" && chmod 700 "$keys"
  (umask 077 && head -c 24 /dev/urandom | base64 | tr -d '/+=\n' > "$keys/password")
  run keytool -genkeypair -keystore /keys/release.jks -storetype PKCS12 -storepass:file /keys/password \
    -alias routecompanion -keyalg RSA -keysize 4096 -validity 18250 -dname "CN=routecompanion"
  chmod 600 "$keys/release.jks"
  echo "New signing key in $keys - make a backup"
fi
version=$(sed -n 's/.*versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
apk="app/build/outputs/apk/release/routecompanion-$version.apk"
signer=(run java -jar /opt/android-sdk/build-tools/36.0.0/lib/apksigner.jar)
"${signer[@]}" sign --ks /keys/release.jks --ks-pass file:/keys/password --out "$apk" app/build/outputs/apk/release/app-release-unsigned.apk
"${signer[@]}" verify --print-certs "$apk" | grep -E 'certificate (DN|SHA-256)'
ls -lh "$apk"
