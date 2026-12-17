#!/bin/bash
# Baut die signierte Release-APK von Launchify.
#   REV=<n> packaging/baue-apk.sh   -> Version 0.1.<n>
# ABLAGE=<ordner> (Standard /mnt/data/Software/launchify, "-" = keine Ablage; vorhandene Dateien werden nie überschrieben)
set -euo pipefail
cd "$(dirname "$0")/.."
: "${REV:?REV=<n> angeben}"
VERSION="0.1.$REV"
KEYS="${KEYS:-$HOME/.android-keys}"
ABLAGE="${ABLAGE:-/mnt/data/Software/launchify}"
DATEI="Launchify-${VERSION}.apk"
if [ "$ABLAGE" != - ] && [ -e "$ABLAGE/$DATEI" ]; then echo "$DATEI liegt schon in $ABLAGE – REV erhöhen."; exit 1; fi
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}" ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export LAUNCHIFY_VERSION="$VERSION" LAUNCHIFY_CODE="$REV"
export KEYSTORE_FILE="$KEYS/jellyfin-tt.jks" SIGNING_KEY_ALIAS=jellyfin-tt
KEYSTORE_PASSWORD="$(cat "$KEYS/jellyfin-tt.pass")"; export KEYSTORE_PASSWORD SIGNING_KEY_PASSWORD="$KEYSTORE_PASSWORD"
./gradlew --no-daemon -q :app:assembleRelease
mkdir -p out && cp app/build/outputs/apk/release/app-release.apk "out/$DATEI" && ( cd out && sha256sum "$DATEI" > "$DATEI.sha256" )
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify "out/$DATEI" && echo ">> fertig: out/$DATEI"
if [ "$ABLAGE" != - ]; then
  mkdir -p "$ABLAGE" && cp -n "out/$DATEI" "out/$DATEI.sha256" "$ABLAGE/" && echo ">> abgelegt: $ABLAGE/$DATEI"
fi
