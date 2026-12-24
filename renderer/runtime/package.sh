#!/usr/bin/env bash
set -euo pipefail
src="$(cd "$(dirname "$0")" && pwd)"
cd "$1"
tools="$ANDROID_HOME/build-tools/35.0.0"
platform="$ANDROID_HOME/platforms/android-35/android.jar"
manifest="$src/../client/AndroidManifest.xml"
sources=("$src"/{RuntimeService,RuntimeSetup,XrProbe}.java "$src/../client/ClientActivity.java" "$src"/../../launcher/*.java)
mv assets payload
mkdir -p assets
mv payload assets/voxyclient
cp "$src/../../launcher/meadow.webp" assets/meadow.webp
mkdir -p assets/voxyclient/native
cp lib/*/*.so assets/voxyclient/native/
# The OpenXR loader ships as a normal native library, as in any other Quest app.
rm -f assets/voxyclient/native/libopenxr_loader.so
apk=VoxyQuest-Alpha.apk
flags=()
if [[ "$TARGET" == x86_64 ]]; then
    flags+=(--debug-mode)
elif [[ -z "${VQ_KEYSTORE_B64:-}" ]]; then
    echo '::warning::VQ_KEYSTORE_B64 is not set. This APK has a temporary key and cannot update an installed VoxyQuest.'
fi
"$tools/aapt2" link "${flags[@]}" -I "$platform" --manifest "$manifest" -A assets -o base.apk
mkdir android
# Unpacks Java 25, see prepare.py.
kept="${RUNNER_TEMP:-$PWD}/tools/xz-1.10.jar"
mkdir -p "$(dirname "$kept")"
[[ -s "$kept" ]] || curl -fsSL --retry 6 --retry-all-errors --retry-max-time 240 https://repo1.maven.org/maven2/org/tukaani/xz/1.10/xz-1.10.jar -o "$kept"
cp "$kept" xz.jar
echo '95c63c1a55b22dd6453890a419cc1a640f790bbf7d8ae82db1e30aefefb08888  xz.jar' | sha256sum -c
javac --release 8 -cp "$platform:xz.jar" -d android "${sources[@]}"
"$tools/d8" --min-api 29 --lib "$platform" --output . android/dev/voxyquest/runtime/*.class xz.jar
zip -q base.apk classes.dex
if [[ "$TARGET" == aarch64 ]]; then zip -q base.apk lib/arm64-v8a/libopenxr_loader.so; fi
"$tools/zipalign" -f 4 base.apk aligned.apk
signed=
if [[ -n "${VQ_KEYSTORE_B64:-}" && "$TARGET" == aarch64 ]]; then
    # A pasted secret often ends in a line break.
    export VQ_STORE_PASSWORD="$(printf %s "${VQ_STORE_PASSWORD:-}" | tr -d "[:space:]")"
    # The app itself is fine without them, and publish.sh signs it again and checks the key.
    # Say what is wrong, but nothing of what the secrets hold.
    wrong=
    if ! printf %s "$VQ_KEYSTORE_B64" | tr -d "[:space:]" | base64 -d > check.jks 2>/dev/null; then wrong='VQ_KEYSTORE_B64 holds something else than the text of its file'
    elif [[ $(stat -c %s check.jks) -lt 1000 ]]; then wrong='VQ_KEYSTORE_B64 is too short, so a part of the text is missing'
    elif [[ -z "$VQ_STORE_PASSWORD" ]]; then wrong='VQ_STORE_PASSWORD is missing or empty'
    elif ! said=$("$tools/apksigner" sign --ks check.jks --ks-pass env:VQ_STORE_PASSWORD --out "$apk" aligned.apk 2>&1); then
        if grep -qi "password" <<< "$said"; then wrong='VQ_STORE_PASSWORD is not the password of this key'
        else wrong='VQ_KEYSTORE_B64 is damaged or not complete'; fi
    else signed=yes; fi
    [[ -z "$wrong" ]] || echo "::warning::Not signed: $wrong. This APK has a temporary key and cannot update an installed VoxyQuest."
    rm -f check.jks
fi
if [[ -z "$signed" ]]; then
    keytool -genkeypair -keystore check.jks -storepass android -keypass android -alias alpha \
      -keyalg RSA -validity 3650 -dname "CN=VoxyQuest Test"
    "$tools/apksigner" sign --ks check.jks --ks-pass pass:android --out "$apk" aligned.apk
fi
rm -f check.jks
"$tools/apksigner" verify --verbose "$apk"
"$tools/aapt2" dump xmltree "$apk" --file AndroidManifest.xml > manifest.txt
grep -F 'dev.voxyquest.runtime.Home' manifest.txt
grep -F 'dev.voxyquest.runtime.ClientActivity$Immersive' manifest.txt
# VR cannot find the headset's OpenXR runtime without these.
grep -F 'org.khronos.openxr.permission.OPENXR"' manifest.txt
grep -F 'org.khronos.openxr.runtime_broker;' manifest.txt
grep -F 'org.khronos.openxr.OpenXRRuntimeService' manifest.txt
unzip -Z1 "$apk" > entries
for name in assets/meadow.webp assets/voxyclient/{runtime.zip,bootstrap.jar,client.txt,libraries.txt,native/libvoxygpu.so} classes.dex; do
    grep -Fx "$name" entries
done
if [[ "$TARGET" == aarch64 ]]; then grep -Fx lib/arm64-v8a/libopenxr_loader.so entries; fi
if grep -Ei 'client\.jar|libltw|mobileglues|questcraft|godot|pojlib' entries; then exit 1; fi
