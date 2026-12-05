#!/bin/sh
# Builds DisplayTest-v<versionName>.apk on Ubuntu 24.04. Install the tools first:
#   sudo apt-get install default-jdk aapt apksigner zipalign dalvik-exchange android-sdk-platform-23
set -eu
cd "$(dirname "$0")"
JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml)
rm -rf build && mkdir -p build/obj
javac --release 8 -cp "$JAR" -d build/obj src/test/display/*.java
dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/obj
aapt package -f -M AndroidManifest.xml -I "$JAR" -F build/unaligned.apk
(cd build && aapt add unaligned.apk classes.dex)
zipalign -f -p 4 build/unaligned.apk build/aligned.apk
# Local test key, ignored by git. A new key means uninstalling the old app first.
[ -f key.jks ] || keytool -genkeypair -keystore key.jks -storepass android -keypass android \
  -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Display Test"
apksigner sign --ks key.jks --ks-pass pass:android --out "DisplayTest-v$VERSION.apk" build/aligned.apk
