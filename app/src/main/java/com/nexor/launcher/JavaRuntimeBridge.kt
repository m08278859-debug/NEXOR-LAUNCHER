package com.nexor.launcher

/**
 * Starts the separately packaged HotSpot VM inside the app process.
 * A successful probe confirms Java itself starts; it does not mean Minecraft
 * rendering or game launch is ready.
 */
internal object JavaRuntimeBridge {
    init {
        System.loadLibrary("nexor_jvmbridge")
    }

    external fun probe(
        javaHome: String,
        temporaryDirectory: String,
        dependencyDirectory: String
    ): String
}
