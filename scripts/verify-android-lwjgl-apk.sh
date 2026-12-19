#!/usr/bin/env bash
set -euo pipefail

APK="${1:-app/build/outputs/apk/debug/app-debug.apk}"
NDK="${ANDROID_NDK:-${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}/ndk/28.2.13676358}"
READELF="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
NM="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

test -s "$APK"
test -x "$READELF"
test -x "$NM"

for name in liblwjgl.so liblwjgl_opengl.so liblwjgl_stb.so liblwjgl_freetype.so libglfw.so libopenal.so libmobileglues.so; do
  output="$TMP/$name"
  unzip -p "$APK" "lib/arm64-v8a/$name" > "$output"
  test -s "$output" || { echo "APK is missing ARM64 $name" >&2; exit 10; }
  "$READELF" -h "$output" | grep -q AArch64 || {
    echo "$name is not an AArch64 ELF shared library" >&2
    exit 11
  }
done

"$NM" -D --defined-only "$TMP/libglfw.so" | grep -q 'Java_org_lwjgl_glfw_' || {
  echo "libglfw.so does not export LWJGL GLFW JNI entry points" >&2
  exit 12
}
"$NM" -D --defined-only "$TMP/libopenal.so" | grep -q 'Java_org_lwjgl_openal_' || {
  echo "libopenal.so does not export LWJGL OpenAL JNI entry points" >&2
  exit 13
}

echo "Verified: ARM64 LWJGL core/OpenGL/STB/FreeType, GLFW JNI, OpenAL JNI and MobileGlues are present in APK."
