# NEXOR LAUNCHER

An independent Android launcher project for Minecraft Java Edition.

## Current status: Alpha 0.2 — version catalog and game-file installer

The app now reads the live Java Edition version catalog from Mojang and provides version search/selection. The installer downloads the selected version's metadata, client JAR, compatible ordinary Java library artifacts, asset index, and asset objects. Downloaded client/library/assets are checked against SHA-1 values when supplied by official metadata. Downloads are stored in the app's private files directory.

**Minecraft does not launch yet.** The current installer does not provide an Android Java VM, Android-compatible Minecraft native libraries, a graphics/window/input bridge, Microsoft/Xbox/Minecraft authentication, or the final version-specific launch command. Downloading game files is only the first part of a Java launcher.

## Next engine milestones

1. **Android runtime:** provide and validate an Android-compatible JVM for the Java major versions required by the game. Desktop Linux runtimes are not interchangeable with Android runtimes.
2. **Graphics and native APIs:** implement an Android-compatible graphics/window/input integration and native library set. Desktop LWJGL natives cannot simply be loaded into an Android process.
3. **Launch preparation:** resolve version inheritance, arguments, classpath, logging configuration, asset index, game directory, and required runtime.
4. **Authentication:** implement an approved Microsoft/Xbox/Minecraft sign-in flow without collecting or storing account passwords.
5. **Compatibility matrix:** test vanilla versions first, then add Forge/Fabric/NeoForge installers and validate each supported Minecraft/Java/loader combination.

## Design rules

- Native Android app; no PojavLauncher dependency or bundled PojavLauncher code.
- Modular launch engine, separated from the UI.
- Version profiles and per-profile game directories.
- Download proprietary game files only for players who are entitled to use them; do not redistribute Minecraft assets.
- Verify official downloads and reject unsafe filesystem paths.
- Do not claim a version is runnable until it passes launch and gameplay tests.

## Build

Open this repository in Android Studio (JDK 17, Android SDK 35) and run the app configuration. CI uses Gradle 8.9 and Android Gradle Plugin 8.7.3.

## Licensing

Minecraft is a trademark of Mojang Studios/Microsoft. This project is independent and is not affiliated with or endorsed by Mojang or Microsoft. It will not redistribute proprietary game assets.
