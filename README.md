# NEXOR LAUNCHER

An independent Android launcher project for Minecraft Java Edition.

## Current status: Alpha 0.3 — Android Java 21 runtime integration

The app loads the official Mojang Java Edition version manifest and downloads
the selected version metadata, client JAR, compatible ordinary libraries,
asset index, and indexed asset objects. Downloads are stored in app-private
storage and checked against official SHA-1 metadata where provided.

The app can now install a pinned OpenJDK 21 Android ARM64 runtime on demand.
The runtime archive is downloaded over HTTPS, checked against a pinned SHA-256,
safely extracted into app-private storage, and its embedded HotSpot VM is
probed through a small JNI bridge using JNI_CreateJavaVM.

**Minecraft still does not launch yet.** The current runtime milestone is only
a Java VM startup test. The JRE is headless; an Android-compatible LWJGL /
graphics / window / input / audio bridge is still required, along with the
version-specific launch argument resolver and Microsoft/Xbox/Minecraft
authentication. The Java 21 runtime is intended for Minecraft versions that
require Java 21 (for example 1.20.5+); Minecraft 1.20.1 needs Java 17 and is
not marked runnable by this milestone.

## Next engine milestones

1. Add and validate Java 17 and legacy Java 8 runtimes for older versions.
2. Implement the Android graphics/window/input/audio integration without
   adding a PojavLauncher app or launcher-code dependency.
3. Resolve inherited version metadata, arguments, classpath, logging config,
   assets, runtime selection, and per-profile game directories.
4. Add Microsoft/Xbox/Minecraft sign-in without collecting or storing account
   passwords.
5. Verify an unmodified vanilla release on a real ARM64 Android device before
   enabling its Play button; add Fabric/Forge/NeoForge only afterwards.

## Design rules

- Native Android UI; no PojavLauncher app, launcher libraries, or launcher source.
- Modular launch engine, separate from the UI.
- Download proprietary game files only for players who are entitled to use them;
  do not redistribute Minecraft assets.
- Verify official downloads and reject unsafe filesystem paths.
- Do not claim a version is runnable until it passes launch and gameplay tests.

## Build

Open this repository in Android Studio (JDK 17, Android SDK 35, NDK
28.2.13676358, CMake 3.22.1). CI builds the arm64-v8a debug APK.

## Licensing

Minecraft is a trademark of Mojang Studios/Microsoft. This project is
independent and is not affiliated with or endorsed by Mojang or Microsoft.
The optional OpenJDK runtime is separately licensed; see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
