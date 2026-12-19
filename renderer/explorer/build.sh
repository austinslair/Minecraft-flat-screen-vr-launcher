#!/usr/bin/env bash
set -euo pipefail
src="$(cd "$(dirname "$0")" && pwd)"
cd "$1"
lib=lib/${ABI:-arm64-v8a}
if [[ "$lib" == lib/arm64-v8a ]]; then
curl -fsSL --retry 3 https://repo.maven.apache.org/maven2/org/khronos/openxr/openxr_loader_for_android/1.1.43/openxr_loader_for_android-1.1.43.aar -o xr.aar
unzip -qo xr.aar 'prefab/modules/headers/include/*' 'prefab/modules/openxr_loader/libs/android.arm64-v8a/*'
cp prefab/modules/openxr_loader/libs/android.arm64-v8a/libopenxr_loader.so "$lib/"
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang++" \
    -std=c++17 -O2 -Wall -Werror -Wno-missing-field-initializers -shared -fPIC -static-libstdc++ \
    -Iprefab/modules/headers/include "$src/explorer.cpp" "$src/../stereo.cpp" \
    -L"$lib" -lopenxr_loader -lGLESv3 -lEGL -landroid -llog -Wl,--no-undefined,-z,max-page-size=16384 \
    -o "$lib/libexplorer.so"
fi
tools="$ANDROID_HOME/build-tools/35.0.0"
platform="$ANDROID_HOME/platforms/android-35/android.jar"
"$tools/aapt2" link -I "$platform" --manifest "$src/AndroidManifest.xml" -A assets -o vr-raw.apk
mkdir vrclasses vrdex
javac --release 8 -cp "$platform" -d vrclasses "$src"/ExplorerActivity.java "$src"/../runtime/Runtime{Setup,Service,Atlas}.java
"$tools/d8" --min-api 29 --lib "$platform" --output vrdex vrclasses/dev/voxyquest/runtime/*.class
zip -qj vr-raw.apk vrdex/classes.dex
zip -q vr-raw.apk "$lib"/*.so
"$tools/zipalign" -f -P 16 4 vr-raw.apk vr-aligned.apk
apk=VoxyQuest-Overworld-VR.apk
"$tools/apksigner" sign --ks check.jks --ks-pass pass:android --out "$apk" vr-aligned.apk
"$tools/apksigner" verify --verbose "$apk"
unzip -tq "$apk"
unzip -Z1 "$apk" > vrfiles.txt
for entry in classes.dex assets/runtime.zip assets/bootstrap.jar "$lib/libvoxyhost.so"; do grep -Fx "$entry" vrfiles.txt; done
if [[ "$lib" == lib/arm64-v8a ]]; then
  for entry in "$lib"/lib{explorer,openxr_loader}.so; do grep -Fx "$entry" vrfiles.txt; done
fi
if grep -E 'client.jar|libstereo_test|MobileGlues' vrfiles.txt; then exit 1; fi
