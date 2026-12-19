package com.nexor.launcher

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Explicit capability report for each Minecraft windowing generation.
 *
 * GLFW is hosted by a child Android ARM64 HotSpot executable. The native shim
 * creates a MobileGlues EGL pbuffer, publishes RGBA frames through a shared
 * file-backed ring, and receives input over a local Unix-domain socket.
 * Device-specific pbuffer support and binary execution remain runtime checks.
 */
internal data class AndroidBackendReport(
    val backend: MinecraftWindowingBackend,
    val requiredLibraries: List<String>,
    val missingLibraries: List<String>,
    val invalidLibraries: List<String>,
    val adapterImplemented: Boolean,
    val message: String
) {
    val isReady: Boolean
        get() = adapterImplemented &&
            missingLibraries.isEmpty() &&
            invalidLibraries.isEmpty()
}

internal object AndroidMinecraftBackendRegistry {
    /**
     * Android application processes already run ART. Android supports only one
     * Java VM per process, so an embedded HotSpot VM cannot be started here.
     * Keep the game launch gate closed until a separate-process renderer/IPC
     * host exists.
     */
    const val separateGameProcessSupported = true
    const val separateGameProcessStatus =
        "Minecraft запускается в отдельной HotSpot JVM; кадры идут через общий EGL framebuffer, управление — через локальный IPC. Проверка MobileGlues на устройстве ещё необходима."

    fun inspect(
        backend: MinecraftWindowingBackend,
        nativeLibraryDirectory: File,
        launcherNativeLibraryDirectory: File? = null
    ): AndroidBackendReport {
        val required = when (backend) {
            MinecraftWindowingBackend.LEGACY_LWJGL2 -> listOf(
                "liblwjgl.so",
                "liblwjgl_util.so",
                "libopenal.so"
            )
            MinecraftWindowingBackend.GLFW -> listOf(
                // LWJGL 3.3.1 uses the core JNI library plus OpenGL/STB
                // bindings. GLFW itself is the Android EGL compatibility ABI;
                // OpenAL is the independently built OpenAL Soft provider.
                "liblwjgl.so",
                "liblwjgl_opengl.so",
                "liblwjgl_stb.so",
                "liblwjgl_freetype.so",
                "libglfw.so",
                "libopenal.so",
                "libmobileglues.so"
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
            MinecraftWindowingBackend.UNKNOWN -> emptyList()
        }
        val directory = nativeLibraryDirectory.canonicalFile
        val launcherDirectory = launcherNativeLibraryDirectory?.canonicalFile
        fun libraryFile(name: String): File {
            val root = if (name in setOf("libglfw.so", "libopenal.so", "libmobileglues.so")) {
                launcherDirectory ?: directory
            } else {
                directory
            }
            return File(root, name)
        }
        val missing = required.filterNot { libraryFile(it).isFile }
        val invalid = required.mapNotNull { name ->
            val file = libraryFile(name)
            if (!file.isFile) null else runCatching {
                AndroidElfVerifier.requireArm64SharedLibrary(file)
            }.exceptionOrNull()?.let { "$name: ${it.message ?: "неверный ELF"}" }
        }

        // Process/IPC/framebuffer adapter is present for GLFW. Native files and
        // actual EGL pbuffer support remain independent runtime checks.
        val implemented = backend == MinecraftWindowingBackend.GLFW &&
            separateGameProcessSupported
        val message = when {
            backend == MinecraftWindowingBackend.UNKNOWN ->
                "Не удалось определить графический API игры."
            backend == MinecraftWindowingBackend.LEGACY_LWJGL2 ->
                "Android-адаптер LWJGL 2 (окно, OpenGL, ввод и звук) ещё не реализован."
            backend == MinecraftWindowingBackend.GLFW ->
                separateGameProcessStatus
            backend == MinecraftWindowingBackend.SDL3 ->
                "SDL3 Android glue, Vulkan/OpenGL, ввод и звук ещё не интегрированы."
            else -> "Android-графический backend недоступен."
        }

        return AndroidBackendReport(
            backend = backend,
            requiredLibraries = required,
            missingLibraries = missing,
            invalidLibraries = invalid,
            adapterImplemented = implemented,
            message = message
        )
    }

    fun requireReady(report: AndroidBackendReport) {
        val details = buildList {
            if (report.missingLibraries.isNotEmpty()) {
                add("нет библиотек: ${report.missingLibraries.joinToString()}")
            }
            if (report.invalidLibraries.isNotEmpty()) {
                add("неверные ELF: ${report.invalidLibraries.joinToString()}")
            }
            if (!report.adapterImplemented) add(report.message)
        }
        check(report.isReady) {
            "Minecraft backend ${report.backend.displayName} не готов: ${details.joinToString("; ")}"
        }
    }
}

/**
 * Prepares a validated launch configuration for AndroidGameProcessSession.
 * Minecraft never attempts to create a second VM inside the ART app process.
 */
internal object MinecraftLaunchBackend {
    fun inspect(
        plan: MinecraftLaunchPlan,
        nativeLibraryDirectory: File,
        launcherNativeLibraryDirectory: File? = null
    ): AndroidBackendReport = AndroidMinecraftBackendRegistry.inspect(
        plan.windowingBackend,
        nativeLibraryDirectory,
        launcherNativeLibraryDirectory
    )

    suspend fun prepare(
        plan: MinecraftLaunchPlan,
        runtimeHome: File,
        gameRoot: File,
        nativeLibraryDirectory: File,
        @Suppress("UNUSED_PARAMETER") dependencyDirectory: File,
        launcherNativeLibraryDirectory: File? = null
    ): MinecraftLaunchConfiguration {
        require(plan.windowingBackend == MinecraftWindowingBackend.GLFW) {
            "Для отдельной JVM сейчас поддерживается только LWJGL 3 / GLFW."
        }
        val processNativeDirectory = requireNotNull(launcherNativeLibraryDirectory) {
            "Нужен каталог нативных библиотек NEXOR для GLFW, OpenAL и MobileGlues."
        }
        withContext(Dispatchers.IO) {
            AndroidNativeLibraryStager.stage(processNativeDirectory, nativeLibraryDirectory)
        }

        val report = inspect(plan, nativeLibraryDirectory, launcherNativeLibraryDirectory)
        AndroidMinecraftBackendRegistry.requireReady(report)

        val configuration = withContext(Dispatchers.IO) {
            MinecraftLaunchConfigurationBuilder.build(
                plan = plan,
                runtimeHome = runtimeHome,
                gameRoot = gameRoot,
                nativeLibraryDirectory = nativeLibraryDirectory,
                launcherNativeLibraryDirectory = launcherNativeLibraryDirectory
            )
        }
        val javaExecutable = File(configuration.javaHome, "bin/java")
        check(javaExecutable.isFile) {
            "В установленной Android Java отсутствует исполняемый файл bin/java."
        }
        check(javaExecutable.canExecute()) {
            "Android не разрешает запуск bin/java из папки приложения. Этот runtime нельзя использовать как отдельный процесс."
        }
        return configuration
    }
}
