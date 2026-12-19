package com.nexor.launcher

import android.content.Context
import android.opengl.GLSurfaceView
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.FrameLayout
import android.view.ViewGroup
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Reusable Android EGL render-thread host for the future NEXOR LWJGL 3 port.
 *
 * It owns the Android surface lifecycle, an OpenGL ES 3 context, touch/gamepad
 * input and a snapshot of the current EGL handles. It does NOT implement the
 * GLFW native ABI, desktop OpenGL 3.x compatibility or OpenAL; callers must
 * not treat this class alone as a runnable Minecraft backend.
 *
 * Renderer callbacks and queueOnRenderThread actions run on the GLSurfaceView
 * render thread, where the EGL context is current.
 */
internal class AndroidLwjgl3SurfaceHost(
    context: Context,
    private val input: AndroidGameInputAdapter,
    renderer: GLSurfaceView.Renderer
) : FrameLayout(context) {
    private val surfaceView = object : GLSurfaceView(context) {
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.pointerCount > 0) {
                if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                    for (index in 0 until event.pointerCount) {
                        input.onTouch(
                            AndroidGameInputAdapter.ACTION_MOVE,
                            event.getX(index),
                            event.getY(index),
                            event.getPointerId(index)
                        )
                    }
                } else {
                    val index = event.actionIndex.coerceIn(0, event.pointerCount - 1)
                    input.onTouch(
                        event.actionMasked,
                        event.getX(index),
                        event.getY(index),
                        event.getPointerId(index)
                    )
                }
            }
            requestFocus()
            return true
        }

        override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
            input.setActionKey(keyCode, true)
            input.recordCharacter(event.unicodeChar)
            return true
        }

        override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
            input.setActionKey(keyCode, false)
            return true
        }

        override fun onGenericMotionEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_SCROLL) {
                input.onScroll(
                    event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                    event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                )
                return true
            }
            return super.onGenericMotionEvent(event)
        }

        override fun onDetachedFromWindow() {
            input.releaseAll()
            super.onDetachedFromWindow()
        }
    }

    private val controlsView = AndroidVirtualGamepadView(context, input)

    @Volatile
    private var eglHandles: LongArray = longArrayOf()

    init {
        surfaceView.setEGLContextClientVersion(3)
        surfaceView.setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        surfaceView.isFocusable = true
        surfaceView.isFocusableInTouchMode = true
        surfaceView.preserveEGLContextOnPause = true
        surfaceView.setRenderer(object : GLSurfaceView.Renderer {
            override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
                eglHandles = runCatching {
                    val state = AndroidEglNativeAdapter.captureCurrentSurface()
                    longArrayOf(
                        state.display,
                        state.context,
                        state.drawSurface,
                        state.width.toLong(),
                        state.height.toLong()
                    )
                }.getOrDefault(longArrayOf())
                renderer.onSurfaceCreated(gl, config)
            }

            override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
                runCatching {
                    JavaRuntimeBridge.updateGraphicsSurfaceSize(width, height)
                    val state = AndroidEglNativeAdapter.captureCurrentSurface()
                    eglHandles = longArrayOf(
                        state.display,
                        state.context,
                        state.drawSurface,
                        width.toLong(),
                        height.toLong()
                    )
                }
                renderer.onSurfaceChanged(gl, width, height)
            }

            override fun onDrawFrame(gl: GL10?) {
                renderer.onDrawFrame(gl)
            }
        })
        surfaceView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY

        addView(
            surfaceView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        addView(
            controlsView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    /** Must be called when the hosting Activity resumes. */
    fun onResume() {
        surfaceView.onResume()
    }

    /** Must be called when the hosting Activity pauses. */
    fun onPause() {
        input.releaseAll()
        surfaceView.onPause()
    }

    /** Run EGL-dependent work on the thread that owns the current EGL context. */
    fun queueOnRenderThread(action: () -> Unit) {
        surfaceView.queueEvent(action)
    }

    fun requestRender() {
        surfaceView.requestRender()
    }

    /** Returns [EGL display, EGL context, EGL draw surface, width, height]. */
    fun currentEglHandlesSnapshot(): LongArray = eglHandles.copyOf()

    override fun onDetachedFromWindow() {
        input.releaseAll()
        super.onDetachedFromWindow()
    }
}
