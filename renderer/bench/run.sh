#!/usr/bin/env bash
# Plays a fixed scene in Minecraft 26.3 with the real renderer and Vivecraft, and measures
# every frame. This shows what the processor has to do. It cannot show the speed of a headset.
#   run.sh setup            builds everything and makes the world, once
#   run.sh build            only builds, after a change
#   run.sh run <name>       measures, and leaves the results in $BENCH/results/<name>
# BENCH is the working directory. BENCH_NOOP=1 leaves out all drawing, so that only the
# work of Java, this renderer and the front of the driver is left.
# BENCH_FLAT=1 plays in a window instead of VR.
set -euo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd)"
bench="${BENCH:?Set BENCH to a working directory}"
jdk="${VOXY_JDK25:-/usr/lib/jvm/java-25-openjdk-amd64}"
version="${BENCH_VERSION:-26.3}" # Only 26.3 has VR.
profile="$repo/build/gles-$version"
unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS
native() {
    mkdir -p "$bench/jni" "$bench/natives"
    # Android declares two functions a little differently.
    sed -E 's/(AttachCurrentThread(AsDaemon)?)\(void \*\*/\1(JNIEnv **/;s/(functions->AttachCurrentThread(AsDaemon)?\(this, )penv/\1(void**)penv/' "$jdk/include/jni.h" > "$bench/jni/jni.h"
    clang++ -O2 -g -std=c++17 -Wall -shared -fPIC -DVOXY_BENCH -I"$bench/jni" -I"$repo/renderer/bench" -I"$jdk/include/linux" \
        "$repo"/renderer/client/{gpu,glbridge}.cpp -lEGL -lGLESv2 -ldl -Wl,--no-undefined -o "$bench/natives/libvoxygpu.so"
}
java_() {
    [[ -n "${BENCH_QUICK:-}" ]] || (cd "$repo" && rm -rf "$profile"/{classes,source,vivecraft} && VOXY_RUNTIME="$bench/java25" python3 renderer/client/named.py "$version" x86_64 > "$bench/profile.log" 2>&1) || { tail -30 "$bench/profile.log"; exit 1; }
    ln -sfn "$profile/client.jar" "$bench/client.jar"
    ln -sfn "$profile/libraries" "$bench/libraries"
    mkdir -p "$bench/classes" "$bench/mod"
    "$jdk/bin/javac" -proc:none -cp "$profile/classes:$profile/client.jar:$profile/libraries/*:$profile/vivecraft/loader/*" -d "$bench/mod" "$repo/renderer/bench/Bench.java"
    "$jdk/bin/javac" -proc:none -cp "$profile/classes" -d "$bench/classes" "$repo/renderer/bench/Start.java"
    cp "$profile/assets/bootstrap.jar" "$bench/bootstrap.jar"
    cp "$profile/vivecraft/vivecraft.jar" "$bench/vivecraft.jar"
    cp "$profile/assets/voxyxr.jar" "$bench/voxyxr.jar"
    unzip -p "$bench/voxyxr.jar" fabric.mod.json | sed 's/"entrypoints":{/"entrypoints":{"client":["dev.voxyquest.bench.Bench"],/' > "$bench/mod/fabric.mod.json"
    "$jdk/bin/jar" uf "$bench/voxyxr.jar" -C "$bench/mod" .
    ln -sfn "$profile/vivecraft/loader" "$bench/fabric"
}
start() {
    cd "$bench"
    mkdir -p game
    printf '%s\n' renderDistance:16 simulationDistance:12 maxFps:260 enableVsync:false tutorialStep:none onboardAccessibility:false \
        pauseOnLostFocus:false skipMultiplayerWarning:true joinedFirstServer:true soundCategory_master:0.0 > game/options.txt
    rm -f client-ready picture turning single frames.csv phases.csv ./*.ppm shenandoah-trial
    # The same choices as host.cpp makes for a headset.
    # shellcheck disable=SC2086
    EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 LD_LIBRARY_PATH="$bench/natives" timeout "${BENCH_MOST:-400}" ${BENCH_BEFORE:-} "$jdk/bin/java" \
        -Xms1g -Xmx2560m -XX:SoftMaxHeapSize=1536m -XX:ActiveProcessorCount=4 -Djava.awt.headless=true -Duser.dir="$bench" -Duser.home="$bench" \
        -XX:+UnlockExperimentalVMOptions -XX:+UseShenandoahGC -XX:ShenandoahGCMode=generational -XX:+ExplicitGCInvokesConcurrent -XX:ConcGCThreads=2 -XX:-ShenandoahPacing -XX:-UseNUMA \
        -XX:MetaspaceSize=192m -XX:ShenandoahInitFreeThreshold=30 -XX:CICompilerCount=3 -XX:+UnlockDiagnosticVMOptions -XX:+WhiteBoxAPI \
        -XX:-UseTypeSpeculation -XX:TypeProfileLevel=0 -XX:-UseProfiledLoopPredicate -XX:Tier4InvocationThreshold=15000 -XX:Tier4MinInvocationThreshold=2000 -XX:Tier4CompileThreshold=40000 -Xlog:disable -Xlog:all=error:stderr \
        --add-exports=java.base/jdk.internal.misc=ALL-UNNAMED -javaagent:"$bench/bootstrap.jar" -Djava.library.path="$bench/natives" \
        -Dorg.lwjgl.librarypath="$bench/natives" -Dorg.lwjgl.system.allocator=system -Dvoxy.quest=true -Dbench.mode="$1" ${BENCH_JAVA:-} \
        -cp bootstrap.jar:client.jar:classes dev.voxyquest.bench.Start > run.log 2>&1
}
case "${1:-}" in
    build) native & java_; wait;;
    player) BENCH_QUICK=1 java_;;
    setup) native & java_; wait; rm -rf "$bench/game/saves/Bench"; start setup;;
    native) native;;
    run) name="${2:?A name for the result}"
        rm -rf "$bench/kept"; cp -r "$bench/game/saves/Bench" "$bench/kept"
        start run || echo "The game ended with $?"
        rm -rf "$bench/game/saves/Bench"; mv "$bench/kept" "$bench/game/saves/Bench" # Every run starts from the same world.
        mkdir -p "$bench/results/$name"
        cp "$bench"/{frames.csv,phases.csv,run.log} "$bench/results/$name/"
        [[ ! -f "$bench/profile.jfr" ]] || mv "$bench/profile.jfr" "$bench/results/$name/"
        cp "$bench"/*.ppm "$bench/results/$name/" 2>/dev/null || true
        python3 "$repo/renderer/bench/report.py" "$bench/results/$name"
        grep -ao "Threads: .*" "$bench/run.log" || true;;
    *) sed -n 2,9p "$0"; exit 2;;
esac
