package com.nexor.launcher

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Explicit capability report for each Minecraft windowing generation.
 *
 * NEXOR has an Android EGL Surface bridge, GLFW input mapping, LWJGL 3.3.1,
 * MobileGlues and OpenAL Soft. The capability gate checks the required ARM64
 * files; actual Minecraft rendering still requires a physical-device test.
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
    const val embeddedJvmLaunchSupported = false
    const val embeddedJvmLaunchBlockReason =
        "Запуск HotSpot внутри Android-приложения невозможен: процесс уже использует ART, а Android разрешает только одну JVM на процесс. Для Minecraft нужен отдельный игровой процесс с передачей изображения и ввода; он ещё не реализован."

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

        // The Android GLFW/EGL surface bridge, LWJGL 3.3.1 native build,
        // MobileGlues GL provider and OpenAL Soft provider are now part of the
        // ARM64 backend. Missing/invalid files still keep the capability closed.
        // Physical-device launch validation remains a separate release gate.
        val implemented = backend == MinecraftWindowingBackend.GLFW &&
            embeddedJvmLaunchSupported
        val message = when {
            backend == MinecraftWindowingBackend.UNKNOWN ->
                "Не удалось определить графический API игры."
            backend == MinecraftWindowingBackend.LEGACY_LWJGL2 ->
                "Android-адаптер LWJGL 2 (окно, OpenGL, ввод и звук) ещё не реализован."
            backend == MinecraftWindowingBackend.GLFW ->
                embeddedJvmLaunchBlockReason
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
 * GameSurfacePage attaches the Android Surface before preparing the JVM, then
 * executes the prepared Minecraft main class on its dedicated game thread.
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
        dependencyDirectory: File,
        launcherNativeLibraryDirectory: File? = null
    ): PreparedMinecraftLaunch {
        check(AndroidMinecraftBackendRegistry.embeddedJvmLaunchSupported) {
            AndroidMinecraftBackendRegistry.embeddedJvmLaunchBlockReason
        }
        // Stage the APK-owned native bundle before evaluating the backend report.
        // The configuration builder repeats this idempotently for preflight flows.
        if (plan.windowingBackend == MinecraftWindowingBackend.GLFW) {
            val processNativeDirectory = requireNotNull(launcherNativeLibraryDirectory) {
                "Android app nativeLibraryDir is required to reuse the process-wide GLFW/OpenAL/MobileGlues libraries"
            }
            withContext(Dispatchers.IO) {
                AndroidNativeLibraryStager.stage(
                    processNativeDirectory,
                    nativeLibraryDirectory
                )
            }
        }
        val report = inspect(plan, nativeLibraryDirectory, launcherNativeLibraryDirectory)
        AndroidMinecraftBackendRegistry.requireReady(report)
        val configuration = MinecraftLaunchConfigurationBuilder.build(
            plan = plan,
            runtimeHome = runtimeHome,
            gameRoot = gameRoot,
            nativeLibraryDirectory = nativeLibraryDirectory,
            launcherNativeLibraryDirectory = launcherNativeLibraryDirectory
        )
        return EmbeddedMinecraftLauncher.prepare(configuration, dependencyDirectory)
    }
}
