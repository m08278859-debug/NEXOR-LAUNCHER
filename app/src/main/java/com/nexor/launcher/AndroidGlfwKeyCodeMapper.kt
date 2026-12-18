package com.nexor.launcher

import android.view.KeyEvent

/**
 * Converts Android KeyEvent key codes to the stable GLFW key values expected
 * by an LWJGL 3 input bridge. Unknown Android keys map to GLFW_KEY_UNKNOWN.
 */
internal object AndroidGlfwKeyCodeMapper {
    const val GLFW_KEY_UNKNOWN = -1

    fun fromAndroid(androidKeyCode: Int): Int = when (androidKeyCode) {
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z ->
            GLFW_KEY_A + (androidKeyCode - KeyEvent.KEYCODE_A)

        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ->
            GLFW_KEY_0 + (androidKeyCode - KeyEvent.KEYCODE_0)

        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 ->
            GLFW_KEY_F1 + (androidKeyCode - KeyEvent.KEYCODE_F1)

        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 ->
            GLFW_KEY_KP_0 + (androidKeyCode - KeyEvent.KEYCODE_NUMPAD_0)

        KeyEvent.KEYCODE_SPACE -> GLFW_KEY_SPACE
        KeyEvent.KEYCODE_APOSTROPHE -> GLFW_KEY_APOSTROPHE
        KeyEvent.KEYCODE_COMMA -> GLFW_KEY_COMMA
        KeyEvent.KEYCODE_MINUS -> GLFW_KEY_MINUS
        KeyEvent.KEYCODE_PERIOD -> GLFW_KEY_PERIOD
        KeyEvent.KEYCODE_SLASH -> GLFW_KEY_SLASH
        KeyEvent.KEYCODE_SEMICOLON -> GLFW_KEY_SEMICOLON
        KeyEvent.KEYCODE_EQUALS -> GLFW_KEY_EQUAL
        KeyEvent.KEYCODE_LEFT_BRACKET -> GLFW_KEY_LEFT_BRACKET
        KeyEvent.KEYCODE_BACKSLASH -> GLFW_KEY_BACKSLASH
        KeyEvent.KEYCODE_RIGHT_BRACKET -> GLFW_KEY_RIGHT_BRACKET
        KeyEvent.KEYCODE_GRAVE -> GLFW_KEY_GRAVE_ACCENT

        KeyEvent.KEYCODE_ESCAPE -> GLFW_KEY_ESCAPE
        KeyEvent.KEYCODE_ENTER -> GLFW_KEY_ENTER
        KeyEvent.KEYCODE_TAB -> GLFW_KEY_TAB
        KeyEvent.KEYCODE_BACK -> GLFW_KEY_ESCAPE
        KeyEvent.KEYCODE_DEL -> GLFW_KEY_BACKSPACE
        KeyEvent.KEYCODE_INSERT -> GLFW_KEY_INSERT
        KeyEvent.KEYCODE_FORWARD_DEL -> GLFW_KEY_DELETE
        KeyEvent.KEYCODE_DPAD_RIGHT -> GLFW_KEY_RIGHT
        KeyEvent.KEYCODE_DPAD_LEFT -> GLFW_KEY_LEFT
        KeyEvent.KEYCODE_DPAD_DOWN -> GLFW_KEY_DOWN
        KeyEvent.KEYCODE_DPAD_UP -> GLFW_KEY_UP
        KeyEvent.KEYCODE_PAGE_UP -> GLFW_KEY_PAGE_UP
        KeyEvent.KEYCODE_PAGE_DOWN -> GLFW_KEY_PAGE_DOWN
        KeyEvent.KEYCODE_MOVE_HOME -> GLFW_KEY_HOME
        KeyEvent.KEYCODE_MOVE_END -> GLFW_KEY_END
        KeyEvent.KEYCODE_CAPS_LOCK -> GLFW_KEY_CAPS_LOCK
        KeyEvent.KEYCODE_SCROLL_LOCK -> GLFW_KEY_SCROLL_LOCK
        KeyEvent.KEYCODE_NUM_LOCK -> GLFW_KEY_NUM_LOCK
        KeyEvent.KEYCODE_SYSRQ -> GLFW_KEY_PRINT_SCREEN
        KeyEvent.KEYCODE_BREAK -> GLFW_KEY_PAUSE

        KeyEvent.KEYCODE_SHIFT_LEFT -> GLFW_KEY_LEFT_SHIFT
        KeyEvent.KEYCODE_SHIFT_RIGHT -> GLFW_KEY_RIGHT_SHIFT
        KeyEvent.KEYCODE_CTRL_LEFT -> GLFW_KEY_LEFT_CONTROL
        KeyEvent.KEYCODE_CTRL_RIGHT -> GLFW_KEY_RIGHT_CONTROL
        KeyEvent.KEYCODE_ALT_LEFT -> GLFW_KEY_LEFT_ALT
        KeyEvent.KEYCODE_ALT_RIGHT -> GLFW_KEY_RIGHT_ALT
        KeyEvent.KEYCODE_META_LEFT -> GLFW_KEY_LEFT_SUPER
        KeyEvent.KEYCODE_META_RIGHT -> GLFW_KEY_RIGHT_SUPER

        KeyEvent.KEYCODE_NUMPAD_DIVIDE -> GLFW_KEY_KP_DIVIDE
        KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> GLFW_KEY_KP_MULTIPLY
        KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> GLFW_KEY_KP_SUBTRACT
        KeyEvent.KEYCODE_NUMPAD_ADD -> GLFW_KEY_KP_ADD
        KeyEvent.KEYCODE_NUMPAD_DOT -> GLFW_KEY_KP_DECIMAL
        KeyEvent.KEYCODE_NUMPAD_ENTER -> GLFW_KEY_KP_ENTER
        KeyEvent.KEYCODE_NUMPAD_EQUALS -> GLFW_KEY_KP_EQUAL

        else -> GLFW_KEY_UNKNOWN
    }

    private const val GLFW_KEY_SPACE = 32
    private const val GLFW_KEY_APOSTROPHE = 39
    private const val GLFW_KEY_COMMA = 44
    private const val GLFW_KEY_MINUS = 45
    private const val GLFW_KEY_PERIOD = 46
    private const val GLFW_KEY_SLASH = 47
    private const val GLFW_KEY_0 = 48
    private const val GLFW_KEY_A = 65
    private const val GLFW_KEY_SEMICOLON = 59
    private const val GLFW_KEY_EQUAL = 61
    private const val GLFW_KEY_LEFT_BRACKET = 91
    private const val GLFW_KEY_BACKSLASH = 92
    private const val GLFW_KEY_RIGHT_BRACKET = 93
    private const val GLFW_KEY_GRAVE_ACCENT = 96
    private const val GLFW_KEY_ESCAPE = 256
    private const val GLFW_KEY_ENTER = 257
    private const val GLFW_KEY_TAB = 258
    private const val GLFW_KEY_BACKSPACE = 259
    private const val GLFW_KEY_INSERT = 260
    private const val GLFW_KEY_DELETE = 261
    private const val GLFW_KEY_RIGHT = 262
    private const val GLFW_KEY_LEFT = 263
    private const val GLFW_KEY_DOWN = 264
    private const val GLFW_KEY_UP = 265
    private const val GLFW_KEY_PAGE_UP = 266
    private const val GLFW_KEY_PAGE_DOWN = 267
    private const val GLFW_KEY_HOME = 268
    private const val GLFW_KEY_END = 269
    private const val GLFW_KEY_CAPS_LOCK = 280
    private const val GLFW_KEY_SCROLL_LOCK = 281
    private const val GLFW_KEY_NUM_LOCK = 282
    private const val GLFW_KEY_PRINT_SCREEN = 283
    private const val GLFW_KEY_PAUSE = 284
    private const val GLFW_KEY_F1 = 290
    private const val GLFW_KEY_LEFT_SHIFT = 340
    private const val GLFW_KEY_LEFT_CONTROL = 341
    private const val GLFW_KEY_LEFT_ALT = 342
    private const val GLFW_KEY_LEFT_SUPER = 343
    private const val GLFW_KEY_RIGHT_SHIFT = 344
    private const val GLFW_KEY_RIGHT_CONTROL = 345
    private const val GLFW_KEY_RIGHT_ALT = 346
    private const val GLFW_KEY_RIGHT_SUPER = 347
    private const val GLFW_KEY_KP_0 = 320
    private const val GLFW_KEY_KP_DECIMAL = 330
    private const val GLFW_KEY_KP_DIVIDE = 331
    private const val GLFW_KEY_KP_MULTIPLY = 332
    private const val GLFW_KEY_KP_SUBTRACT = 333
    private const val GLFW_KEY_KP_ADD = 334
    private const val GLFW_KEY_KP_ENTER = 335
    private const val GLFW_KEY_KP_EQUAL = 336
}
