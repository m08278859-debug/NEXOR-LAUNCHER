# NEXOR LAUNCHER

An independent Android launcher project for Minecraft Java Edition.

## Current status: Alpha 0.1 — launcher shell

This milestone establishes the native Android application, navigation, version-selection UI, mod-library placeholder, and settings screens.

**It does not launch Minecraft yet.** The Android Java runtime, game-version metadata/download pipeline, asset and library resolver, authentication flow, and rendering/input integration are not implemented. The launch control deliberately shows that the engine is still under development.

## Project direction

- Native Android app; no PojavLauncher dependency or bundled PojavLauncher code.
- Modular launch engine, separated from the UI.
- Version profiles and per-profile game directories.
- Legal game-file acquisition for users who own Minecraft.
- Mod-loader support added incrementally (Forge, Fabric, NeoForge), subject to compatibility.
- User-supplied mods and curated mod packs, with source/licence checks and file safety controls.
- No model inference or background device compute.

## Build

Open this repository in Android Studio (JDK 17, Android SDK 35) and run the app configuration. CI uses Gradle 8.9 and Android Gradle Plugin 8.7.3.

## Important compatibility note

A real Minecraft Java launcher on Android needs an Android-compatible Java runtime, native library handling, a graphics translation layer, input/window integration, and version-specific launch arguments. A launcher UI alone is not sufficient. The engine will be implemented and tested in separate milestones; support for every historical/current version cannot be assumed until each version is validated.

## Licensing

Minecraft is a trademark of Mojang Studios/Microsoft. This project is independent and is not affiliated with or endorsed by Mojang or Microsoft. It will not redistribute proprietary game assets.
