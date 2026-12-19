package com.nexor.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class MinecraftWindowingBackendDetectorTest {
    @Test
    fun detectsLegacyLwjgl2Coordinates() {
        val metadata = JSONObject(
            """{"libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.4"},{"name":"org.lwjgl.lwjgl:lwjgl-platform:2.9.4:windows-natives"}]}"""
        )
        assertEquals(
            MinecraftWindowingBackend.LEGACY_LWJGL2,
            MinecraftWindowingBackendDetector.detect(metadata)
        )
    }

    @Test
    fun detectsGlfwGeneration() {
        val metadata = JSONObject(
            """{"libraries":[{"name":"org.lwjgl:lwjgl:3.3.3"},{"name":"org.lwjgl:lwjgl-glfw:3.3.3"}]}"""
        )
        assertEquals(
            MinecraftWindowingBackend.GLFW,
            MinecraftWindowingBackendDetector.detect(metadata)
        )
    }

    @Test
    fun detectsSdl3GenerationAndPrefersItIfBothAreListed() {
        val metadata = JSONObject(
            """{"libraries":[{"name":"org.lwjgl:lwjgl-glfw:3.4.3"},{"name":"org.lwjgl:lwjgl-sdl:3.4.3"}]}"""
        )
        assertEquals(
            MinecraftWindowingBackend.SDL3,
            MinecraftWindowingBackendDetector.detect(metadata)
        )
    }

    @Test
    fun reportsUnknownWhenMetadataHasNoWindowingLibrary() {
        assertEquals(
            MinecraftWindowingBackend.UNKNOWN,
            MinecraftWindowingBackendDetector.detect(JSONObject("""{"libraries":[]}"""))
        )
        assertEquals(
            MinecraftWindowingBackend.UNKNOWN,
            MinecraftWindowingBackendDetector.detect(JSONObject("{}"))
        )
    }
}
