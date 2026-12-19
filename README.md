# NEXOR LAUNCHER

Independent Android launcher for Minecraft Java Edition.

> The Android EGL/GLFW compatibility shim is adapted from [Mobilix Launcher for Minecraft by Kumolix](https://github.com/Kumolix/Mobilix-Launcher-for-Minecraft). The optional OSMesa/Pojav code path is not included. See [the required attribution license](licenses/Mobilix-Attribution-License.txt).

## Current status: Alpha 0.9.10 — runtime detection fix and experimental EGL frame transport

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

The launcher UI remains on ART. A small ARM64 PIE executable named
`libnexor_gamehost.so` is built into the APK and extracted into
`ApplicationInfo.nativeLibraryDir`. This APK-bundled host is launched as a
separate child process; it loads the selected Android HotSpot runtime's
`libjvm.so` with `dlopen()` and creates the game VM there. The downloaded
runtime's `bin/java` is not executed from the writable app data directory.
Runtime discovery checks the Java `release` metadata and an ARM64 HotSpot
`libjvm.so`. The `bin/java` command wrapper is not required for the native
game-host path; the Forge/NeoForge headless installer separately requires an
executable `bin/java` wrapper.
The host receives the Mojang classpath and game arguments directly, without
a shell, plus the native-library search path.

A local abstract Unix-domain socket transports input and process status. A
file-backed shared-memory ring transports RGBA frames from an EGL pbuffer in
the child to the Android SurfaceView. The pbuffer uses MobileGlues and is
limited to 640×360 to reduce readback and memory-copy cost on weaker phones.
The UI copies frames to the Android window at a capped refresh rate.

This is an experimental process/frame transport implementation, not proof
that every downloaded HotSpot runtime can be loaded on every device or that
MobileGlues supports pbuffer rendering everywhere. The Android linker may
reject a runtime library or one of its dependencies; MobileGlues may not
expose a compatible pbuffer; and modern Minecraft may require GL functions
the compatibility layer does not provide. Those are reported as runtime
failures rather than silently presented as a successful game session.

## Graphics and input diagnostics

The graphics diagnostics page uses an Android EGL / OpenGL ES surface and
draws a test triangle. The gameplay path uses a child-process EGL pbuffer and
a shared-memory frame ring; the Android SurfaceView copies those frames to the
screen. Touch controls and physical keyboard input are sent over a private
local socket. Short touch taps become mouse click press/release events, while
drags are sent as relative camera motion plus absolute pointer coordinates.
Scroll-wheel and Unicode character events are forwarded as well.

The GLFW shim is adapted from the EGL-oriented part of Mobilix; all
OSMesa/Pojav conditional code was removed. Its required attribution is shown
in Settings and this README.

**This diagnostics path is not a Minecraft renderer.** The Android EGL host
and GLFW key translation, tap/swipe distinction, pointer coordinates and
printable Unicode keyboard events are recorded in the JNI queue. A physical
keyboard and scroll wheel are forwarded through the touch overlay.
OpenAL Soft 1.25.2 is built for arm64 with the Android OpenSL ES backend; the
graphics diagnostics page opens an output device, creates an ALC context,
reports its information, then closes it. This tests the Android audio output
stack but does not play Minecraft audio.

The APK build now downloads MobileGlues 2.0.1.1 from its official release,
verifies the published SHA-256, and packages its ARM64 OpenGL ES translation
library. The GLFW shim loads that provider as its GL/EGL implementation.

The LWJGL 3 Android native bundle, MobileGlues and the custom GLFW shim are
packaged and the child-process/frame transport is wired into the launch page.
However, Minecraft has not yet been demonstrated running on a physical phone.
A successful APK build or Java-process creation is not a successful game
launch; the pbuffer, shader compatibility, keyboard/mouse events, audio and
actual game menu still need on-device verification.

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
- Minecraft is now launched in a child HotSpot process, with a shared-memory
  EGL pbuffer frame path and local-socket input path. These paths are
  experimental and not yet validated on a physical phone.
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
