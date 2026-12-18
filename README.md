# NEXOR LAUNCHER

An independent Android launcher project for Minecraft Java Edition.

## Current status: Alpha 0.9.1 — Microsoft account sign-in and backend preparation

The app loads the official Mojang Java Edition version manifest without
hard-coding a fixed version range. The Versions screen can search and filter
the manifest by modern releases and snapshots, Beta, Alpha, Infdev, Indev,
Classic and Pre-Classic, and sort the available entries from oldest to newest
or newest to oldest. Mojang labels several historical eras with the shared
`old_alpha` manifest type, so NEXOR also identifies those eras by their version
ID prefixes for clearer browsing. Selecting an entry downloads its metadata,
client JAR, compatible ordinary libraries, asset index, indexed asset objects,
and the client logging configuration.
Inherited version metadata is resolved recursively (with cycle/depth checks):
libraries are merged by Maven coordinate, game/JVM argument arrays are
combined, and child metadata overrides inherited fields. The original Mojang
JSON is kept intact; a separate effective JSON is written for diagnostics.
Library OS/architecture/feature rules are evaluated for Linux ARM64. A diagnostic launch-plan builder now prepares the classpath, resolves modern and legacy JVM/game arguments, fills logging-path and version-type placeholders, and reports unresolved placeholders. It distinguishes missing libraries from libraries correctly excluded by platform rules. Preflight also checks the logging configuration, asset index and indexed object files before considering metadata complete. The app exposes this check on the home page; it does not execute the plan.

Legacy virtual-asset and `map_to_resources` aliases are prepared from the
asset index. Pre-1.6 Alpha/Beta-era metadata often names the shared index
`pre-1.6`, while the 1.6.4-era shared index can be named `legacy`; both
need virtual aliases at `assets/virtual/legacy`. NEXOR writes them to that
canonical directory and resolves the old `${game_assets}` argument to the
same location. The compatibility tests also include the original Classic
`rd-132211` metadata and its non-standard RubyDung main class. The
installer indexes object hashes first to avoid repeatedly scanning the full
index. Asset aliases use hard links when supported and fall back to file
copies. Downloads remain in app-private storage and are checked against
official SHA-1 metadata where provided.

Four Android ARM64 OpenJDK runtimes can now be installed on demand:

- **Java 8** — standalone ARM64 OpenJDK runtime built from upstream jdk8u.
  It is pinned by SHA-256 and checked before extraction. Its legacy HotSpot
  layout (`lib/aarch64/server`) is supported by the runtime and JNI path resolver.
- **Java 17** — repackaged from the unmodified Termux OpenJDK 17 package,
  together with its required Android shared libraries. The archive is checked
  against a pinned SHA-256 before extraction.
- **Java 21** — a headless Android ARM64 runtime built from upstream OpenJDK
  21u with Android-specific patches. Its archive is also SHA-256 checked.
- **Java 25** — standalone ARM64 OpenJDK runtime built from upstream jdk25u.
  It is pinned by SHA-256 and checked before extraction.

The JNI diagnostics validate the Android-native HotSpot library with `dlopen`
and check that `JNI_CreateJavaVM` is exported. The new embedded-JVM invocation
layer converts the resolved classpath into the `java.class.path` VM property,
passes the selected runtime options to `JNI_CreateJavaVM`, and invokes the
selected game main class. This is an execution entry point, not yet a working
Minecraft launch: it is not exposed in the UI and has not been validated on a
physical Android device. The home-screen action remains a non-executing
preflight check.

The app also has an Android EGL / OpenGL ES 3 diagnostics page. It creates an
Android graphics context and renders a test triangle, reporting the GPU,
GL/GLSL version and maximum texture size. The native JNI bridge captures the
active EGL context, tracks surface dimensions, and accepts touch/key events in
a bounded queue. The diagnostics page drains that queue and displays the most
recent event so the Android input path can be checked independently.

## Microsoft account sign-in (Alpha 0.9.1)

The Settings page now supports Microsoft's consumer-account Device Code Flow.
The user enters the one-time code only on Microsoft's HTTPS sign-in page;
NEXOR never asks for or stores a Microsoft password. The exchange follows
Microsoft OAuth -> Xbox Live -> XSTS -> Minecraft Services, verifies the
Minecraft entitlement and profile, and expands game account placeholders only
from the returned session. Access and refresh tokens are encrypted at rest
using an AES/GCM key held by Android Keystore. Refresh failures caused by
temporary network/service errors do not erase the saved encrypted session.

The launcher requires a Microsoft Application (client) ID configured for
public-client Device Code Flow. Minecraft Services can separately reject an
application registration with HTTP 403 until that registration has been
approved for Minecraft API access. An OAuth sign-in alone is not proof of
Minecraft Java entitlement; NEXOR checks the entitlement and profile APIs
before marking the account connected. Family or Xbox account restrictions
must be resolved through the account's official settings; NEXOR does not
bypass them.

## Android backend pipeline (Alpha 0.9.1)

MinecraftLaunchBackend centralizes launch-plan inspection, Android native
backend readiness checks, runtime validation and embedded-JVM preparation.
AndroidMinecraftBackendRegistry identifies the selected LWJGL 2, GLFW or
SDL3 generation, checks required ARM64 native libraries and explicitly blocks
preparation until a matching Android window/input/audio adapter is shipped.
This is an honest readiness gate, not a claim that the graphics adapters are
already implemented. The existing EGL triangle page is still a graphics
diagnostic and is not the Minecraft renderer.

**Minecraft and mods are not yet playable.** The embedded JVM entry point is
implemented in JNI, but it has not been validated on a real Android device and
is not exposed as a Play action. The EGL diagnostics page still renders only a
test triangle. The Android surface and input queue are not connected to the
Minecraft LWJGL/GLFW interfaces, and the required Android GLFW, OpenAL and
desktop-OpenGL compatibility backend is not installed. NEXOR does not collect
Microsoft/Xbox credentials and does not fabricate access tokens: the locally
saved nickname is not an authenticated Minecraft session, and the official
client still requires a valid authorized session. Only one HotSpot VM can be
active in the app process; switching Java runtimes after VM creation requires
restarting the app. These missing pieces prevent an honest claim of Minecraft
launch.

Runtime selection follows each version's `javaVersion.majorVersion` metadata.
Old releases without that field default to Java 8; Java 16/17 requirements use
Java 17; Java 18–21 requirements use Java 21; Java 22–25 requirements use
Java 25. This covers the historical Java requirement boundaries
through current Java 25 releases, but does not make every version playable:
each exact version still needs a compatible Android graphics/audio backend,
and its metadata and game launch must be validated.



The launch-configuration builder pins the selected profile working directory,
normalizes the classpath, supplies Java temporary/native-library paths, detects
the LWJGL 2 / GLFW / SDL3 generation from official metadata, and validates the
matching Android native-library set. The
`EmbeddedJvmInvocationBuilder` converts command-line classpath options to the
JNI-compatible `-Djava.class.path` option, and the JNI bridge now has a guarded
`JNI_CreateJavaVM` + `main(String[])` invocation path. Unit tests cover
classpath conversion, argument order, local nickname/UUID expansion, Java
8/17/21/25 mapping, LWJGL 2/GLFW/SDL3 detection, per-generation native checks,
legacy Maven coordinates, inherited profiles, Mojang manifest SHA-1 and
explicit account-token requirement. The invocation path is not yet device-tested
and cannot launch the game until the Android graphics/audio backend is complete.

## Mod manager (Alpha 0.9.0)

The Mods screen can search the public Modrinth API for projects filtered by
the selected Minecraft version and loader (Fabric, Forge, NeoForge or Quilt).
It downloads a compatible JAR, checks the advertised file size and SHA-512,
validates that the result is a readable ZIP/JAR archive, and stores it in an
isolated profile folder:

`profiles/<minecraft-version>/<loader>/mods/`

Users can also import a local `.jar` using Android's system document picker.
Imported archives are size-limited and checked as JAR/ZIP files before being
copied. The installer follows Modrinth's version dependency records and downloads
required dependencies recursively after checking each dependency against the
same Minecraft version and loader. Optional dependencies are not installed
silently. The list supports enabling/disabling (renaming to `.jar.disabled`)
and removing installed files. No broad storage permission is requested;
imported files are copied into the app's private storage.

**Fabric profile installation (Alpha 0.9.0):** the Mods screen can now query
Fabric Meta for a compatible stable loader, download the official client
profile, merge it with the installed Mojang metadata, download the profile's
Maven libraries, and create an isolated version entry under
`versions/fabric-loader-<loader>-<minecraft>`. The corresponding game instance
is isolated at `profiles/<minecraft>/fabric`, including its own `mods` folder.
A preflight action builds the Fabric launch plan against this instance.

This still does **not** execute Minecraft. Android-compatible LWJGL/GLFW,
OpenGL compatibility, native library loading/extraction, and JVM creation with the
final classpath/options are not connected. Forge, NeoForge and Quilt profile installers are also not connected.
The new Fabric action installs and checks a profile; it does not start the game.
The selected nickname is stored locally and mapped to a deterministic profile UUID for launcher-side metadata. This does not create an authenticated Minecraft session or replace game entitlement. NEXOR does not collect Microsoft/Xbox credentials and never fabricates access tokens. A valid official Minecraft session is still required to start the official client.
Mod JARs are executable code; only import mods from sources you trust. Archive
validation and hash verification do not constitute a malware scan.

## Next engine milestones

1. Implement independent Android native adapters for legacy LWJGL 2, LWJGL 3
   + GLFW, and LWJGL 3 + SDL3/Vulkan, including surface, rendering, input,
   audio and native library lifecycle. Do not copy PojavLauncher app or
   launcher code.
2. Connect the complete launch plan to HotSpot at VM creation with the exact
   classpath, JVM/game arguments, working directory and native paths.
3. Validate vanilla and Fabric launch using a valid official Minecraft session
   and the Android backend on physical ARM64 devices.
4. Add Forge, NeoForge and Quilt installers after Fabric and vanilla launch
   work end-to-end.

## Design rules

- Native Android UI; modular launch engine, separate from the UI.
- No PojavLauncher app, launcher libraries, or launcher source code.
- Download proprietary game files only for players who are entitled to use
  them; do not redistribute Minecraft assets.
- Verify official downloads and reject unsafe filesystem paths.
- Do not claim a version is runnable until it passes launch and gameplay tests.

## Build

Open this repository in Android Studio (JDK 17, Android SDK 35, NDK
28.2.13676358, CMake 3.22.1). CI runs local JVM tests for launch-plan parsing, Mojang rules, missing libraries,
logging configuration and asset completeness, then builds and uploads the
arm64-v8a debug APK.

## Licensing

Minecraft is a trademark of Mojang Studios/Microsoft. This project is
independent and is not affiliated with or endorsed by Mojang or Microsoft.
The optional OpenJDK runtimes are separately licensed; see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
