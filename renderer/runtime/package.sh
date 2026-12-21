#!/usr/bin/env bash
set -euo pipefail
src="$(cd "$(dirname "$0")" && pwd)"
cd "$1"
tools="$ANDROID_HOME/build-tools/35.0.0"
platform="$ANDROID_HOME/platforms/android-35/android.jar"
manifest="$src/../client/AndroidManifest.xml"
sources=("$src"/Runtime{Service,Setup}.java "$src/../client/ClientActivity.java" "$src"/../../launcher/*.java)
mv assets payload
mkdir -p assets
mv payload assets/voxyclient
cp "$src/../../launcher/meadow.webp" assets/meadow.webp
mkdir -p assets/voxyclient/native
cp lib/*/*.so assets/voxyclient/native/
apk=VoxyQuest-Alpha.apk
flags=()
if [[ "$TARGET" == x86_64 ]]; then
    flags+=(--debug-mode)
elif [[ -z "${VQ_KEYSTORE_B64:-}" ]]; then
    # Keep this UI test install separate from the previous temporary alpha key.
    flags+=(--rename-manifest-package dev.voxyquest.meadow)
fi
"$tools/aapt2" link "${flags[@]}" -I "$platform" --manifest "$manifest" -A assets -o base.apk
mkdir android
javac --release 8 -cp "$platform" -d android "${sources[@]}"
"$tools/d8" --min-api 29 --lib "$platform" --output . android/dev/voxyquest/runtime/*.class
zip -q base.apk classes.dex
"$tools/zipalign" -f 4 base.apk aligned.apk
if [[ -n "${VQ_KEYSTORE_B64:-}" && "$TARGET" == aarch64 ]]; then
    printf '%s' "$VQ_KEYSTORE_B64" | base64 -d > check.jks
    "$tools/apksigner" sign --ks check.jks --ks-pass env:VQ_STORE_PASSWORD --out "$apk" aligned.apk
else
    keytool -genkeypair -keystore check.jks -storepass android -keypass android -alias alpha \
      -keyalg RSA -validity 3650 -dname "CN=VoxyQuest Test"
    "$tools/apksigner" sign --ks check.jks --ks-pass pass:android --out "$apk" aligned.apk
fi
rm -f check.jks
"$tools/apksigner" verify --verbose "$apk"
"$tools/aapt2" dump xmltree "$apk" --file AndroidManifest.xml > manifest.txt
grep -F 'dev.voxyquest.runtime.Home' manifest.txt
grep -F 'dev.voxyquest.runtime.ClientActivity$Immersive' manifest.txt
unzip -Z1 "$apk" > entries
for name in assets/meadow.webp assets/voxyclient/{runtime.zip,bootstrap.jar,client.txt,libraries.txt,native/libvoxygpu.so} classes.dex; do
    grep -Fx "$name" entries
done
if grep -Ei 'client\.jar|libltw|mobileglues|questcraft|godot|pojlib' entries; then exit 1; fi
