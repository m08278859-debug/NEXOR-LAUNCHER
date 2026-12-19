#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK_ROOT="${RUNNER_TEMP:-/tmp}/nexor-lwjgl3-android"
WRAPPER_SHA="5a157e0d2a33b215aa84458afe879177bc3ba322"
LWJGL_SHA="ad602750ad87939276d1889b28a757061e90715b"
NDK="${ANDROID_NDK:-${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}/ndk/28.2.13676358}"
OUT="$ROOT/app/src/main/jniLibs/arm64-v8a"

if [[ ! -x "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" ]]; then
  echo "Android NDK not found at: $NDK" >&2
  exit 2
fi
for tool in git cmake ninja curl tar make; do
  command -v "$tool" >/dev/null || {
    echo "Missing build dependency: $tool" >&2
    exit 2
  }
done

rm -rf "$WORK_ROOT"
mkdir -p "$WORK_ROOT"
git clone --filter=blob:none https://github.com/IzumiTonata/lwjgl3-android.git "$WORK_ROOT/source"
git -C "$WORK_ROOT/source" checkout --detach "$WRAPPER_SHA"
git -C "$WORK_ROOT/source" submodule update --init --depth 1 lwjgl3

ACTUAL_LWJGL_SHA="$(git -C "$WORK_ROOT/source/lwjgl3" rev-parse HEAD)"
if [[ "$ACTUAL_LWJGL_SHA" != "$LWJGL_SHA" ]]; then
  echo "Unexpected LWJGL source revision: $ACTUAL_LWJGL_SHA" >&2
  exit 3
fi

git -C "$WORK_ROOT/source/lwjgl3" apply "$WORK_ROOT/source/lwjgl3-libffi-android.patch"

# Generate the official LWJGL 3.3.1 JNI wrappers for GLFW and OpenAL.
# The Android-specific C implementations below provide the platform APIs;
# these generated JNI entry points are what Minecraft's official LWJGL JARs call.
if ! command -v ant >/dev/null; then
  echo "Apache Ant is required to generate LWJGL JNI bindings." >&2
  exit 2
fi
export LWJGL_BUILD_ARCH=arm64
cd "$WORK_ROOT/source/lwjgl3"
ANT_FLAGS=()
for binding in assimp bgfx cuda jawt jemalloc libdivide llvm lmdb lz4 meow meshoptimizer nanovg nfd nuklear odbc opengl opengles opencl openvr openxr opus par remotery rpmalloc shaderc spvc sse stb tinyexr tinyfd tootle vma vulkan xxhash yoga zstd; do
  ANT_FLAGS+=("-Dbinding.$binding=false")
done
ANT_FLAGS+=("-Dbinding.egl=true" "-Dbinding.opengl=true" "-Dbinding.vulkan=true" "-Dbinding.glfw=true" "-Dbinding.openal=true")
ant "${ANT_FLAGS[@]}" compile-templates generate

GENERATED_ROOT="$ROOT/app/src/main/cpp/lwjgl-generated"
rm -rf "$GENERATED_ROOT"
mkdir -p "$GENERATED_ROOT/glfw" "$GENERATED_ROOT/openal" "$GENERATED_ROOT/core"
cp modules/lwjgl/glfw/src/generated/c/org_lwjgl_glfw_GLFW.c "$GENERATED_ROOT/glfw/"
cp -R modules/lwjgl/openal/src/generated/c/. "$GENERATED_ROOT/openal/"
cp -R modules/lwjgl/core/src/main/c/. "$GENERATED_ROOT/core/"
cp -R modules/lwjgl/core/src/generated/c/. "$GENERATED_ROOT/core/"
test -s "$GENERATED_ROOT/glfw/org_lwjgl_glfw_GLFW.c"
test -n "$(find "$GENERATED_ROOT/openal" -type f -name '*.c' -print -quit)"

cd "$WORK_ROOT/source"

# Keep CI output to the supported ARM64 ABI for NEXOR; the upstream helper
# defaults to 3 ABIs. The source/JNI implementation itself remains upstream.
sed -i 's/^ABIS=.*/ABIS=("arm64-v8a")/' "$WORK_ROOT/source/build.sh"

export ANDROID_NDK="$NDK"
export ANDROID_API=26
cd "$WORK_ROOT/source"
bash ./build.sh

DIST="$WORK_ROOT/source/dist/arm64-v8a"
mkdir -p "$OUT"
for name in liblwjgl.so liblwjgl_opengl.so liblwjgl_stb.so liblwjgl_tinyfd.so liblwjgl_freetype.so; do
  source="$DIST/$name"
  if [[ -s "$source" ]]; then
    install -m 0644 "$source" "$OUT/$name"
  elif [[ "$name" != "liblwjgl_tinyfd.so" ]]; then
    echo "Required LWJGL native is missing: $source" >&2
    exit 4
  fi
done

READELF="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
for name in liblwjgl.so liblwjgl_opengl.so liblwjgl_stb.so liblwjgl_freetype.so; do
  file="$OUT/$name"
  "$READELF" -h "$file" | grep -q AArch64
  echo "Verified ARM64: $name ($(stat -c %s "$file") bytes)"
  "$READELF" -d "$file" | grep NEEDED || true
done

echo "LWJGL 3.3.1 Android ARM64 native bundle is ready in $OUT"
