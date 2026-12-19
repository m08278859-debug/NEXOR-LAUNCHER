package com.nexor.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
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

    @Volatile private var frameBuffer: SharedGameFrameBuffer? = null
    @Volatile private var frameThread: Thread? = null
    @Volatile private var lastFrame: Bitmap? = null
    private val framePaint = Paint(Paint.FILTER_BITMAP_FLAG)

    init {
        setBackgroundColor(Color.BLACK)
        holder.setFormat(PixelFormat.RGBA_8888)
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
        keepScreenOn = true
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        onStatus("OK: экран Android готов принимать кадры отдельной JVM.")
    }

    override fun surfaceChanged(
        holder: SurfaceHolder,
        format: Int,
        width: Int,
        height: Int
    ) {
        onStatus("OK: экран Android · ${width}×${height}; готов к выводу Minecraft.")
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        input.releaseAll()
        onStatus("Экран Android временно скрыт; игровой процесс продолжает работать.")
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
        stopFrameStreaming()
        input.releaseAll()
        holder.removeCallback(this)
        super.onDetachedFromWindow()
    }

    /** Starts the UI-side copy loop for frames written by the child JVM. */
    fun startFrameStreaming(shared: SharedGameFrameBuffer) {
        frameBuffer = shared
        if (frameThread?.isAlive == true) return
        frameThread = Thread({
            var lastSequence = 0L
            while (!Thread.currentThread().isInterrupted) {
                try {
                    val next = frameBuffer?.readLatestFrame()
                    if (next != null) {
                        lastFrame = next
                        lastSequence++
                    }
                    val frame = lastFrame
                    if (frame != null && holder.surface.isValid) {
                        val canvas: Canvas? = runCatching { holder.lockCanvas() }.getOrNull()
                        if (canvas != null) {
                            try {
                                canvas.drawColor(Color.BLACK)
                                canvas.drawBitmap(
                                    frame,
                                    null,
                                    Rect(0, 0, canvas.width, canvas.height),
                                    framePaint
                                )
                            } finally {
                                runCatching { holder.unlockCanvasAndPost(canvas) }
                            }
                        }
                    }
                    Thread.sleep(33)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                } catch (error: Exception) {
                    onStatus("ERROR: ошибка вывода кадра: ${error.message ?: error.javaClass.simpleName}")
                    try { Thread.sleep(100) } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                }
            }
        }, "NEXOR-Frame-Output").apply {
            isDaemon = true
            start()
        }
        onStatus("OK: включён вывод кадров из отдельного игрового процесса.")
    }

    fun stopFrameStreaming() {
        frameThread?.interrupt()
        frameThread = null
        frameBuffer = null
        lastFrame = null
    }
}
