# NEXOR Launcher — engine roadmap

NEXOR Launcher is an independent Android launcher project. It does not bundle PojavLauncher code or use PojavLauncher as a runtime dependency.

## Current implementation

- Native Android application written in Kotlin and Jetpack Compose.
- Fetches the public Minecraft Java Edition version manifest from Mojang.
- Displays release, snapshot, old beta and old alpha entries returned by the manifest.
- Lets the user search and select a version in the launcher UI.
- Does not redistribute Minecraft game files.
- Does not claim to launch the game yet.

## Work required before a playable Java Edition launch

1. **Version installer**
   - Read the selected version JSON.
   - Resolve client, libraries, assets, logging configuration and Java requirements.
   - Download only from the URLs described by official metadata.
   - Verify downloads against the hashes supplied by metadata.
   - Keep each game profile isolated and support cancellation/resume.

2. **Android Java runtime**
   - Provide a compatible Android runtime for each required Java major version.
   - Validate ABI compatibility and native library loading on real Android devices.
   - Keep runtime packages separate from Mojang game files and respect each component's licence.

3. **Graphics and input**
   - Implement a native rendering compatibility layer for the game libraries used by supported versions.
   - Map touch controls, keyboard and controller input.
   - Test on a range of Android GPUs; do not claim every device is compatible.

4. **Authentication**
   - Use the supported Microsoft account authentication flow.
   - Never ask users to paste passwords into the launcher or store account passwords.
   - Support offline play only where the game and account rules allow it.

5. **Mod loaders and profiles**
   - Add Forge, Fabric and NeoForge installation per supported Minecraft version.
   - Keep mods, configs, resource packs and saves isolated per profile.
   - Validate compatibility metadata and file hashes before installing user-provided files.

## Compatibility policy

"All versions" is a long-term goal, not a launch-day guarantee. Different Minecraft generations require different Java versions, libraries, launch arguments and graphics behavior. Support will be introduced in tested version families, with a compatibility matrix.

## Distribution and trademarks

NEXOR Launcher is an independent, unofficial third-party tool and is not approved by or affiliated with Mojang or Microsoft. Minecraft game files are not included in this repository or APK. The project must follow the Minecraft EULA, official download sources, and the licences of any runtime or native components it later adopts.
