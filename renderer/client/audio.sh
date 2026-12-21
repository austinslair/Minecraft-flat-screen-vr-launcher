#!/usr/bin/env bash
set -euo pipefail
dst="$(realpath "$1")"
abi="$2"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
git init -q
git remote add origin https://github.com/kcat/openal-soft.git
git fetch --depth=1 -q origin dc7d7054a5b4f3bec1dc23a42fd616a0847af948
git checkout -q --detach FETCH_HEAD
cmake -S . -B build -G Ninja -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" \
    -DALSOFT_EXAMPLES=OFF -DALSOFT_UTILS=OFF -DALSOFT_TESTS=OFF -DALSOFT_BACKEND_OBOE=OFF \
    -DALSOFT_REQUIRE_OPENSL=ON -DALSOFT_INSTALL=OFF
cmake --build build --target OpenAL --parallel 3
cp -L build/libopenal.so "$dst/libopenal.so"
cp COPYING "$dst/OpenAL-Soft.txt"
echo "OpenAL Soft source: https://github.com/kcat/openal-soft/tree/$(git rev-parse HEAD)" >> "$dst/OpenAL-Soft.txt"
