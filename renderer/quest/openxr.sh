#!/usr/bin/env bash
# Run from the APK staging directory. Both Quest builds use this same ARM64 loader.
set -euo pipefail
artifact=org/khronos/openxr/openxr_loader_for_android/1.1.43/openxr_loader_for_android-1.1.43.aar
for base in https://repo.maven.apache.org/maven2 https://repo1.maven.org/maven2 https://maven-central.storage-download.googleapis.com/maven2; do
    if curl -fsSL --connect-timeout 10 --max-time 60 "$base/$artifact" -o xr.tmp && unzip -tq xr.tmp; then
        mv xr.tmp xr.aar
        unzip -qo xr.aar 'prefab/modules/headers/include/*' 'prefab/modules/openxr_loader/libs/android.arm64-v8a/*'
        loader=prefab/modules/openxr_loader/libs/android.arm64-v8a/libopenxr_loader.so
        echo "713e3bb8d955254c670acc1c4899a65cb8c930e97dd9958bf37ea922d72b7a06  $loader" | sha256sum -c -
        cp "$loader" lib/arm64-v8a/
        exit 0
    fi
done
echo 'OpenXR 1.1.43 unavailable from Maven Central and its mirrors' >&2
exit 1
