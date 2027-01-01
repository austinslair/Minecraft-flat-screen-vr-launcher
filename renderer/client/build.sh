#!/usr/bin/env bash
set -euo pipefail
dst="$PWD/build/client"
lib="$dst/lib/$ABI"
mkdir -p "$lib" "$dst/assets/licenses"
# The other versions, next to everything else. Finished ones are kept between builds, under
# a key made of all their sources. One of the emulator tests needs one of the older ones.
classic=()
modern=()
newest=()
if [[ "${PART:-}" == older ]]; then classic=(1.20.1); fi
# The same with Forge and NeoForge, see forge/target.py.
case "${PART:-}" in
    neoforge) classic=(1.21.1-neoforge);;
    neoforge20) classic=(1.20.1-neoforge);;
    forge) classic=(1.21.1-forge);;
    forge20) classic=(1.20.1-forge);;
    # The oldest and the newest of them.
    forge18) classic=(1.18.2-forge);;
    neoforge21) classic=(1.21.5-neoforge);;
esac
if [[ "${PART:-}" == newest ]]; then newest=(26.4.1); fi
if [[ "${PART:-}" == previous ]]; then newest=(26.3); fi
if [[ "${PART:-}" == second26 ]]; then newest=(26.2); fi
if [[ "${PART:-}" == first26 ]]; then newest=(26.1.2); fi
if [[ "$TARGET" == aarch64 ]]; then
    newest=(26.1.2 26.2 26.3 26.4.1)
    modern=(1.21.8 1.21.10)
    classic=(1.18.2 1.19.2 1.19.4 1.20.1 1.20.4 1.20.6 1.21.1 1.21.3 1.21.4 1.21.5
        $(python3 -I -c 'exec(open("renderer/client/forge/versions.py").read());print(*TARGETS)'))
fi
# Several versions bring the same file at the same time. Each writes its own copy and puts it there in one go.
share() {
    cp "$1" "$2/.${1##*/}.$BASHPID"
    mv -f "$2/.${1##*/}.$BASHPID" "$2/${1##*/}"
}
export -f share
profile() {
    ready="$VOXY_READY/$2"
    mkdir -p "$3/assets/$2"
    if [[ -f "$ready/done" ]]; then
        cp "$ready"/*.{jar,txt} "$3/assets/$2/"
        if [[ -f "$ready/runtime25.xz" ]]; then share "$ready/runtime25.xz" "$3/assets"; fi
        echo "Kept profile $2"
        return
    fi
    log="build/profile-$2.log"
    if ! python3 "renderer/client/$1.py" "$2" "$ABI" > "$log" 2>&1; then cat "$log"; return 1; fi
    tail -n 1 "$log"
    cp "build/gles-$2/assets/"{bootstrap.jar,client.txt,index.txt,objects.txt,libraries.txt,voxyxr.jar,fabric.txt} "$3/assets/$2/"
    if [[ -f "build/gles-$2/assets/jvm.txt" ]]; then cp "build/gles-$2/assets/jvm.txt" "$3/assets/$2/"; fi
    rm -rf "$ready"
    mkdir -p "$ready"
    cp "$3/assets/$2"/* "$ready/"
    # All versions from 26 on share it.
    if [[ -f "build/gles-$2/assets/runtime25.xz" ]]; then cp "build/gles-$2/assets/runtime25.xz" "$ready/"; share "$ready/runtime25.xz" "$3/assets"; fi
    touch "$ready/done"
}
export -f profile
export ABI VOXY_READY="$RUNNER_TEMP/ready" VOXY_RUNTIME="$RUNNER_TEMP/java25"
# Minecraft 26 is made of classes for Java 25, and so is everything that links to them.
if [[ -n "${JAVA_HOME_25_X64:-}" ]]; then export VOXY_JDK25="$JAVA_HOME_25_X64"; fi
{
    for version in "${newest[@]}"; do echo named "$version" "$dst"; done
    for version in "${modern[@]}"; do echo profiles "$version" "$dst"; done
    for version in "${classic[@]}"; do echo classic "$version" "$dst"; done
} | xargs -r -P 4 -L 1 bash -c 'set -e; profile "$@"' _ &
versions=$!
cp "$RUNNER_TEMP/bindings-$ABI"/* "$lib/"
cp "$RUNNER_TEMP/audio-$ABI"/{libopenal.so,OpenAL-Soft.txt} "$lib/"
cp "$RUNNER_TEMP/fonts-$ABI"/{libfreetype.so,FreeType.txt} "$lib/"
cp "$RUNNER_TEMP/quic-$ABI"/{libnetty_quiche_*.so,NettyQuic.txt} "$lib/"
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
