#!/usr/bin/env bash
# FreeType, which Minecraft needs for the TrueType fonts of mods and resource packs.
#   fonts.sh <directory> <Android ABI, or linux to try it on a PC>
set -euo pipefail
dst="$(realpath "$1")"
abi="$2"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
git init -q
git remote add origin https://github.com/freetype/freetype.git
# 2.13.2, as the LWJGL that Minecraft uses.
git fetch --depth=1 -q origin 920c5502cc3ddda88f6c7d85ee834ac611bb11cc
git checkout -q --detach FETCH_HEAD
target=()
if [[ "$abi" != linux ]]; then
    target=(-DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-29)
fi
# It has its own zlib. The other libraries only serve rare formats.
cmake -S . -B build -G Ninja "${target[@]}" -DBUILD_SHARED_LIBS=ON -DCMAKE_BUILD_TYPE=Release -DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
    -DCMAKE_SHARED_LINKER_FLAGS="-Wl,--no-undefined,-z,max-page-size=16384,-s" \
    -DFT_DISABLE_ZLIB=ON -DFT_DISABLE_BZIP2=ON -DFT_DISABLE_PNG=ON -DFT_DISABLE_HARFBUZZ=ON -DFT_DISABLE_BROTLI=ON > cmake.log
cmake --build build --target freetype --parallel 3 > make.log || { tail -30 make.log; exit 1; }
cp -L build/libfreetype.so "$dst/libfreetype.so"
cp docs/FTL.TXT "$dst/FreeType.txt"
echo "FreeType source: https://github.com/freetype/freetype/tree/$(git rev-parse HEAD)" >> "$dst/FreeType.txt"
