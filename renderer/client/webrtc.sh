#!/usr/bin/env bash
# libdatachannel-java, which carries every connection of a Bedrock player (WebRTC). The mod Geyser
# brings it only for desktop computers. Its Java half must fit, so these are the sources that
# the jar inside Geyser 2.13.0 names in its manifest.
#   webrtc.sh <directory> <Android ABI, or linux to try it on a PC>
set -euo pipefail
dst="$(realpath "$1")"
abi="$2"
work="${WEBRTC_WORK:-$(mktemp -d)}"
[[ -n "${WEBRTC_WORK:-}" ]] || trap 'rm -rf "$work"' EXIT
cd "$work"
get() { # <directory> <repository> <commit>
    [[ ! -f "$1/.fetched" ]] || return 0
    mkdir -p "$1"
    git -C "$1" init -q
    git -C "$1" fetch --depth=1 -q "https://github.com/$2" "$3"
    git -C "$1" checkout -q --detach FETCH_HEAD
    [[ "$(git -C "$1" rev-parse HEAD)" == "$3" ]]
    touch "$1/.fetched"
}
jar() { # <path on Maven Central> <SHA-256>
    local file="tools/${1##*/}"
    mkdir -p tools
    [[ -f "$file" ]] || curl -fsSL --retry 6 --retry-delay 10 "https://repo1.maven.org/maven2/$1" -o "$file"
    echo "$2  $file" | sha256sum -c --quiet
}
get java pschichtel/libdatachannel-java 0167dc54ac4ae6437965cef679e1a3d5a6de76f8 # 0.24.6.0-SNAPSHOT
rtc=java/jni/libdatachannel
get $rtc opencollab-incubator/libdatachannel 2e5cd2ff4a7ebfdcc057a31b49e21892873cd86f
get $rtc/deps/libjuice opencollab-incubator/libjuice 12d9dfbc7db2ad5831f3af5f95db529a030bd45a
get $rtc/deps/usrsctp opencollab-incubator/usrsctp f59523824777adc027b602a49af66cc1e1cdff21
get $rtc/deps/libsrtp cisco/libsrtp d33b8ffb1491a0b4b58a206889f09800cf7310ab
get $rtc/deps/plog SergiusTheBest/plog 94899e0b926ac1b0f4750bfbd495167b4a6ae9ef
get openssl openssl/openssl aae016bfd52fcad2bc9657c2c782cfdf73b1ed5f # 3.6.3, as in its conanfile.py
# The C side of the native methods is generated while the Java side compiles.
jar tel/schich/jni-access-generator/1.2.3/jni-access-generator-1.2.3.jar e4c2ecb7c91eeaf11c894a11a1c2f3700d77b0a8816b87c34cccff68083a6779
jar org/eclipse/jdt/org.eclipse.jdt.annotation/2.4.100/org.eclipse.jdt.annotation-2.4.100.jar 0bebc03c509486eb15b4298a11fc3faa3c6a56758ba75d82e47eb050a1a130c0
jar org/slf4j/slf4j-api/2.0.18/slf4j-api-2.0.18.jar 44508fd1576500688c790b190acdd16fec4f8c79a3e0b900afd70503cf055f55
mkdir -p classes java/jni/generated
javac --release 11 -cp 'tools/*' -processorpath "$(printf '%s:' tools/*.jar)" -Agenerate.jni.headers=true -Agenerate.cache.mode.default=EAGER_PERSISTENT \
    -h java/jni/generated -d classes $(find java/src/main/java -name '*.java') > javac.log 2>&1 || { tail -30 javac.log; exit 1; }
target=()
case "$abi" in
    linux) ssl=linux-x86_64;;
    arm64-v8a) ssl=android-arm64;;
    x86_64) ssl=android-x86_64;;
    *) echo "Unknown ABI $abi"; exit 1;;
esac
options=(no-shared no-tests no-apps no-docs no-module no-legacy no-engine)
if [[ "$abi" != linux ]]; then
    export ANDROID_NDK_ROOT="$ANDROID_NDK_HOME" PATH="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
    options+=(-D__ANDROID_API__=29)
    target=(-DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static)
fi
mkdir -p "ssl-$abi"
(cd "ssl-$abi" && ../openssl/Configure "$ssl" "${options[@]}" --libdir=lib --prefix="$work/home-$abi" --openssldir=/system/etc/security \
    && make -j"$(nproc)" build_libs && make install_dev) > ssl.log 2>&1 || { tail -30 ssl.log; exit 1; }
home="$work/home-$abi"
# CMake also asks pkg-config, which would tell about the OpenSSL of the machine that builds.
export PKG_CONFIG_PATH= PKG_CONFIG_LIBDIR="$home/lib/pkgconfig"
cmake -S java/jni -B "out-$abi" -G Ninja "${target[@]}" -DCMAKE_BUILD_TYPE=Release -DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
    -DPROJECT_VERSION=0.24.6.0-SNAPSHOT -DSTATIC_LIBSTDCXX=ON -DOPENSSL_USE_STATIC_LIBS=TRUE \
    -DOPENSSL_INCLUDE_DIR="$home/include" -DOPENSSL_SSL_LIBRARY="$home/lib/libssl.a" -DOPENSSL_CRYPTO_LIBRARY="$home/lib/libcrypto.a" \
    -DCMAKE_SHARED_LINKER_FLAGS="-Wl,--exclude-libs,ALL,--no-undefined,-z,max-page-size=16384" > cmake.log 2>&1 || { tail -30 cmake.log; exit 1; }
cmake --build "out-$abi" --target datachannel-java > make.log 2>&1 || { grep -A5 "error" make.log | head -60; tail -10 make.log; exit 1; }
cp "out-$abi/libdatachannel-java.so" "$dst/libdatachannel-java.so"
{
    for part in "libdatachannel-java:java:pschichtel/libdatachannel-java" "libdatachannel:$rtc:opencollab-incubator/libdatachannel" \
        "libjuice:$rtc/deps/libjuice:opencollab-incubator/libjuice" "usrsctp:$rtc/deps/usrsctp:opencollab-incubator/usrsctp" \
        "libsrtp:$rtc/deps/libsrtp:cisco/libsrtp" "plog:$rtc/deps/plog:SergiusTheBest/plog" "OpenSSL 3.6.3:openssl:openssl/openssl"; do
        IFS=: read -r name folder source <<<"$part"
        echo "$name, source: https://github.com/$source/tree/$(git -C "$folder" rev-parse HEAD)"
        cat "$(find "$folder" -maxdepth 1 -iname 'LICENSE*' | sort | head -1)"
        echo
    done
} > "$dst/WebRTC.txt"
ls -l "$dst/libdatachannel-java.so"
