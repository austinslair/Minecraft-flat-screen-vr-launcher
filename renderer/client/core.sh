#!/usr/bin/env bash
# Build JNI dispatch, memory and callback bindings only. No GL implementation.
set -euo pipefail
src="$(cd "$(dirname "$0")" && pwd)"
out="$(realpath "$1")"
arch="$2"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
checkout(){
    git init -q "$1"
    git -C "$1" remote add origin "https://github.com/$2.git"
    if [[ -n "${4:-}" ]]; then git -C "$1" sparse-checkout set "$4"; fi
    git -C "$1" fetch -q --filter=blob:none --depth=1 origin "$3"
    git -C "$1" checkout -q --detach FETCH_HEAD
    test "$(git -C "$1" rev-parse HEAD)" = "$3"
}
checkout lwjgl LWJGL/lwjgl3 f0ec1437a6149dae00eaa27c47268e5e4efb129f modules/lwjgl/core/src
curl -fsSL --retry 3 https://github.com/libffi/libffi/releases/download/v3.4.6/libffi-3.4.6.tar.gz -o ffi.tar.gz
echo 'b0dea9df23c863a7a50e825440f3ebffabd65df1497108e5d437747843895a4e  ffi.tar.gz' | sha256sum -c -
mkdir ffi
tar -xf ffi.tar.gz -C ffi --strip-components=1
export PATH="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
export CC="$arch-linux-android29-clang" CXX="$arch-linux-android29-clang++" AR=llvm-ar RANLIB=llvm-ranlib
prefix="$work/deps"
(
  cd ffi
  ./configure --host="$arch-linux-android" --prefix="$prefix" --with-pic --disable-shared --enable-static --disable-docs > ../config.log
  make -j3 install > ../make.log
)
cp lwjgl/LICENSE.md "$out/LWJGL.txt"
cp ffi/LICENSE "$out/libffi.txt"
# LWJGL queries all ABI constants, even those absent on this CPU. Keep
# unsupported calling conventions outside libffi's valid enum range.
unsupported="STDCALL THISCALL FASTCALL MS_CDECL PASCAL REGISTER VFP"
case "$arch" in
  aarch64) unsupported+=" GNUW64 UNIX64 EFI64";;
  x86_64) unsupported+=" SYSV";;
  *) exit 2;;
esac
for abi in $unsupported; do echo "#define FFI_${abi} (-1)"; done > "$work/absent.h"
cd lwjgl/modules/lwjgl/core/src
"$CC" -O2 -fPIC -shared -include "$work/absent.h" -DLWJGL_LINUX -D_GNU_SOURCE -I"$prefix/include" -Imain/c -Imain/c/linux \
  -Wno-incompatible-pointer-types -Wno-macro-redefined main/c/*.c generated/c/*.c \
  generated/c/linux/org_lwjgl_system_linux_DynamicLinkLoader.c \
  "$prefix/lib/libffi.a" -ldl -lm -Wl,--no-undefined,-z,max-page-size=16384 -o "$out/liblwjgl.so"
llvm-nm -D --defined-only "$out/liblwjgl.so" > "$work/exports"
grep -q 'Java_org_lwjgl_system_JNI_' "$work/exports"
grep -q 'Java_org_lwjgl_system_MemoryUtil_' "$work/exports"
grep -q 'Java_org_lwjgl_system_libffi_' "$work/exports"
llvm-readelf -d "$out/liblwjgl.so" | grep NEEDED

# Only GLFW event, timer and logical window support. No window-system renderer.
cd "$work"
checkout glfw glfw/glfw 7b6aead9fb88b3623e3b3725ebb42670cbe4c579
cd glfw
cp LICENSE.md "$out/GLFW.txt"
echo 'VoxyQuest modification: event-only null platform, no graphics contexts.' >> "$out/GLFW.txt"
python3 "$src/events.py"
"$CC" -std=gnu11 -fPIC -O2 -shared -Iinclude -Isrc -D_GLFW_BUILD_DLL \
  src/{context,init,input,monitor,platform,vulkan,window}.c \
  src/null_{init,monitor,window,joystick}.c src/posix_{time,thread,module}.c \
  -lm -ldl -llog -Wl,--no-undefined,-z,max-page-size=16384 -o "$out/libglfw.so"
llvm-nm -D --defined-only "$out/libglfw.so" > "$work/events"
grep -q ' glfwCreateWindow$' "$work/events"
grep -q ' glfwPollEvents$' "$work/events"

# Minecraft loads the native image decoder after creating its first textures.
cd "$work/lwjgl"
git sparse-checkout add modules/lwjgl/stb/src modules/lwjgl/opengl/src
cd modules/lwjgl
"$CC" -O2 -fPIC -shared -DLWJGL_LINUX -Icore/src/main/c -Icore/src/main/c/linux -Istb/src/main/c \
  stb/src/generated/c/org_lwjgl_stb_{LibSTB,STBImage,STBImageWrite,STBImageResize}.c -lm \
  -Wl,--no-undefined,-z,max-page-size=16384 -o "$out/liblwjgl_stb.so"
llvm-nm -D --defined-only "$out/liblwjgl_stb.so" > "$work/stb-exports"
grep -q 'STBImageResize_nstbir_1resize_1uint8' "$work/stb-exports"

# Mods call OpenGL through this. glbridge.cpp supplies the functions.
mapfile -t gl < <(grep -LE 'WindowsLWJGL.h|X11' opengl/src/generated/c/*.c)
"$CC" -O2 -fPIC -shared -DLWJGL_LINUX -Icore/src/main/c -Icore/src/main/c/linux -Iopengl/src/main/c "${gl[@]}" \
  -Wl,--no-undefined,-z,max-page-size=16384,-s -o "$out/liblwjgl_opengl.so"
llvm-nm -D --defined-only "$out/liblwjgl_opengl.so" > "$work/gl-exports"
grep -q 'Java_org_lwjgl_opengl_GL20C_nglShaderSource' "$work/gl-exports"
