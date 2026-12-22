#!/usr/bin/env bash
# Build the shader converter: glslang and SPIRV-Cross from Khronos, pinned.
# glsl.sh <output directory> <aarch64|x86_64|host>
set -euo pipefail
src="$(cd "$(dirname "$0")" && pwd)"
out="$(realpath "$1")"
work="${GLSL_WORK:-$(mktemp -d)}"
cd "$work"
fetch(){
    if [[ -d "$1/.git" ]]; then return; fi
    git init -q "$1"
    git -C "$1" fetch -q --depth=1 "https://github.com/KhronosGroup/$1.git" "$2"
    git -C "$1" checkout -q --detach FETCH_HEAD
    test "$(git -C "$1" rev-parse HEAD)" = "$2"
}
fetch glslang 09a3ada069909a4d14d9a52567fff79a36237400
fetch SPIRV-Cross 41c2648c7d1d45b9c97922af2f6ad75e26802c29
flags=(-DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DBUILD_SHARED_LIBS=OFF
    -DCMAKE_CXX_FLAGS="-ffunction-sections -fdata-sections -fvisibility=hidden" -DCMAKE_INSTALL_PREFIX="$work/deps")
cxx=(g++ -static-libstdc++)
if [[ "$2" != host ]]; then
    abi=arm64-v8a
    if [[ "$2" == x86_64 ]]; then abi=x86_64; fi
    flags+=(-DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$abi"
        -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static)
    cxx=("$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/$2-linux-android29-clang++" -static-libstdc++
        -Wl,-z,max-page-size=16384)
fi
build(){
    cmake -S "$1" -B "$1-build" "${flags[@]}" "${@:2}" > "$1.log"
    cmake --build "$1-build" -j"$(nproc)" >> "$1.log" || { tail -30 "$1.log"; exit 1; }
    cmake --install "$1-build" >> "$1.log"
}
build glslang -DENABLE_OPT=OFF -DENABLE_HLSL=OFF -DENABLE_GLSLANG_BINARIES=OFF -DGLSLANG_TESTS=OFF &
first=$!
build SPIRV-Cross -DSPIRV_CROSS_CLI=OFF -DSPIRV_CROSS_ENABLE_TESTS=OFF -DSPIRV_CROSS_ENABLE_HLSL=OFF -DSPIRV_CROSS_ENABLE_MSL=OFF \
    -DSPIRV_CROSS_ENABLE_CPP=OFF -DSPIRV_CROSS_ENABLE_REFLECT=OFF -DSPIRV_CROSS_ENABLE_C_API=OFF -DSPIRV_CROSS_ENABLE_UTIL=OFF
wait "$first"
java=()
if [[ "$2" == host ]]; then
    home="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
    java=(-I"$home/include" -I"$home/include/linux")
fi
"${cxx[@]}" -std=c++17 -O2 -Wall -fPIC -shared "${java[@]}" -I"$work/deps/include" -I"$work/deps/include/glslang" \
    -I"$work/deps/include/spirv_cross" "$src/glsl.cpp" -L"$work/deps/lib" -Wl,--start-group $(cd "$work/deps/lib" && ls ./*.a | sed 's#^\./lib#-l#;s#\.a$##') \
    -Wl,--end-group -Wl,--gc-sections,--exclude-libs,ALL,-s -o "$out/libvoxyglsl.so"
cp glslang/LICENSE.txt "$out/glslang.txt"
cp SPIRV-Cross/LICENSE "$out/SPIRV-Cross.txt"
