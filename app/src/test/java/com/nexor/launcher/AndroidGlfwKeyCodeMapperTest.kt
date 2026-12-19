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

    @Test
    fun touchLookMovesPointerWithoutSynthesizingMouseClick() {
        val clicks = mutableListOf<Int>()
        val deltas = mutableListOf<Pair<Float, Float>>()
        val cursorPositions = mutableListOf<Pair<Float, Float>>()
        val adapter = AndroidGameInputAdapter(
            keySink = { _, _ -> },
            touchSink = { _, _, _, _ -> },
            mouseMoveSink = { dx, dy, x, y ->
                deltas += dx to dy
                cursorPositions += x to y
            },
            mouseButtonSink = { _, action, _, _ -> clicks += action },
            scrollSink = { _, _ -> }
        )

        adapter.onTouch(AndroidGameInputAdapter.ACTION_DOWN, 10f, 20f, 4)
        adapter.onTouch(AndroidGameInputAdapter.ACTION_MOVE, 14f, 24f, 4)
        adapter.onTouch(AndroidGameInputAdapter.ACTION_MOVE, 19f, 29f, 4)
        adapter.onTouch(AndroidGameInputAdapter.ACTION_UP, 19f, 29f, 4)

        assertEquals(listOf(4f to 4f, 5f to 5f), deltas)
        assertEquals(listOf(14f to 24f, 19f to 29f), cursorPositions)
        assertEquals(emptyList<Int>(), clicks)
    }

    @Test
    fun shortTapProducesOneGlfwMouseClick() {
        val clicks = mutableListOf<Pair<Int, Int>>()
        val positions = mutableListOf<Pair<Float, Float>>()
        val adapter = AndroidGameInputAdapter(
            keySink = { _, _ -> },
            touchSink = { _, _, _, _ -> },
            mouseMoveSink = { _, _, _, _ -> },
            mouseButtonSink = { button, action, x, y ->
                clicks += button to action
                positions += x to y
            },
            scrollSink = { _, _ -> }
        )

        adapter.onTouch(AndroidGameInputAdapter.ACTION_DOWN, 40f, 50f, 7)
        adapter.onTouch(AndroidGameInputAdapter.ACTION_UP, 42f, 51f, 7)

        assertEquals(
            listOf(
                AndroidGameInputAdapter.MOUSE_BUTTON_LEFT to AndroidGameInputAdapter.MOUSE_ACTION_PRESS,
                AndroidGameInputAdapter.MOUSE_BUTTON_LEFT to AndroidGameInputAdapter.MOUSE_ACTION_RELEASE
            ),
            clicks
        )
        assertEquals(listOf(42f to 51f, 42f to 51f), positions)
    }

    @Test
    fun cancelDoesNotCreateClickOrLeavePointerCaptured() {
        val clicks = mutableListOf<Int>()
        val adapter = AndroidGameInputAdapter(
            keySink = { _, _ -> },
            touchSink = { _, _, _, _ -> },
            mouseMoveSink = { _, _, _, _ -> },
            mouseButtonSink = { _, action, _, _ -> clicks += action },
            scrollSink = { _, _ -> }
        )

        adapter.onTouch(AndroidGameInputAdapter.ACTION_DOWN, 1f, 2f, 1)
        adapter.onTouch(AndroidGameInputAdapter.ACTION_CANCEL, 0f, 0f, -1)
        adapter.onTouch(AndroidGameInputAdapter.ACTION_DOWN, 3f, 4f, 2)
        adapter.onTouch(AndroidGameInputAdapter.ACTION_UP, 3f, 4f, 2)

        assertEquals(
            listOf(
                AndroidGameInputAdapter.MOUSE_ACTION_PRESS,
                AndroidGameInputAdapter.MOUSE_ACTION_RELEASE
            ),
            clicks
        )
    }
    @Test
    fun printableUnicodeCharactersAreQueuedButControlsAndInvalidScalarsAreIgnored() {
        val characters = mutableListOf<Int>()
        val adapter = AndroidGameInputAdapter(
            keySink = { _, _ -> },
            touchSink = { _, _, _, _ -> },
            mouseMoveSink = { _, _, _, _ -> },
            mouseButtonSink = { _, _, _, _ -> },
            scrollSink = { _, _ -> },
            characterSink = { codePoint -> characters += codePoint }
        )

        adapter.recordCharacter('A'.code)
        adapter.recordCharacter('я'.code)
        adapter.recordCharacter(0x1F680)
        adapter.recordCharacter(0x08)
        adapter.recordCharacter(0xD800)
        adapter.recordCharacter(0x110000)

        assertEquals(listOf('A'.code, 'я'.code, 0x1F680), characters)
    }

}
