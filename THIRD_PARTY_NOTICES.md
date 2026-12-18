# Third-party notices

## NLauncher OpenJDK 21 Android runtime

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
from the NLauncher and Termux projects. It is an experimental headless runtime.
No PojavLauncher app, launcher library, or launcher source code is included
or required by NEXOR Launcher.
