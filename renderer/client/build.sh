#!/usr/bin/env bash
set -euo pipefail
dst="$PWD/build/client"
lib="$dst/lib/$ABI"
mkdir -p "$lib" "$dst/assets/licenses"
cp "$RUNNER_TEMP/bindings-$ABI"/* "$lib/"
cp "$RUNNER_TEMP/audio-$ABI"/{libopenal.so,OpenAL-Soft.txt} "$lib/"
mv "$lib/"*.txt "$dst/assets/licenses"
case "$TARGET" in
  aarch64) jna=android-aarch64; expected=3355b63c87ad50b6d04ef0c600c206680c792d39;;
  x86_64) jna=android-x86-64; expected=4b5dc2294d14d8294a34d709da416e18a586f87c;;
  *) exit 2;;
esac
base=https://raw.githubusercontent.com/java-native-access/jna/695ae749e7bfd92f88324147c5d96b7129efec3e
curl -fsSL --retry 3 "$base/dist/$jna.jar" -o "$dst/jna.jar"
test "$(git hash-object "$dst/jna.jar")" = "$expected"
unzip -p "$dst/jna.jar" '*libjnidispatch.so' > "$lib/libjnidispatch.so"
test -s "$lib/libjnidispatch.so"
curl -fsSL --retry 3 "$base/LICENSE" -o "$dst/assets/licenses/JNA.txt"
cp /usr/share/common-licenses/Apache-2.0 "$dst/assets/licenses/Apache-2.0.txt"
sed -i '1iPremain-Class: dev.voxyquest.runtime.ClientPlatform' "$dst/client.mf"
javac --add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED -proc:none -cp "$dst/client.jar:$dst/libraries/*" -d "$dst/classes" renderer/client/{ClientEntry,ClientPlatform,LiveVr,Gles}.java
javac --release 21 -proc:none -cp "$dst/classes:$dst/client.jar:$dst/libraries/*" -d "$dst/classes/device" renderer/client/{VoxyDevice,Transfers,Programs,Pass}.java
if [[ "${1:-}" != embed ]]; then
    vr="$dst/vivecraft"
    python3 renderer/client/vivecraft/resolve.py "$dst"
    javac --release 21 -proc:none -cp "$vr/mc.jar:$vr/vivecraft.jar:$dst/libraries/*" -d "$vr/classes" renderer/client/vivecraft/*.java
    java -ea -cp "$vr/classes:$dst/libraries/*" dev.voxyquest.vivecraft.PoseTest
fi
xr=()
if [[ "$TARGET" == aarch64 ]]; then
    loader="$PWD/renderer/quest/openxr.sh"
    (cd "$dst" && bash "$loader")
    xr=(-DVOXY_XR -I"$dst/prefab/modules/headers/include" renderer/stereo.cpp -L"$lib" -lopenxr_loader -llog)
fi
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/${TARGET}-linux-android29-clang++" \
    -O2 -std=c++17 -Wall -Werror -shared -fPIC -static-libstdc++ renderer/client/gpu.cpp "${xr[@]}" \
    -landroid -lEGL -lGLESv3 -Wl,--no-undefined,-z,max-page-size=16384 -o "$lib/libvoxygpu.so"
jar cfm "$dst/assets/bootstrap.jar" "$dst/client.mf" -C "$dst/classes" . -C "$dst" client.properties
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/${TARGET}-linux-android29-clang++" \
    -O2 -std=c++17 -Wall -Werror -shared -fPIC -static-libstdc++ -DVOXY_CLIENT_ONLY \
    renderer/runtime/host.cpp -ldl -Wl,--no-undefined,-z,max-page-size=16384 -o "$lib/libvoxyhost.so"
if [[ "${1:-}" != embed ]]; then bash renderer/runtime/package.sh "$dst" client; fi

