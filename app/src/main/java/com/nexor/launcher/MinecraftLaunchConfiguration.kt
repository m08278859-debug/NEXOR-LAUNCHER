package com.nexor.launcher

import java.io.File

/**
 * Final JVM invocation assembled from a validated metadata launch plan.
 * GameSurfacePage attaches the Android Surface before executing this config.
 */
internal data class MinecraftLaunchConfiguration(
    val javaHome: File,
    val windowingBackend: MinecraftWindowingBackend,
    val workingDirectory: File,
    val nativeLibraryDirectory: File,
    val launcherNativeLibraryDirectory: File? = null,
    val mainClass: String,
    val classpath: List<File>,
    val jvmArguments: List<String>,
    val gameArguments: List<String>
) {
    val mainArguments: List<String>
        get() = jvmArguments + mainClass + gameArguments
}

internal object MinecraftLaunchConfigurationBuilder {
    fun build(
        plan: MinecraftLaunchPlan,
        runtimeHome: File,
        gameRoot: File,
        nativeLibraryDirectory: File,
        launcherNativeLibraryDirectory: File? = null
    ): MinecraftLaunchConfiguration {
        require(plan.isMetadataComplete) {
            buildString {
                append("План запуска неполный: ")
                if (plan.unresolvedPlaceholders.isNotEmpty()) {
                    append("не заполнены ${plan.unresolvedPlaceholders.joinToString()}; ")
                }
                if (plan.missingLibraries.isNotEmpty()) {
                    append("нет библиотек ${plan.missingLibraries.take(4).joinToString()}; ")
                }
                if (plan.missingFiles.isNotEmpty()) {
                    append("нет файлов ${plan.missingFiles.take(4).joinToString()}; ")
                }
                if (plan.missingAssetObjects > 0) {
                    append("не хватает ресурсов: ${plan.missingAssetObjects}; ")
                }
            }
        }

        val root = gameRoot.canonicalFile
        val javaHome = runtimeHome.canonicalFile
        val jvmLibrary = JavaRuntimeManager.hotspotLibrary(javaHome)
            ?: throw IllegalStateException("HotSpot libjvm.so не найдена в выбранном Java runtime")
        check(javaHome.isDirectory) {
            "Выбранный Java runtime не найден"
        }
        AndroidElfVerifier.requireArm64SharedLibrary(jvmLibrary)
        val releaseFile = File(javaHome, "release")
        check(releaseFile.isFile) {
            "В Java runtime отсутствует release metadata"
        }
        val installedJavaMajor = JavaRuntimeManager.javaMajorFromRelease(
            releaseFile.readText(Charsets.UTF_8)
        ) ?: throw IllegalStateException("Не удалось определить версию установленной Java")
        check(installedJavaMajor >= plan.javaMajor) {
            "Minecraft требует Java ${plan.javaMajor}, а выбранный runtime — Java $installedJavaMajor"
        }

        val workingDirectory = plan.instanceDirectory.canonicalFile
        require(workingDirectory == root || workingDirectory.path.startsWith(root.path + File.separator)) {
            "Игровая папка выходит за каталог приложения"
        }
        check(workingDirectory.isDirectory) { "Папка игрового профиля не создана" }

        val nativeDirectory = nativeLibraryDirectory.canonicalFile
        val launcherNativeDirectory = launcherNativeLibraryDirectory?.canonicalFile
        require(nativeDirectory == root || nativeDirectory.path.startsWith(root.path + File.separator)) {
            "Папка нативных библиотек выходит за каталог приложения"
        }
        if (launcherNativeLibraryDirectory != null &&
            plan.windowingBackend == MinecraftWindowingBackend.GLFW
        ) {
            AndroidNativeLibraryStager.stage(
                launcherNativeLibraryDirectory,
                nativeDirectory
            )
        }

        val backendReport = AndroidMinecraftBackendRegistry.inspect(
            plan.windowingBackend,
            nativeDirectory,
            launcherNativeDirectory
        )
        require(plan.windowingBackend != MinecraftWindowingBackend.UNKNOWN) {
            "Не удалось определить графический backend Minecraft"
        }
        check(backendReport.missingLibraries.isEmpty()) {
            "Набор нативных библиотек неполный: ${backendReport.missingLibraries.joinToString()}"
        }
        check(backendReport.invalidLibraries.isEmpty()) {
            "Найден неверный ARM64 ELF: ${backendReport.invalidLibraries.joinToString()}"
        }
        // File/ABI checks validate the native bundle, not GPU compatibility.
        // The GLFW/EGL execution path is wired, but the first real game session
        // still needs confirmation on a physical Android device.

        val glfwLibraryDirectory = launcherNativeDirectory ?: nativeDirectory
        val openAlLibraryDirectory = launcherNativeDirectory ?: nativeDirectory
        val glfwLibrary = File(glfwLibraryDirectory, "libglfw.so")
        val openAlLibrary = File(openAlLibraryDirectory, "libopenal.so")

        val classpath = plan.classpath.map { it.canonicalFile }.distinctBy { it.path }
        check(classpath.isNotEmpty() && classpath.all { it.isFile }) {
            "Classpath содержит отсутствующие файлы"
        }
        val classpathValue = classpath.joinToString(File.pathSeparator) { it.absolutePath }

        val jvmArguments = plan.jvmArguments
            .filterNot {
                it.startsWith("-Djava.library.path=") ||
                    it.startsWith("-Dorg.lwjgl.librarypath=") ||
                    it.startsWith("-Duser.dir=") ||
                    it.startsWith("-Djava.io.tmpdir=")
            }
            .toMutableList()

        val classpathIndex = jvmArguments.indexOf("-cp").takeIf { it >= 0 }
            ?: jvmArguments.indexOf("-classpath").takeIf { it >= 0 }
        if (classpathIndex == null) {
            jvmArguments.add("-cp")
            jvmArguments.add(classpathValue)
        } else {
            check(classpathIndex + 1 < jvmArguments.size) {
                "В JVM аргументах указан classpath без значения"
            }
            jvmArguments[classpathIndex + 1] = classpathValue
        }

        val tempDirectory = File(workingDirectory, "nexor-tmp")
        check(tempDirectory.mkdirs() || tempDirectory.isDirectory) {
            "Не удалось создать временную папку игрового профиля"
        }
        jvmArguments += listOf(
            "-Djava.home=${javaHome.absolutePath}",
            "-Duser.dir=${workingDirectory.absolutePath}",
            "-Djava.io.tmpdir=${tempDirectory.absolutePath}",
            "-Djava.library.path=${nativeDirectory.absolutePath}",
            "-Dorg.lwjgl.librarypath=${nativeDirectory.absolutePath}",
            // LWJGL 3.3.1 supports absolute paths through its *libname properties.
            // The child game process loads GLFW, OpenAL and MobileGlues from
            // the APK-installed nativeLibraryDir. Other LWJGL bindings are
            // staged into this version-specific native directory.
            "-Dorg.lwjgl.libname=${File(nativeDirectory, "liblwjgl.so").absolutePath}",
            "-Dorg.lwjgl.opengl.libname=${File(nativeDirectory, "liblwjgl_opengl.so").absolutePath}",
            "-Dorg.lwjgl.glfw.libname=${glfwLibrary.absolutePath}",
            "-Dorg.lwjgl.openal.libname=${openAlLibrary.absolutePath}",
            "-Dorg.lwjgl.stb.libname=${File(nativeDirectory, "liblwjgl_stb.so").absolutePath}",
            "-Dorg.lwjgl.freetype.libname=${File(nativeDirectory, "liblwjgl_freetype.so").absolutePath}",
            "-Dorg.lwjgl.system.SharedLibraryExtractPath=${tempDirectory.absolutePath}"
        )

        require(plan.mainClass.matches(Regex("[A-Za-z0-9_.$]+"))) {
            "Некорректный главный класс Minecraft"
        }
        require(plan.gameArguments.none { it.contains(Regex("""\$\{[^}]+}""")) }) {
            "В игровых аргументах остались незаполненные параметры"
        }

        return MinecraftLaunchConfiguration(
            javaHome = javaHome,
            windowingBackend = plan.windowingBackend,
            workingDirectory = workingDirectory,
            nativeLibraryDirectory = nativeDirectory,
            launcherNativeLibraryDirectory = launcherNativeDirectory,
            mainClass = plan.mainClass,
            classpath = classpath,
            jvmArguments = jvmArguments,
            gameArguments = plan.gameArguments
        )
    }
}
