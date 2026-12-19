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

for name in liblwjgl.so liblwjgl_opengl.so liblwjgl_stb.so liblwjgl_freetype.so libglfw.so libopenal.so libmobileglues.so libnexor_gamehost.so; do
  output="$TMP/$name"
  unzip -p "$APK" "lib/arm64-v8a/$name" > "$output"
  test -s "$output" || { echo "APK is missing ARM64 $name" >&2; exit 10; }
  "$READELF" -h "$output" | grep -q AArch64 || {
    echo "$name is not an AArch64 ELF shared library" >&2
    exit 11
  }
done

# GameSurfacePage passes MobileGlues to dlopen via nativeLibraryDir. Legacy
# packaging must therefore make PackageManager extract the .so on install.
python3 - "$APK" <<'PY'
import sys
import zipfile
apk = sys.argv[1]
entry = "lib/arm64-v8a/libmobileglues.so"
with zipfile.ZipFile(apk) as archive:
    info = archive.getinfo(entry)
    if info.compress_type != zipfile.ZIP_DEFLATED:
        raise SystemExit(
            "MobileGlues is not packaged with legacy extraction; "
            "ApplicationInfo.nativeLibraryDir may not contain a file for dlopen."
        )
print("Verified MobileGlues uses legacy packaging and will be extracted on install.")
PY

# The JVM process host is a PIE executable embedded in the APK, not a downloaded
# executable from filesDir. A non-zero ELF entry point is required for execve.
HOST_ENTRY="$("$READELF" -h "$TMP/libnexor_gamehost.so" | awk -F': *' '/Entry point address/ { print $2 }')"
if [[ -z "$HOST_ENTRY" || "$HOST_ENTRY" =~ ^0x0+$ ]]; then
  echo "APK-bundled JVM host has no executable ELF entry point." >&2
  exit 15
fi
echo "Verified APK-bundled JVM host entry point: $HOST_ENTRY"

for symbol in glfwInit glfwCreateWindow glfwMakeContextCurrent glfwSwapBuffers glfwPollEvents glfwGetProcAddress; do
  "$NM" -D --defined-only "$TMP/libglfw.so" | grep -Eq "[[:space:]]${symbol}$" || {
    echo "libglfw.so is missing GLFW API symbol: ${symbol}" >&2
    exit 12
  }
done

for symbol in alcOpenDevice alcCreateContext alcMakeContextCurrent alGetProcAddress alcGetProcAddress; do
  "$NM" -D --defined-only "$TMP/libopenal.so" | grep -Eq "[[:space:]]${symbol}$" || {
    echo "libopenal.so is missing OpenAL API symbol: ${symbol}" >&2
    exit 13
  }
done

JNI_EXPORT_COUNT="$("$READELF" --dyn-syms --wide "$TMP/liblwjgl.so" | awk '$8 ~ /^Java_org_lwjgl_system_JNI_/ { count++ } END { print count+0 }')"
if [[ "$JNI_EXPORT_COUNT" -lt 1 ]]; then
  echo "liblwjgl.so is missing LWJGL core JNI dispatcher exports in .dynsym" >&2
  "$READELF" --dyn-syms --wide "$TMP/liblwjgl.so" | head -n 40 >&2
  exit 14
fi
echo "Verified LWJGL core JNI exports: $JNI_EXPORT_COUNT"

echo "Verified: ARM64 LWJGL core/OpenGL/STB/FreeType, GLFW C API, OpenAL C API and MobileGlues are present in APK."
