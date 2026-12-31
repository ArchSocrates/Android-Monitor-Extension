#!/bin/sh
# Builds Voyager-v<versionName>.apk (phones and tablets) and Voyager-v<versionName>-laptop.apk
# (Waydroid on an x86-64 computer). Needs JDK 17, Gradle 8.9+ and the Android SDK.
set -eu
cd "$(dirname "$0")"
VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml)
# Local test key, ignored by git. A new key means uninstalling the old app first.
[ -f key.jks ] || keytool -genkeypair -keystore key.jks -storepass android -keypass android \
  -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Voyager"
gradle --no-daemon assembleRelease
cp build/outputs/apk/release/Voyager-arm64-v8a-release.apk "Voyager-v$VERSION.apk"
cp build/outputs/apk/release/Voyager-x86_64-release.apk "Voyager-v$VERSION-laptop.apk"
