package com.nexor.launcher

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidGlfwKeyCodeMapperTest {
    @Test
    fun mapsMovementAndActionKeysToGlfwAsciiValues() {
        assertEquals(87, AndroidGlfwKeyCodeMapper.fromAndroid(KeyEvent.KEYCODE_W))
        assertEquals(65, AndroidGlfwKeyCodeMapper.fromAndroid(KeyEvent.KEYCODE_A))
        assertEquals(83, AndroidGlfwKeyCodeMapper.fromAndroid(KeyEvent.KEYCODE_S))
        assertEquals(68, AndroidGlfwKeyCodeMapper.fromAndroid(KeyEvent.KEYCODE_D))
        assertEquals(32, AndroidGlfwKeyCodeMapper.fromAndroid(KeyEvent.KEYCODE_SPACE))
    }

    @Test
    fun mapsFunctionAndNavigationKeysToGlfwValues() {
        assertEquals(290, AndroidGlfwKeyCodeMapper.fromAndroid(KeyEvent.KEYCODE_F1))
        assertEquals(301, AndroidGlfwKeyCodeMapper.fromAndroid(KeyEvent.KEYCODE_F12))
        assertEquals(262, AndroidGlfwKeyCodeMapper.fromAndroid(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(263, AndroidGlfwKeyCodeMapper.fromAndroid(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(256, AndroidGlfwKeyCodeMapper.fromAndroid(KeyEvent.KEYCODE_ESCAPE))
    }

    @Test
    fun mapsUnknownAndroidKeysToGlfwUnknown() {
        assertEquals(
            AndroidGlfwKeyCodeMapper.GLFW_KEY_UNKNOWN,
            AndroidGlfwKeyCodeMapper.fromAndroid(KeyEvent.KEYCODE_UNKNOWN)
        )
    }
}
