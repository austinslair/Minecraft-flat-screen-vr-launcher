#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
dst="$PWD/../../build/quest"
tools="$ANDROID_HOME/build-tools/35.0.0"
mkdir -p "$dst/lib/arm64-v8a"
cp AndroidManifest.xml "$dst"
src="$PWD"
cd "$dst"
curl -fsSL --retry 3 https://repo.maven.apache.org/maven2/org/khronos/openxr/openxr_loader_for_android/1.1.43/openxr_loader_for_android-1.1.43.aar -o xr.aar
unzip -qo xr.aar 'prefab/modules/headers/include/*' 'prefab/modules/openxr_loader/libs/android.arm64-v8a/*'
cp prefab/modules/openxr_loader/libs/android.arm64-v8a/libopenxr_loader.so lib/arm64-v8a/
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang++" \
    -std=c++17 -O2 -Wall -Werror -Wno-missing-field-initializers -shared -fPIC -static-libstdc++ \
    -Iprefab/modules/headers/include "$src/quest.cpp" "$src/../bridge/upload.cpp" "$src/../stereo.cpp" \
    -Llib/arm64-v8a -lopenxr_loader -lGLESv3 -lEGL -landroid -llog -Wl,--no-undefined,-z,max-page-size=16384 \
    -o lib/arm64-v8a/libstereo_test.so
"$tools/aapt2" link -I "$ANDROID_HOME/platforms/android-35/android.jar" --manifest AndroidManifest.xml -o raw.apk
platform="$ANDROID_HOME/platforms/android-35/android.jar"
mkdir -p classes
javac --release 8 -cp "$platform" -d classes "$src/BridgeActivity.java" "$src/../bridge/MeshBridge.java" "$src/../bridge/BlockSection.java"
"$tools/d8" --min-api 29 --lib "$platform" --output . classes/dev/voxyquest/bridge/*.class
zip -q raw.apk classes.dex lib/arm64-v8a/*.so
"$tools/zipalign" -f 4 raw.apk aligned.apk
keytool -genkeypair -keystore test.jks -storepass android -keypass android -alias stereo -keyalg RSA -validity 365 -dname "CN=Stereo Test"
"$tools/apksigner" sign --ks test.jks --ks-pass pass:android --out VoxyQuest-Chunk-Test.apk aligned.apk
"$tools/apksigner" verify --verbose VoxyQuest-Chunk-Test.apk
"$tools/aapt" dump badging VoxyQuest-Chunk-Test.apk | head -30 || true
