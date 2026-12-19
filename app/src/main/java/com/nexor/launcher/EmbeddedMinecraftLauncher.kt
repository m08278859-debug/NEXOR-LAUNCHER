package com.nexor.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal data class PreparedMinecraftLaunch(
    val javaHome: File,
    val dependencyDirectory: File,
    val nativeLibraryDirectory: File,
    val invocation: EmbeddedJvmInvocation
)

/**
 * Splits blocking runtime preparation from game execution.
 *
 * prepare() may run on an IO dispatcher. runOnCurrentThread() is deliberately
 * synchronous: the future window backend must call it on the game GL thread,
 * after making the Android EGL context current on that same thread.
 */
internal object EmbeddedMinecraftLauncher {
    suspend fun prepare(
        configuration: MinecraftLaunchConfiguration,
        dependencyDirectory: File
    ): PreparedMinecraftLaunch = withContext(Dispatchers.IO) {
        val invocation = EmbeddedJvmInvocationBuilder.build(configuration)
        if (configuration.windowingBackend == MinecraftWindowingBackend.GLFW) {
            val mobileGlues = File(
                configuration.launcherNativeLibraryDirectory
                    ?: configuration.nativeLibraryDirectory,
                "libmobileglues.so"
            )
            check(mobileGlues.isFile) {
                "Android OpenGL provider MobileGlues is missing from the Minecraft profile"
            }
            val graphicsProvider = JavaRuntimeBridge.prepareAndroidGameGraphics(
                mobileGlues.absolutePath
            )
            check(graphicsProvider.startsWith("OK:")) {
                "Не удалось загрузить Android OpenGL/EGL provider: $graphicsProvider"
            }
        }
        val validation = JavaRuntimeBridge.validateRuntime(
            configuration.javaHome.absolutePath,
            dependencyDirectory.absolutePath
        )
        check(validation.startsWith("OK:")) {
            "Java runtime validation failed: $validation"
        }
        PreparedMinecraftLaunch(
            javaHome = configuration.javaHome,
            dependencyDirectory = dependencyDirectory,
            nativeLibraryDirectory = configuration.nativeLibraryDirectory,
            invocation = invocation
        )
    }

    /**
     * Must only be called by the future game-surface host on its GL thread.
     * This method can block for the whole Minecraft session.
     */
    fun runOnCurrentThread(prepared: PreparedMinecraftLaunch): String {
        return JavaRuntimeBridge.startMinecraft(
            javaHome = prepared.javaHome.absolutePath,
            dependencyDirectory = prepared.dependencyDirectory.absolutePath,
            nativeLibraryDirectory = prepared.nativeLibraryDirectory.absolutePath,
            mainClass = prepared.invocation.mainClass,
            vmOptions = prepared.invocation.vmOptions.toTypedArray(),
            gameArguments = prepared.invocation.gameArguments.toTypedArray()
        )
    }
}
