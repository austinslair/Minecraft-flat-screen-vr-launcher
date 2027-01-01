#!/usr/bin/env bash
set -euo pipefail
dst="$PWD/build/client"
lib="$dst/lib/$ABI"
mkdir -p "$lib" "$dst/assets/licenses"
VOXY_APP="$dst" bash renderer/client/versions.sh &
versions=$!
cp "$RUNNER_TEMP/bindings-$ABI"/* "$lib/"
cp "$RUNNER_TEMP/audio-$ABI"/{libopenal.so,OpenAL-Soft.txt} "$lib/"
cp "$RUNNER_TEMP/fonts-$ABI"/{libfreetype.so,FreeType.txt} "$lib/"
cp "$RUNNER_TEMP/quic-$ABI"/{libnetty_quiche_*.so,NettyQuic.txt} "$lib/"
cp "$RUNNER_TEMP/webrtc-$ABI"/{libdatachannel-java.so,WebRTC.txt} "$lib/"
cp "$RUNNER_TEMP/glsl-$ABI"/{libvoxyglsl.so,glslang.txt,SPIRV-Cross.txt} "$lib/"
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
cp renderer/client/forge/ASM-LICENSE.txt "$dst/assets/licenses/ASM.txt"
cp /usr/share/common-licenses/Apache-2.0 "$dst/assets/licenses/Apache-2.0.txt"
sed -i '1iPremain-Class: dev.voxyquest.runtime.ClientPlatform' "$dst/client.mf"
javac --add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED -proc:none -cp "$dst/client.jar:$dst/libraries/*" -d "$dst/classes" renderer/client/{ClientEntry,ClientPlatform,Preload,FilePicker,FileDialog,Warmup,Workers,VivecraftHooks,ModHooks,GlBridge,Gles,SectionDraws,Echo}.java
javac --release 21 -proc:none -cp "$dst/classes:$dst/client.jar:$dst/libraries/*" -d "$dst/classes/device" renderer/client/{VoxyDevice,Transfers,Programs,Pass}.java
(
    vr="$dst/vivecraft"
    python3 renderer/client/vivecraft/resolve.py "$dst"
    javac --release 21 -proc:none -cp "$dst/classes:$vr/mc.jar:$vr/vivecraft.jar:$vr/loader/*:$dst/libraries/*" -d "$vr/classes" renderer/client/vivecraft/{QuestStartup,QuestEyes,QuestGraphics,QuestFrame,QuestProvider,QuestItems,QuestTerrain,QuestCull,QuestEcho,QuestTicks,QuestBuild,SectionValues,TouchInput,ModKeys,PoseTest}.java renderer/client/vivecraft/QuestRenderer.java renderer/client/QuestLoop.java
    javac --add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED -proc:none -cp "$vr/loader/*" -d "$vr/check" renderer/client/{FabricCheck,VivecraftHooks}.java
    echo 'Premain-Class: dev.voxyquest.runtime.VivecraftHooks' > "$vr/check.mf"
    jar cfm "$vr/check.jar" "$vr/check.mf" -C "$vr/check" .
    echo '{"schemaVersion":1,"id":"voxyxr","version":"1.0.0","environment":"client","entrypoints":{"preLaunch":["dev.voxyquest.vivecraft.QuestStartup"]},"depends":{"vivecraft":"*"}}' > "$vr/classes/fabric.mod.json"
    java -ea -cp "$vr/classes:$dst/libraries/*" dev.voxyquest.vivecraft.PoseTest
    rm "$vr/classes/dev/voxyquest/vivecraft/PoseTest.class"
    cp "$vr/device.jar" "$vr/voxyxr.jar"
    jar uf "$vr/voxyxr.jar" -C "$vr/classes" . -C "$dst/classes" dev
    (cd "$vr" && java -Dvoxy.checkOnly=true --add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED -javaagent:check.jar -cp "check.jar:loader/*:../client.jar:../libraries/*" dev.voxyquest.runtime.FabricCheck "$vr/vivecraft.jar" "$vr/voxyxr.jar")
    cp "$vr/voxyxr.jar" "$dst/assets/"
)
xr=()
if [[ "$TARGET" == aarch64 ]]; then
    loader="$PWD/renderer/quest/openxr.sh"
    (cd "$dst" && bash "$loader")
    xr=(-DVOXY_XR -I"$dst/prefab/modules/headers/include" renderer/stereo.cpp -L"$lib" -lopenxr_loader)
fi
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/${TARGET}-linux-android29-clang++" \
    -O2 -std=c++17 -Wall -Werror -shared -fPIC -static-libstdc++ renderer/client/{gpu,glbridge}.cpp "${xr[@]}" \
    -landroid -llog -lEGL -lGLESv3 -ldl -Wl,--no-undefined,-z,max-page-size=16384 -o "$lib/libvoxygpu.so"
jar cfm "$dst/assets/bootstrap.jar" "$dst/client.mf" -C "$dst/classes" dev -C "$dst" client.properties
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/${TARGET}-linux-android29-clang++" \
    -O2 -std=c++17 -Wall -Werror -shared -fPIC -static-libstdc++ \
    renderer/runtime/host.cpp -ldl -Wl,--no-undefined,-z,max-page-size=16384 -o "$lib/libvoxyhost.so"
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/${TARGET}-linux-android29-clang++" \
    -O2 -std=c++17 -Wall -Werror -shared -fPIC -static-libstdc++ \
    renderer/runtime/sound.cpp -laaudio -Wl,--no-undefined,-z,max-page-size=16384 -o "$lib/libjsound.so"
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/${TARGET}-linux-android29-clang++" \
    -O2 -std=c++17 -Wall -Werror -shared -fPIC -nostdlib++ renderer/runtime/musl.cpp \
    -Wl,--no-as-needed -lm -ldl -Wl,--no-undefined,-z,max-page-size=16384,-soname,"libc.musl-$TARGET.so.1" -o "$lib/libc-musl-android.so"
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/${TARGET}-linux-android29-clang++" \
    -O2 -std=c++17 -Wall -Werror -shared -fPIC -nostdlib++ -fno-builtin -fno-threadsafe-statics -DVOXY_NAMES renderer/runtime/musl.cpp \
    -Wl,-z,global,--no-undefined,-z,max-page-size=16384 -o "$lib/libvoxynames.so"
ndk="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
"$ndk/bin/llvm-strip" "$ndk/sysroot/usr/lib/$TARGET-linux-android/libc++_shared.so" -o "$lib/libc++_shared.so"
wait "$versions"
bash renderer/runtime/package.sh "$dst"
