package com.nexor.launcher

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidMinecraftBackendReadinessTest {
    @Test
    fun glfwBackendRemainsClosedUntilSeparateProcessHostExists() {
        val directory = createTempDir(prefix = "nexor-backend-test-")
        try {
            val report = AndroidMinecraftBackendRegistry.inspect(
                backend = MinecraftWindowingBackend.GLFW,
                nativeLibraryDirectory = directory,
                launcherNativeLibraryDirectory = directory
            )

            assertFalse(report.adapterImplemented)
            assertFalse(report.isReady)
            assertTrue(report.message.contains("ART"))
            assertTrue(report.message.contains("одну JVM"))
        } finally {
            directory.deleteRecursively()
        }
    }
}
