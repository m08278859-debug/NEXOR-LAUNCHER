package com.nexor.launcher

/**
 * JNI gateway for the embedded Java runtime and native Android render/input host.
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

    /** Must be called on the active GLSurfaceView render thread. */
    external fun captureCurrentEglContext(): String

    external fun updateGraphicsSurfaceSize(width: Int, height: Int)
    external fun pushTouchEvent(action: Int, x: Float, y: Float, pointerId: Int)
    external fun pushKeyEvent(keyCode: Int, action: Int)

    /** Returns and removes the oldest queued event, or null when empty. */
    external fun pollInputEvent(): String?
}
