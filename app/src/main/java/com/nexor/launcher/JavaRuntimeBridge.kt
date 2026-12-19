package com.nexor.launcher

import android.view.Surface

/**
 * JNI gateway for the embedded Java runtime and native Android render/input host.
 */
internal object JavaRuntimeBridge {
    init {
        System.loadLibrary("nexor_jvmbridge")
    }

    external fun validateRuntime(
        javaHome: String,
        dependencyDirectory: String
    ): String

    /** Starts the embedded HotSpot VM once and invokes the game's main class. */
    external fun startMinecraft(
        javaHome: String,
        dependencyDirectory: String,
        nativeLibraryDirectory: String,
        mainClass: String,
        vmOptions: Array<String>,
        gameArguments: Array<String>
    ): String

    /** Must be called on the active GLSurfaceView render thread. */
    external fun captureCurrentEglContext(): String

    /** Returns EGL display, context, draw surface, width and height for the current GL thread. */
    external fun currentEglHandles(): LongArray

    /** Rebinds the captured EGL context on the calling GL thread. */
    external fun makeCapturedEglContextCurrent(): Boolean

    /** Swaps the captured EGL draw surface on the current render thread. */
    external fun swapCapturedEglBuffers(): Boolean

    external fun updateGraphicsSurfaceSize(width: Int, height: Int)
    external fun pushTouchEvent(action: Int, x: Float, y: Float, pointerId: Int)
    external fun pushKeyEvent(keyCode: Int, action: Int)

    external fun pushMouseMotionEvent(deltaX: Float, deltaY: Float, cursorX: Float, cursorY: Float)
    external fun pushMouseButtonEvent(button: Int, action: Int, x: Float, y: Float)
    external fun pushScrollEvent(horizontal: Float, vertical: Float)
    external fun pushCharacterEvent(codePoint: Int)

    /** Returns and removes the oldest queued event, or null when empty. */
    external fun pollInputEvent(): String?

    /** Loads the selected Android OpenGL/EGL provider for the native GLFW window. */
    external fun prepareAndroidGameGraphics(glLibraryPath: String): String

    /** Attaches the current Android Surface to the native GLFW window provider. */
    external fun setAndroidGameSurface(surface: Surface, width: Int, height: Int): String

    /** Notifies GLFW that Android destroyed the game surface. */
    external fun clearAndroidGameSurface()

    /** Opens the Android OpenAL output device, creates a context and closes the probe session. */
    external fun probeOpenAlOutput(): String
}
