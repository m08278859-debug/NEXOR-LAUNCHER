package com.nexor.launcher

import android.view.KeyEvent
import kotlin.math.abs

/**
 * Translates Android controls into GLFW-compatible key/mouse input records.
 *
 * A short tap becomes a mouse click; a drag becomes relative mouse movement
 * for camera look. This avoids turning every camera swipe into an attack.
 * The queue still needs a native GLFW event adapter to deliver these records
 * to Minecraft; this class does not claim that the native backend is complete.
 */
internal class AndroidGameInputAdapter(
    private val keySink: (keyCode: Int, action: Int) -> Unit,
    private val touchSink: (action: Int, x: Float, y: Float, pointerId: Int) -> Unit,
    private val mouseMoveSink: (deltaX: Float, deltaY: Float, cursorX: Float, cursorY: Float) -> Unit,
    private val mouseButtonSink: (button: Int, action: Int, x: Float, y: Float) -> Unit,
    private val scrollSink: (horizontal: Float, vertical: Float) -> Unit,
    private val characterSink: (codePoint: Int) -> Unit = {},
    sensitivity: Float = 1f
) {
    private val pressedKeys = linkedSetOf<Int>()
    private var primaryPointerId: Int? = null
    private var lastMouseX = 0f
    private var lastMouseY = 0f
    private var primaryPointerStartX = 0f
    private var primaryPointerStartY = 0f
    private var primaryPointerMoved = false

    var sensitivity: Float = sensitivity.coerceIn(0.1f, 4f)
        set(value) { field = value.coerceIn(0.1f, 4f) }

    @Synchronized
    fun updateJoystick(horizontal: Float, vertical: Float) {
        val x = horizontal.coerceIn(-1f, 1f)
        val y = vertical.coerceIn(-1f, 1f)
        val threshold = 0.38f
        setKey(KeyEvent.KEYCODE_A, x < -threshold)
        setKey(KeyEvent.KEYCODE_D, x > threshold)
        setKey(KeyEvent.KEYCODE_W, y < -threshold)
        setKey(KeyEvent.KEYCODE_S, y > threshold)
    }

    @Synchronized
    fun setActionKey(keyCode: Int, pressed: Boolean) = setKey(keyCode, pressed)

    @Synchronized
    fun recordTouch(action: Int, x: Float, y: Float, pointerId: Int) {
        touchSink(action, x, y, pointerId)
    }

    @Synchronized
    fun onTouch(action: Int, x: Float, y: Float, pointerId: Int) {
        recordTouch(action, x, y, pointerId)
        when (action) {
            ACTION_DOWN, ACTION_POINTER_DOWN -> {
                if (primaryPointerId == null) {
                    primaryPointerId = pointerId
                    lastMouseX = x
                    lastMouseY = y
                    primaryPointerStartX = x
                    primaryPointerStartY = y
                    primaryPointerMoved = false
                }
            }
            ACTION_MOVE -> {
                if (primaryPointerId == pointerId) {
                    val dx = (x - lastMouseX) * sensitivity
                    val dy = (y - lastMouseY) * sensitivity
                    if (abs(x - primaryPointerStartX) > TAP_SLOP_PX ||
                        abs(y - primaryPointerStartY) > TAP_SLOP_PX) {
                        primaryPointerMoved = true
                    }
                    if (dx != 0f || dy != 0f) mouseMoveSink(dx, dy, x, y)
                    lastMouseX = x
                    lastMouseY = y
                }
            }
            ACTION_UP, ACTION_POINTER_UP -> {
                if (primaryPointerId == pointerId) {
                    val isTap = !primaryPointerMoved &&
                        abs(x - primaryPointerStartX) <= TAP_SLOP_PX &&
                        abs(y - primaryPointerStartY) <= TAP_SLOP_PX
                    if (isTap) {
                        mouseButtonSink(MOUSE_BUTTON_LEFT, MOUSE_ACTION_PRESS, x, y)
                        mouseButtonSink(MOUSE_BUTTON_LEFT, MOUSE_ACTION_RELEASE, x, y)
                    }
                    primaryPointerId = null
                    primaryPointerMoved = false
                }
            }
            ACTION_CANCEL -> {
                primaryPointerId = null
                primaryPointerMoved = false
            }
        }
    }

    /** Queue printable Unicode scalar values for chat, signs and text fields. */
    @Synchronized
    fun recordCharacter(codePoint: Int) {
        if (codePoint in 0x20..0x10FFFF && codePoint !in 0xD800..0xDFFF) {
            characterSink(codePoint)
        }
    }

    @Synchronized
    fun onScroll(horizontal: Float, vertical: Float) {
        scrollSink(horizontal, vertical)
    }

    @Synchronized
    fun releaseAll() {
        pressedKeys.toList().forEach {
            keySink(AndroidGlfwKeyCodeMapper.fromAndroid(it), KEY_ACTION_UP)
        }
        pressedKeys.clear()
        primaryPointerId = null
        primaryPointerMoved = false
    }

    private fun setKey(keyCode: Int, pressed: Boolean) {
        if (pressed) {
            if (pressedKeys.add(keyCode)) {
                keySink(AndroidGlfwKeyCodeMapper.fromAndroid(keyCode), KEY_ACTION_DOWN)
            }
        } else if (pressedKeys.remove(keyCode)) {
            keySink(AndroidGlfwKeyCodeMapper.fromAndroid(keyCode), KEY_ACTION_UP)
        }
    }

    companion object {
        const val KEY_ACTION_UP = 0
        const val KEY_ACTION_DOWN = 1
        const val MOUSE_BUTTON_LEFT = 0
        const val MOUSE_ACTION_RELEASE = 0
        const val MOUSE_ACTION_PRESS = 1
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MOVE = 2
        const val ACTION_CANCEL = 3
        const val ACTION_POINTER_DOWN = 5
        const val ACTION_POINTER_UP = 6
        private const val TAP_SLOP_PX = 8f
    }
}
