package com.nexor.launcher

import java.io.File

/**
 * Final, validated JVM invocation assembled from a metadata launch plan.
 * This remains separate from execution until the Android LWJGL/GLFW backend
 * is connected.
 */
internal data class MinecraftLaunchConfiguration(
    val javaHome: File,
    val windowingBackend: MinecraftWindowingBackend,
    val workingDirectory: File,
    val nativeLibraryDirectory: File,
    val mainClass: String,
    val classpath: List<File>,
    val jvmArguments: List<String>,
    val gameArguments: List<String>
) {
    val mainArguments: List<String>
        get() = jvmArguments + mainClass + gameArguments
}

internal object MinecraftLaunchConfigurationBuilder {
    private fun requiredAndroidLibraries(backend: MinecraftWindowingBackend): List<String> =
        when (backend) {
            MinecraftWindowingBackend.GLFW -> listOf(
                "liblwjgl.so",
                "liblwjgl_opengl.so",
                "liblwjgl_glfw.so",
                "libglfw.so",
                "liblwjgl_openal.so",
                "libopenal.so",
                "liblwjgl_stb.so"
            )
            MinecraftWindowingBackend.SDL3 -> listOf(
                "libSDL3.so",
                "liblwjgl.so",
                "liblwjgl_opengl.so",
                "liblwjgl_stb.so",
                "liblwjgl_vma.so",
                "libshaderc.so",
                "libspirv-cross.so",
                "libfreetype.so",
                "libopenal.so"
            )
            MinecraftWindowingBackend.LEGACY_LWJGL2 ->
                throw IllegalStateException(
                    "Для старого поколения Minecraft нужен отдельный Android-адаптер LWJGL 2; он ещё не подключён"
                )
            MinecraftWindowingBackend.UNKNOWN ->
                throw IllegalStateException(
                    "Не удалось определить поколение графического движка по библиотекам version.json"
                )
        }

    fun build(
        plan: MinecraftLaunchPlan,
        runtimeHome: File,
        gameRoot: File,
        nativeLibraryDirectory: File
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
        require(nativeDirectory == root || nativeDirectory.path.startsWith(root.path + File.separator)) {
            "Папка нативных библиотек выходит за каталог приложения"
        }
        check(nativeDirectory.isDirectory) {
            "Android-графический адаптер ещё не установлен"
        }
        val requiredAndroidLibraries = requiredAndroidLibraries(plan.windowingBackend)
        val missingNative = requiredAndroidLibraries.filterNot { File(nativeDirectory, it).isFile }
        check(missingNative.isEmpty()) {
            "Не хватает Android-библиотек для ${plan.windowingBackend}: ${missingNative.joinToString()}"
        }
        val invalidNative = requiredAndroidLibraries.mapNotNull { name ->
            val library = File(nativeDirectory, name)
            runCatching { AndroidElfVerifier.requireArm64SharedLibrary(library) }
                .exceptionOrNull()
                ?.let { "$name: ${it.message ?: "неверный ELF"}" }
        }
        check(invalidNative.isEmpty()) {
            "Android backend содержит несовместимые нативные библиотеки: ${invalidNative.joinToString()}"
        }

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
            mainClass = plan.mainClass,
            classpath = classpath,
            jvmArguments = jvmArguments,
            gameArguments = plan.gameArguments
        )
    }
}
