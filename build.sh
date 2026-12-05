#!/bin/sh
# Builds DisplayTest-v<versionName>.apk. Needs JDK 17, Gradle 8.9+ and the Android SDK.
set -eu
cd "$(dirname "$0")"
VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml)
# Local test key, ignored by git. A new key means uninstalling the old app first.
[ -f key.jks ] || keytool -genkeypair -keystore key.jks -storepass android -keypass android \
  -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Display Test"
gradle --no-daemon assembleRelease
cp build/outputs/apk/release/DisplayTest-release.apk "DisplayTest-v$VERSION.apk"
