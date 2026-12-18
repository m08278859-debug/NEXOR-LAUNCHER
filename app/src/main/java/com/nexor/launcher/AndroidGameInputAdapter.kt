package com.nexor.launcher

import android.view.KeyEvent

/**
 * Translates mobile movement/actions into key events and touch-look input
 * into mouse events. These enter NEXOR's bounded JNI input queue; a matching
 * LWJGL/GLFW/SDL adapter is still required to consume them for Minecraft.
 */
internal class AndroidGameInputAdapter(
    private val keySink: (keyCode: Int, action: Int) -> Unit,
    private val touchSink: (action: Int, x: Float, y: Float, pointerId: Int) -> Unit,
    private val mouseMoveSink: (deltaX: Float, deltaY: Float) -> Unit,
    private val mouseButtonSink: (button: Int, action: Int, x: Float, y: Float) -> Unit,
    private val scrollSink: (horizontal: Float, vertical: Float) -> Unit,
    sensitivity: Float = 1f
) {
    private val pressedKeys = linkedSetOf<Int>()
    private var primaryPointerId: Int? = null
    private var lastMouseX = 0f
    private var lastMouseY = 0f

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
                    mouseButtonSink(MOUSE_BUTTON_LEFT, KEY_ACTION_DOWN, x, y)
                }
            }
            ACTION_MOVE -> {
                if (primaryPointerId == pointerId) {
                    val dx = (x - lastMouseX) * sensitivity
                    val dy = (y - lastMouseY) * sensitivity
                    if (dx != 0f || dy != 0f) mouseMoveSink(dx, dy)
                    lastMouseX = x
                    lastMouseY = y
                }
            }
            ACTION_UP, ACTION_POINTER_UP, ACTION_CANCEL -> {
                if (primaryPointerId == pointerId || action == ACTION_CANCEL) {
                    mouseButtonSink(MOUSE_BUTTON_LEFT, KEY_ACTION_UP, x, y)
                    primaryPointerId = null
                }
            }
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
        if (primaryPointerId != null) {
            mouseButtonSink(MOUSE_BUTTON_LEFT, KEY_ACTION_UP, lastMouseX, lastMouseY)
        }
        primaryPointerId = null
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
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MOVE = 2
        const val ACTION_CANCEL = 3
        const val ACTION_POINTER_DOWN = 5
        const val ACTION_POINTER_UP = 6
    }
}
