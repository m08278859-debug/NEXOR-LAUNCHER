package com.nexor.launcher

import java.io.File

/**
 * Stages ARM64 LWJGL libraries beside the version-specific Minecraft natives.
 * GLFW, OpenAL, MobileGlues and the APK-bundled process host remain in the
 * Android nativeLibraryDir and are loaded/executed by the child process.
 */
internal object AndroidNativeLibraryStager {
    // These libraries are also dependencies or dynamically loaded providers of the app's JNI
    // bridge. Keep one process-wide instance so the Surface/EGL and GL-provider state, plus OpenAL device state, are shared
    // with Minecraft's LWJGL loader.
    private val processSharedLibraries = setOf(
        "libglfw.so",
        "libopenal.so",
        "libmobileglues.so",
        "libnexor_gamehost.so"
    )

    val requiredLibraries = listOf(
        "liblwjgl.so",
        "liblwjgl_opengl.so",
        "liblwjgl_stb.so",
        "liblwjgl_freetype.so",
        "libglfw.so",
        "libopenal.so",
        "libmobileglues.so",
        "libnexor_gamehost.so"
    )

    fun stage(
        applicationNativeLibraryDirectory: File,
        gameNativeLibraryDirectory: File
    ): List<File> {
        val sourceRoot = applicationNativeLibraryDirectory.canonicalFile
        val targetRoot = gameNativeLibraryDirectory.canonicalFile
        check(sourceRoot.isDirectory) {
            "Папка нативных библиотек NEXOR не найдена: $sourceRoot"
        }
        check(targetRoot.mkdirs() || targetRoot.isDirectory) {
            "Не удалось создать папку нативных библиотек Minecraft"
        }

        return requiredLibraries.map { name ->
            val source = File(sourceRoot, name).canonicalFile
            require(source.parentFile == sourceRoot && source.isFile) {
                "В APK отсутствует обязательная ARM64-библиотека $name"
            }
            AndroidElfVerifier.requireArm64SharedLibrary(source)

            if (name in processSharedLibraries) {
                // Remove stale copies from earlier launcher builds so neither
                // LWJGL nor the dynamic linker can select a second instance.
                val staleCopy = File(targetRoot, name)
                if (staleCopy.exists()) {
                    check(staleCopy.delete()) {
                        "Не удалось удалить старую копию общей библиотеки $name"
                    }
                }
                // LWJGL must load the exact same absolute path already loaded
                // as a dependency of libnexor_jvmbridge.so.
                return@map source
            }

            val destination = File(targetRoot, name).canonicalFile
            require(destination.parentFile == targetRoot) {
                "Недопустимый путь нативной библиотеки $name"
            }
            if (!destination.isFile || destination.length() != source.length() ||
                !sameContent(source, destination)
            ) {
                val temporary = File(targetRoot, ".$name.part")
                try {
                    source.inputStream().buffered().use { input ->
                        temporary.outputStream().buffered().use { output ->
                            input.copyTo(output, DEFAULT_BUFFER_SIZE)
                        }
                    }
                    check(temporary.length() == source.length()) {
                        "Копирование $name завершилось не полностью"
                    }
                    AndroidElfVerifier.requireArm64SharedLibrary(temporary)
                    if (destination.exists()) {
                        check(destination.delete()) {
                            "Не удалось заменить старую версию $name"
                        }
                    }
                    check(temporary.renameTo(destination)) {
                        "Не удалось установить $name в игровой профиль"
                    }
                } finally {
                    if (temporary.exists()) temporary.delete()
                }
            }
            AndroidElfVerifier.requireArm64SharedLibrary(destination)
            destination
        }
    }

    private fun sameContent(first: File, second: File): Boolean {
        if (!first.isFile || !second.isFile || first.length() != second.length()) return false
        var identical = true
        first.inputStream().buffered().use { left ->
            second.inputStream().buffered().use { right ->
                val x = ByteArray(32 * 1024)
                val y = ByteArray(32 * 1024)
                while (true) {
                    val count = left.read(x)
                    if (count < 0) break
                    if (count != right.read(y)) {
                        identical = false
                        break
                    }
                    for (index in 0 until count) {
                        if (x[index] != y[index]) {
                            identical = false
                            break
                        }
                    }
                    if (!identical) break
                }
            }
        }
        return identical
    }
}
