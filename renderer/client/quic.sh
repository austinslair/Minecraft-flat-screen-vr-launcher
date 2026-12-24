#!/usr/bin/env bash
# The QUIC library of Netty. The mod Essential sends a friend's world through it, but brings it
# only for desktop computers. Same versions as in Essential, whose Java half must fit.
#   quic.sh <directory> <Android ABI, or linux to try it on a PC>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
dst="$(realpath "$1")"
abi="$2"
work="${QUIC_WORK:-$(mktemp -d)}"
[[ -n "${QUIC_WORK:-}" ]] || trap 'rm -rf "$work"' EXIT
cd "$work"
get() { # <directory> <repository> <commit>
    [[ ! -f "$1/.fetched" ]] || return 0
    mkdir -p "$1"
    git -C "$1" init -q
    git -C "$1" fetch --depth=1 -q "$2" "$3"
    git -C "$1" checkout -q --detach FETCH_HEAD
    [[ "$(git -C "$1" rev-parse HEAD)" == "$3" ]]
    touch "$1/.fetched"
}
get netty https://github.com/netty/netty-incubator-codec-quic 7ceb9ba89072acd3746105cc0088af82bfb4e43a # 0.0.50
get quiche https://github.com/cloudflare/quiche 28ef289f027713cb024e3171ccfa2972fc12a9e2
get boringssl https://github.com/google/boringssl ca1690e221677cea3fb946f324eb89d846ec53f2
get util https://github.com/netty/netty-jni-util 8d0f157f1ecf0759eb4df742efa19ee3031c21f1 # 0.0.7
cmake_args=()
cargo_args=()
case "$abi" in
    linux) name=netty_quiche_linux_x86_64;out=release;cc=clang
        jni=(-I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux");;
    arm64-v8a) triple=aarch64-linux-android;name=netty_quiche_linux_aarch_64;;
    x86_64) triple=x86_64-linux-android;name=netty_quiche_linux_x86_64;;
    *) echo "Unknown ABI $abi"; exit 1;;
esac
if [[ "$abi" != linux ]]; then
    tools="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
    cc="$tools/${triple}29-clang";out="$triple/release";jni=()
    upper="$(tr 'a-z-' 'A-Z_' <<<"$triple")"
    export "CARGO_TARGET_${upper}_LINKER=$cc" "CC_${triple//-/_}=$cc" "CXX_${triple//-/_}=$cc++" "AR_${triple//-/_}=$tools/llvm-ar"
    cargo_args=(--target "$triple")
    cmake_args=(-DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-29)
    rustup target add "$triple" 2>&1 | tail -1
fi
cmake -S boringssl -B "ssl-$abi" -G Ninja "${cmake_args[@]}" -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
    -DCMAKE_POLICY_VERSION_MINIMUM=3.5 -DCMAKE_C_FLAGS="-DOPENSSL_C11_ATOMIC -Wno-error" -DCMAKE_CXX_FLAGS="-DOPENSSL_C11_ATOMIC -Wno-error" > cmake.log 2>&1 || { tail -30 cmake.log; exit 1; }
cmake --build "ssl-$abi" --target crypto ssl > ssl.log 2>&1 || { tail -30 ssl.log; exit 1; }
mkdir -p "home-$abi/build"
cp "ssl-$abi"/{ssl/libssl.a,crypto/libcrypto.a} "home-$abi/build/"
# The newest releases of what quiche needs could change at any time.
if [[ -f "$here/quic/Cargo.lock" ]]; then cp "$here/quic/Cargo.lock" quiche/Cargo.lock;locked=(--locked);else locked=();fi
(cd quiche && QUICHE_BSSL_PATH="$work/home-$abi/" cargo build "${locked[@]}" --package quiche --features "ffi qlog" --release "${cargo_args[@]}") > quiche.log 2>&1 || { tail -40 quiche.log; exit 1; }
"$cc" -std=gnu99 -O3 -fPIC -shared -fvisibility=hidden -Wno-unused-value "${jni[@]}" -Iutil/src/main/c -Iboringssl/include -Iquiche/quiche/include \
    netty/codec-native-quic/src/main/c/*.c util/src/main/c/netty_jni_util.c "quiche/target/$out/libquiche.a" "home-$abi/build/libssl.a" "home-$abi/build/libcrypto.a" \
    -Wl,--exclude-libs,ALL,--no-undefined,-z,max-page-size=16384,-s,-soname,"lib$name.so" -ldl -lm -o "$dst/lib$name.so"
{
    echo "Netty QUIC codec 0.0.50, https://github.com/netty/netty-incubator-codec-quic";cat netty/NOTICE.txt netty/LICENSE.txt
    echo;echo "quiche, https://github.com/cloudflare/quiche";cat quiche/COPYING
    echo;echo "BoringSSL, https://github.com/google/boringssl";cat boringssl/LICENSE
} > "$dst/NettyQuic.txt"
ls -l "$dst/lib$name.so"
