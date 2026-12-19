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
