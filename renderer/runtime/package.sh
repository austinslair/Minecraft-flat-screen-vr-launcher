#!/usr/bin/env bash
set -euo pipefail
src="$(cd "$(dirname "$0")" && pwd)"
cd "$1"
tools="$ANDROID_HOME/build-tools/35.0.0"
platform="$ANDROID_HOME/platforms/android-35/android.jar"
manifest="$src/AndroidManifest.xml"
sources=("$src"/Runtime*.java)
libs=(lib/*/libvoxyhost.so)
apk=VoxyQuest-Runtime-Check.apk
if [[ "${2:-}" == client ]]; then
    manifest="$src/../client/AndroidManifest.xml"
    sources=("$src"/Runtime{Service,Setup}.java "$src/../client/ClientActivity.java")
    mv assets payload
    mkdir -p assets
    mv payload assets/voxyclient
    mkdir -p assets/voxyclient/native
    cp lib/*/*.so assets/voxyclient/native/
    libs=()
    apk=VoxyQuest-Client.apk
fi
"$tools/aapt2" link -I "$platform" --manifest "$manifest" -A assets -o base.apk
mkdir android
javac --release 8 -cp "$platform" -d android "${sources[@]}"
"$tools/d8" --min-api 29 --lib "$platform" --output . android/dev/voxyquest/runtime/*.class
zip -q base.apk classes.dex "${libs[@]}"
"$tools/zipalign" -f 4 base.apk aligned.apk
keytool -genkeypair -keystore check.jks -storepass android -keypass android -alias probe \
  -keyalg RSA -validity 365 -dname "CN=VoxyQuest Runtime Check"
"$tools/apksigner" sign --ks check.jks --ks-pass pass:android --out "$apk" aligned.apk
"$tools/apksigner" verify --verbose "$apk"
"$tools/aapt2" dump xmltree "$apk" --file AndroidManifest.xml > manifest.txt
grep -E "allowNativeHeapPointerTagging.*(false|0x0$)" manifest.txt
unzip -Z1 "$apk" > entries
prefix=assets
if [[ "${2:-}" == client ]]; then prefix=assets/voxyclient; fi
for name in "$prefix"/{runtime.zip,bootstrap.jar,client.txt,libraries.txt} classes.dex; do
  grep -Fx "$name" entries
done
if grep -F 'client.jar' entries; then exit 1; fi
