# Third-party notices

## OpenJDK 8 Android ARM64 runtime

NEXOR Launcher can download this runtime on demand. It is not bundled into the
launcher APK.

- Project: https://github.com/Project-crafting/openjdk-android-hostcraft
- Pinned release: https://github.com/Project-crafting/openjdk-android-hostcraft/releases/tag/openjdk-2026.11.01-0456
- Runtime asset: jre-8-aarch64.tar.xz
- SHA-256: 2e426aa2e4e6cf245903e8c70719c9f74152affa994ff6c0eac8cbf1136750e7
- Upstream source: openjdk/jdk8u.
- License: OpenJDK is distributed under GNU GPL version 2 with the Classpath
  Exception; bundled third-party notices remain part of the archive.

## OpenJDK 25 Android ARM64 runtime

NEXOR Launcher can download this runtime on demand. It is not bundled into the
launcher APK.

- Project: https://github.com/Project-crafting/openjdk-android-hostcraft
- Pinned release: https://github.com/Project-crafting/openjdk-android-hostcraft/releases/tag/openjdk-2026.11.01-0456
- Runtime asset: jre-25-aarch64.tar.xz
- SHA-256: 4e423dc5054e4afc7ef3fe4c64dedad78935361fecdebeef647b4ef8bbd88593
- Upstream source: openjdk/jdk25u.
- License: OpenJDK is distributed under GNU GPL version 2 with the Classpath
  Exception; bundled third-party notices remain part of the archive.

## OpenJDK 21 Android ARM64 runtime

NEXOR Launcher can download this runtime on demand. It is not bundled into the
launcher APK.

- Project: https://github.com/Unxkki/nlauncher-jre-android
- Pinned release: https://github.com/Unxkki/nlauncher-jre-android/releases/tag/jre21-21.0.12.8-nl1
- Runtime asset: jre21-android-arm64.tar.xz
- SHA-256: 60f96068aa26f8d36241de8ff82b13484ee3a4c2033bda6aa1a0008fef7ff869
- Source bundle: jre21-android-sources.tar (attached to the same release)
- License: GNU GPL version 2; OpenJDK class libraries and the Java launcher
  carry the Classpath Exception. HotSpot's libjvm is GPLv2 without that
  exception. Third-party notices are contained in the runtime's legal/ folder.

The runtime is built from upstream OpenJDK 21u and Android-specific patches
from the NLauncher and Termux projects. The published build is experimental.
No PojavLauncher app, launcher library, or launcher source code is included
or required by NEXOR Launcher.

## OpenJDK 17 Android ARM64 runtime

NEXOR Launcher can download this runtime on demand. It is not bundled into the
launcher APK.

- Project / release channel: https://github.com/GRU953/pocketforge-toolchain/releases/tag/toolchain-2026.11.01.2
- Runtime asset: runtime-jdk17-arm64-17.0.21-1-r3.tar.gz
- SHA-256: 6cf7746b95acc8ed486d258edb054d525b6a9926ca55f2be24a2e7f8f544e90f
- Origin: unmodified Termux openjdk-17 package, repackaged together with the
  shared libraries required by that build, as documented by the publisher.
- License: GNU GPL version 2 with the Classpath Exception; the publisher says
  license files are included in the archive under jdk17/legal/.

The launcher uses only the separately distributed OpenJDK runtime archive.
It does not include Pocketforge application code or PojavLauncher code.

The HostCraft JRE archives are standalone OpenJDK distributions, not
Minecraft launcher packages. Their published Android-port patch provenance is:

- Java 8 Android patch set: the publisher documents a PojavLauncherTeam
  Android OpenJDK build lineage.
- Java 25 Android patch: the publisher documents its origin in the
  FCL-Team/Android-OpenJDK-Build project.

NEXOR downloads only the standalone OpenJDK runtime image. It does not include,
link, invoke, or depend on the PojavLauncher application, launcher libraries,
or launcher source code. The upstream patch history is disclosed here rather
than presented as NEXOR-authored Android porting work.

## Apache Commons Compress and XZ for Java

- Apache Commons Compress 1.27.1: Apache License 2.0.
- XZ for Java 1.10: public domain / 0BSD (see the upstream project notices).

These libraries are used to unpack verified runtime and game-data archives.


## OpenAL Soft 1.25.2

- Project: https://github.com/kcat/openal-soft
- Source tag: 1.25.2
- License: GNU Library General Public License, version 2 (LGPLv2).
- License text: [licenses/openal-soft-COPYING.txt](licenses/openal-soft-COPYING.txt)

The Android build compiles OpenAL Soft as a shared library and requires the
Android OpenSL ES backend. The LWJGL OpenAL JNI binding and Minecraft audio
device lifecycle are not yet integrated, so this is a packaged audio engine,
not a claim that in-game sound works.


## Android GLFW EGL shim (Mobilix-derived)

- Original project: https://github.com/Kumolix/Mobilix-Launcher-for-Minecraft
- Source file adapted: `native/glfw.c` at commit `781fe4cbedb2ee565c21e2c6c320b1ff3b05b960`.
- Changes: the OSMesa conditional implementation was removed in full, including
  the OSMesa/Zink path and all PojavLauncher-derived references. The remaining
  EGL window/input compatibility code was renamed and adapted for NEXOR's
  ANativeWindow/JNI bridge.
- License: Mobilix Attribution License 1.0.
- License text: [licenses/Mobilix-Attribution-License.txt](licenses/Mobilix-Attribution-License.txt).
- Visible attribution is provided in this README and in the launcher Settings.

## MobileGlues 2.0.1.1

- Project/source: https://github.com/MobileGL-Dev/MobileGlues
- Official release APK: https://github.com/MobileGL-Dev/MobileGlues-release/releases/tag/V2.0.1.1
- Bundled library: `lib/arm64-v8a/libmobileglues.so`, extracted from the official APK.
- Release APK SHA-256: `63dce6e928b4089f3efcac972bd930efe508fa7ea9ca8ead5d6900bcbd6f76a0`.
- License: GNU LGPL 2.1.
- License text: [licenses/MobileGlues-LGPL-2.1.txt](licenses/MobileGlues-LGPL-2.1.txt).

The build verifies the release APK checksum before extracting the shared
library. MobileGlues is loaded separately as the OpenGL/EGL provider; it is
not linked statically into NEXOR. Upstream source and replacement rights are
retained under LGPL 2.1.


## LWJGL 3.3.1 Android ARM64 natives

- Project: https://github.com/LWJGL/lwjgl3
- Source tag: 3.3.1, commit `ad602750ad87939276d1889b28a757061e90715b`.
- License: LWJGL BSD 3-Clause.
- License text: [licenses/LWJGL-3.3.1-BSD.txt](licenses/LWJGL-3.3.1-BSD.txt).
- Android build helper: https://github.com/IzumiTonata/lwjgl3-android at commit
  `5a157e0d2a33b215aa84458afe879177bc3ba322`. It compiles upstream LWJGL
  3.3.1 for Android ARM64 and applies its documented libffi compatibility patch.
- The helper's GLFW link stub is replaced by the NEXOR Android EGL GLFW shim.

The Android build packages the LWJGL core JNI, OpenGL, STB and FreeType shared
libraries. The GLFW API library and OpenAL provider are built separately as
described below.

## libffi 3.4.6

- Project: https://github.com/libffi/libffi
- Version: 3.4.6.
- License: MIT.
- License text: [licenses/libffi-MIT.txt](licenses/libffi-MIT.txt).

## FreeType 2.13.3

- Project: https://github.com/freetype/freetype
- Version: 2.13.3.
- License: FreeType License 2.0 (FTL).
- License text: [licenses/FreeType-2.13.3-FTL.txt](licenses/FreeType-2.13.3-FTL.txt).
- Acknowledgement: Portions of this software are copyright © 2023 The FreeType
  Project (www.freetype.org). All rights reserved.
