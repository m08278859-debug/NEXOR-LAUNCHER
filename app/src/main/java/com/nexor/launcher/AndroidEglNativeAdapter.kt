package com.nexor.launcher

/**
 * Native-side EGL surface contract used by the future GLFW implementation.
 *
 * All methods are intended to be called on the GLSurfaceView render thread.
 * This captures the actual EGL objects created by Android, not a synthetic
 * window handle, and exposes the bounded native input queue for consumption.
 */
internal object AndroidEglNativeAdapter {
    data class SurfaceState(
        val display: Long,
        val context: Long,
        val drawSurface: Long,
        val width: Int,
        val height: Int
    )

    fun captureCurrentSurface(): SurfaceState {
        val status = JavaRuntimeBridge.captureCurrentEglContext()
        check(status.startsWith("OK:")) { status }
        val handles = JavaRuntimeBridge.currentEglHandles()
        check(handles.size == 5 && handles[0] != 0L && handles[1] != 0L && handles[2] != 0L) {
            "Android не вернул действительные EGL display/context/surface"
        }
        check(JavaRuntimeBridge.makeCapturedEglContextCurrent()) {
            "Не удалось сделать EGL-контекст текущим на render thread"
        }
        return SurfaceState(
            display = handles[0],
            context = handles[1],
            drawSurface = handles[2],
            width = handles[3].toInt().coerceAtLeast(0),
            height = handles[4].toInt().coerceAtLeast(0)
        )
    }

    fun swapBuffers(): Boolean = JavaRuntimeBridge.swapCapturedEglBuffers()

    fun pollInputEvent(): String? = JavaRuntimeBridge.pollInputEvent()
}
