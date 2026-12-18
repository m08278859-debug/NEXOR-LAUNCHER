# NEXOR LAUNCHER

Independent Android launcher for Minecraft Java Edition.

## Current status: Alpha 0.9.5 — input bridge improvements and Android OpenAL output probe

NEXOR does not use Microsoft sign-in, Microsoft Client IDs, Xbox authentication,
or saved account tokens. The player chooses a local nickname. NEXOR derives the
Minecraft offline UUID from `OfflinePlayer:<nickname>` and fills launcher
account placeholders with explicit offline sentinel values. These values are
not credentials and do not authenticate the player to online-mode servers.

The Versions screen loads the official Mojang version manifest. It can filter
modern releases and snapshots, Beta, Alpha, Infdev, Indev, Classic and
Pre-Classic, and sort entries oldest-first or newest-first. Installing a
version downloads its metadata, client JAR, compatible libraries, asset index,
asset objects and client logging configuration. Files are stored in the
application's private directory and verified against official SHA-1 metadata
where available.

Inherited version metadata is resolved recursively with cycle/depth checks.
Libraries are merged by Maven coordinate; game and JVM argument arrays are
combined; child metadata overrides inherited fields. Library rules are
evaluated for Linux ARM64. The launch-plan preflight checks the classpath,
required files, logging configuration and indexed asset objects, and reports
unknown placeholders instead of silently removing them.

## Android Java runtimes

The app can install ARM64 Android OpenJDK runtimes for Java 8, 17, 21 and 25.
Archives are hash-checked before extraction. Runtime selection follows each
Minecraft version's declared Java requirement where metadata provides it.

The JNI bridge validates the Android-native HotSpot library and exposes an
embedded-JVM invocation entry point. That entry point has not yet been
validated on a physical Android device and is not exposed as a playable
Minecraft launch action.

## Graphics and input diagnostics

The graphics test page uses the reusable Android EGL / OpenGL ES surface host
and draws a test triangle. It reports the GPU, GL/GLSL version and maximum
texture size. The host exposes the current EGL handles to the native layer.
Touch controls and physical keyboard input are recorded in a bounded JNI queue;
Android keyboard codes are translated to GLFW key values. Short touch taps are
translated into a left-click press/release pair, while longer drags produce
relative mouse motion plus absolute cursor coordinates for menu/captured-cursor
handling. Scroll-wheel data is also queued.

**This diagnostics path is not a Minecraft renderer.** The Android EGL host
and GLFW key translation, tap/swipe distinction, pointer coordinates and
printable Unicode keyboard events are recorded in the JNI queue. A physical
keyboard and scroll wheel are forwarded through the touch overlay.
OpenAL Soft 1.25.2 is built for arm64 with the Android OpenSL ES backend; the
graphics diagnostics page opens an output device, creates an ALC context,
reports its information, then closes it. This tests the Android audio output
stack but does not play Minecraft audio.

The build still does not include a compatible LWJGL 3 + Android GLFW native
ABI, desktop-OpenGL feature compatibility, a GLFW event pump, or the LWJGL
OpenAL JNI binding. The JNI input queue is not yet consumed by Minecraft.
The backend readiness gate therefore remains closed. Minecraft has not yet
been demonstrated running in this app.

A desktop OpenGL compatibility wrapper by itself is not enough for modern
Minecraft: the selected game version's required GL feature level, window
lifecycle, input and audio APIs must all be supported. The Android EGL triangle
is only a device graphics check.

## Mod manager

The separate "Моды" navigation page has three sub-tabs: Modrinth catalog,
installed mods, and loader/profile setup. The catalog filters projects by the
selected Minecraft version and loader (Fabric, Forge, NeoForge or Quilt),
supports pagination, and shows download progress. Compatible JAR files are
downloaded over HTTPS with declared-size and SHA-512 verification; required
Modrinth dependencies are resolved before the root mod is installed. Newly
downloaded dependency files are rolled back if the root install fails.
Imported files are size-limited and checked as ZIP/JAR archives.

Installed mods are listed per game version and loader. Each file can be enabled,
disabled or removed, and the library can be refreshed. Fabric profile
installation downloads the official client profile and its Maven libraries,
merges version metadata, and keeps each profile's mods in an isolated folder.

Quilt profile installation uses the official Quilt Meta v3 profile and its
Maven libraries. Forge and NeoForge use their official Maven metadata and
installer JARs, verify the installer SHA-1 sidecar, then run the official
headless `--installClient` command as a child Android-Java process so an
installer's `System.exit` cannot terminate NEXOR. The created profile JSON is
merged with the vanilla version metadata and checked before it is shown as
installed. Forge/NeoForge installation requires an Android Java runtime that
can execute its `bin/java` binary; if the device blocks child-process
execution, the launcher reports the failure and keeps the game launch gate
closed.

These installer integrations have not yet been validated on a physical phone.
Staging a mod JAR does not mean its loader is installed or that the game is
launchable:

`profiles/<minecraft-version>/<loader>/mods/`

Mods are executable code; only use files from sources you trust. Archive and
hash checks are not a malware scan.

## Honest readiness rules

- Local offline nicknames are supported; NEXOR does not request or store
  Microsoft/Xbox credentials.
- No fake access tokens or account sessions are generated.
- The app does not claim that a Minecraft version is playable just because its
  files and launch arguments can be prepared.
- The Android EGL/input host and OpenAL Soft output probe are diagnostics
  foundations only; Minecraft remains unavailable until compatible GLFW,
  desktop-OpenGL support, LWJGL event delivery and LWJGL audio bindings are
  integrated and tested.
- Do not redistribute proprietary Minecraft assets. Downloaded game files stay
  in the user's private app storage.

## Build

Open the repository in Android Studio with JDK 17, Android SDK 35,
NDK 28.2.13676358 and CMake 3.22.1. CI runs JVM unit tests and builds an
arm64-v8a debug APK.

## Licensing

Minecraft is a trademark of Mojang Studios/Microsoft. NEXOR is an independent
project and is not affiliated with or endorsed by Mojang or Microsoft.
Third-party runtime notices are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
