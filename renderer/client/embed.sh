#!/usr/bin/env bash
# Keep the preview's JNI libraries out of the launcher's shared library namespace.
set -euo pipefail
dest=android/bridge/plugin/src/main
runtime="$dest/java/dev/voxyquest/runtime"
assets="$dest/assets/voxyclient"
mkdir -p "$runtime" "$assets/native"
cp renderer/runtime/Runtime{Service,Setup}.java renderer/client/ClientActivity.java "$runtime/"
cp -R build/client/assets/. "$assets/"
cp build/client/lib/arm64-v8a/*.so "$assets/native/"
test ! -e "$assets/client.jar"

# Each game has its own pinned classpath and remapped device. Share the native
# bundle and Java runtime in the APK. Do not copy client jars or mappings.
for version in 1.21.8 1.21.10; do
    python3 renderer/client/profiles.py "$version" "$ABI"
    mkdir -p "$assets/$version"
    cp "build/gles-$version/assets/"{bootstrap.jar,client.txt,index.txt,objects.txt,libraries.txt,voxyxr.jar,fabric.txt} "$assets/$version/"
done
