#!/bin/bash
# Builds the signed Android release and its update signature.
#   Tools/build-apk.sh <version> [out dir, default build/release]
# Gives Lanes-<version>.apk (what the in-app updater looks for), Lanes-<version>.apk.sig (Ed25519, the same release
# key as the macOS zip) and Lanes.apk (fixed name for the README's «Download for Android» button).
# The APK signing key is in this Mac's login keychain (service app.lanes.android-release): it is written to a private
# temporary file for the build and removed right after. Losing it means no more automatic updates for Android users,
# so keep a backup of the keychain.
set -euo pipefail
cd "$(dirname "$0")/.."
VER="${1:-}"; OUT="${2:-build/release}"
[[ "$VER" =~ ^[0-9]+(\.[0-9]+)*$ ]] || { echo "usage: Tools/build-apk.sh <version> [out dir]"; exit 1; }
[[ -f android/app/libs/libbox.aar ]] || { echo "Нет движка для Android: запустите Tools/build-libbox.sh"; exit 1; }
security find-generic-password -s app.lanes.android-release -a keystore >/dev/null 2>&1 || { echo "Нет ключа подписи Android в связке ключей"; exit 1; }

TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
( umask 077; security find-generic-password -s app.lanes.android-release -a keystore -w | base64 -d > "$TMP/release.jks" )
export LANES_KS_FILE="$TMP/release.jks"
LANES_KS_PASS=$(security find-generic-password -s app.lanes.android-release -a keystore-password -w); export LANES_KS_PASS
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21}"
(cd android && ./gradlew -q :app:testDebugUnitTest :app:assembleRelease -PlanesVersion="$VER")
unset LANES_KS_PASS

APK=android/app/build/outputs/apk/release/app-release.apk
[[ -f "$APK" ]] || { echo "APK не собран"; exit 1; }
mkdir -p "$OUT"
cp "$APK" "$OUT/Lanes-$VER.apk"
cp "$APK" "$OUT/Lanes.apk"
[[ -x build/release-key ]] || swiftc -O Tools/release-key.swift -o build/release-key 2>/dev/null
build/release-key sign "$OUT/Lanes-$VER.apk" > "$OUT/Lanes-$VER.apk.sig"
echo "apk: $(du -h "$OUT/Lanes-$VER.apk" | cut -f1), signed"
