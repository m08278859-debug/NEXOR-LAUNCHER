package com.nexor.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView

/**
 * Real Android native-window host for the GLFW compatibility layer.
 *
 * The Minecraft renderer will create/make-current its EGL context on the
 * Minecraft render thread through libglfw.so. This view only owns the Android
 * Surface lifecycle and forwards Android input; it is not itself a renderer.
 */
internal class AndroidGameSurfaceView(
    context: Context,
    private val input: AndroidGameInputAdapter,
    private val onStatus: (String) -> Unit
) : SurfaceView(context), SurfaceHolder.Callback {

    @Volatile
    private var nativeSurfaceAttached = false

    init {
        setBackgroundColor(Color.BLACK)
        holder.setFormat(PixelFormat.RGBA_8888)
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
        keepScreenOn = true
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        attachSurface(holder)
    }

    override fun surfaceChanged(
        holder: SurfaceHolder,
        format: Int,
        width: Int,
        height: Int
    ) {
        attachSurface(holder, width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        nativeSurfaceAttached = false
        runCatching { JavaRuntimeBridge.clearAndroidGameSurface() }
        input.releaseAll()
        onStatus("Android уничтожил игровую поверхность. GLFW получил событие потери окна.")
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        requestFocus()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                input.onTouch(
                    AndroidGameInputAdapter.ACTION_DOWN,
                    event.getX(index),
                    event.getY(index),
                    event.getPointerId(index)
                )
            }
            MotionEvent.ACTION_MOVE -> {
                for (index in 0 until event.pointerCount) {
                    input.onTouch(
                        AndroidGameInputAdapter.ACTION_MOVE,
                        event.getX(index),
                        event.getY(index),
                        event.getPointerId(index)
                    )
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val index = event.actionIndex
                input.onTouch(
                    AndroidGameInputAdapter.ACTION_UP,
                    event.getX(index),
                    event.getY(index),
                    event.getPointerId(index)
                )
            }
            MotionEvent.ACTION_CANCEL -> {
                input.recordTouch(AndroidGameInputAdapter.ACTION_CANCEL, 0f, 0f, -1)
                input.releaseAll()
            }
        }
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
        if (nativeSurfaceAttached) {
            nativeSurfaceAttached = false
            runCatching { JavaRuntimeBridge.clearAndroidGameSurface() }
        }
        input.releaseAll()
        holder.removeCallback(this)
        super.onDetachedFromWindow()
    }

    private fun attachSurface(holder: SurfaceHolder, requestedWidth: Int = width, requestedHeight: Int = height) {
        val surface = holder.surface
        val w = requestedWidth.coerceAtLeast(1)
        val h = requestedHeight.coerceAtLeast(1)
        if (!surface.isValid) {
            onStatus("Android Surface пока недоступна.")
            return
        }
        val result = runCatching {
            JavaRuntimeBridge.setAndroidGameSurface(surface, w, h)
        }.getOrElse { "ERROR: ${it.message ?: it.javaClass.simpleName}" }
        nativeSurfaceAttached = result.startsWith("OK:")
        onStatus(
            if (nativeSurfaceAttached) {
                "OK: ANativeWindow подключён к GLFW · ${w}×${h}. EGL-контекст создаёт игровой render thread."
            } else {
                result
            }
        )
    }
}
