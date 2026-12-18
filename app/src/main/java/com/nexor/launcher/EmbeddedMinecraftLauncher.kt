package com.nexor.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * JNI invocation layer. The caller must first build a launch configuration,
 * which refuses to proceed unless the Android graphics/audio native backend
 * and all game files are present.
 */
internal object EmbeddedMinecraftLauncher {
    suspend fun launch(
        configuration: MinecraftLaunchConfiguration,
        dependencyDirectory: File
    ): String = withContext(Dispatchers.IO) {
        val invocation = EmbeddedJvmInvocationBuilder.build(configuration)
        val validation = JavaRuntimeBridge.validateRuntime(
            configuration.javaHome.absolutePath,
            dependencyDirectory.absolutePath
        )
        check(validation.startsWith("OK:")) {
            "Java runtime validation failed: $validation"
        }

        JavaRuntimeBridge.startMinecraft(
            javaHome = configuration.javaHome.absolutePath,
            dependencyDirectory = dependencyDirectory.absolutePath,
            nativeLibraryDirectory = configuration.nativeLibraryDirectory.absolutePath,
            mainClass = invocation.mainClass,
            vmOptions = invocation.vmOptions.toTypedArray(),
            gameArguments = invocation.gameArguments.toTypedArray()
        )
    }
}
