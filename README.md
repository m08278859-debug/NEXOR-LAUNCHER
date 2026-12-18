# NEXOR Launcher

An independent Android launcher project for Minecraft: Java Edition, built with Kotlin and Jetpack Compose.

> Unofficial community project. NEXOR Launcher is not affiliated with Mojang or Microsoft. Minecraft game files are not included.

## Implemented in 0.1.0 preview

- Native Android launcher shell with Home, Versions, Mods and Settings tabs.
- Fetches Mojang's official Java Edition version manifest.
- Lists the available manifest entries (releases, snapshots and legacy entries).
- Searches versions by ID or version type.
- Lets the user select a preferred version in the launcher UI.
- GitHub Actions workflow for building a debug APK.

## Not implemented yet

The preview does **not** install or launch Minecraft yet. The Java runtime, native graphics compatibility layer, Microsoft authentication, game-file installer, Forge/Fabric/NeoForge integration and mod manager are future work. The app does not contain PojavLauncher code or use it as a runtime dependency.

## Build

The Android project uses:

- Android Gradle Plugin 8.7.3
- Kotlin 2.0.21
- Jetpack Compose
- JDK 17
- Android SDK 35
- Minimum Android version: Android 8.0 (API 26)

Run:

```bash
gradle --no-daemon :app:assembleDebug
```

The CI workflow uses the current Android command-line tools and builds `app/build/outputs/apk/debug/app-debug.apk`. It uploads the file as the `nexor-launcher-debug` artifact when the workflow runs successfully.

## Project roadmap

See [docs/ENGINE_ROADMAP.md](docs/ENGINE_ROADMAP.md) for the architecture and work required to support playable Java Edition versions on Android.

## Game files and licences

The launcher reads public version metadata from Mojang and does not redistribute Minecraft client files. Future runtime and native components must keep their own licences and notices. Mods will be included only after checking their licence, provenance and compatibility.
