package com.nexor.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MinecraftLaunchBackendTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun glfwBackendIsRegisteredButRequiresAllAndroidNativeLibraries() {
        val report = AndroidMinecraftBackendRegistry.inspect(
            MinecraftWindowingBackend.GLFW,
            temporaryFolder.newFolder("native-glfw")
        )

        assertFalse(report.adapterImplemented)
        assertFalse(report.isReady)
        assertTrue(report.missingLibraries.contains("liblwjgl.so"))
        assertTrue(report.message.contains("ART"))
        assertTrue(report.message.contains("одну JVM"))
    }

    @Test
    fun sdl3BackendRemainsBlockedUntilSdlAndroidGlueIsIntegrated() {
        val report = AndroidMinecraftBackendRegistry.inspect(
            MinecraftWindowingBackend.SDL3,
            temporaryFolder.newFolder("native-sdl3")
        )

        assertFalse(report.adapterImplemented)
        assertFalse(report.isReady)
        assertTrue(report.message.contains("SDL3"))
    }

    @Test
    fun legacyLwjgl2BackendRemainsBlockedWithoutAnAndroidAdapter() {
        val report = AndroidMinecraftBackendRegistry.inspect(
            MinecraftWindowingBackend.LEGACY_LWJGL2,
            temporaryFolder.newFolder("native-lwjgl2")
        )

        assertFalse(report.adapterImplemented)
        assertFalse(report.isReady)
        assertTrue(report.missingLibraries.isNotEmpty())
        assertTrue(report.message.contains("LWJGL 2"))
        val error = runCatching {
            AndroidMinecraftBackendRegistry.requireReady(report)
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
    }

    @Test
    fun unknownBackendCannotPassReadinessCheck() {
        val report = AndroidMinecraftBackendRegistry.inspect(
            MinecraftWindowingBackend.UNKNOWN,
            temporaryFolder.newFolder("native-unknown")
        )

        assertFalse(report.isReady)
        val error = runCatching {
            AndroidMinecraftBackendRegistry.requireReady(report)
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
    }
}
