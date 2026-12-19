package com.nexor.launcher

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidMinecraftBackendReadinessTest {
    @Test
    fun glfwBackendHasExternalProcessHostButStillNeedsNativeLibraries() {
        val directory = createTempDir(prefix = "nexor-backend-test-")
        try {
            val report = AndroidMinecraftBackendRegistry.inspect(
                backend = MinecraftWindowingBackend.GLFW,
                nativeLibraryDirectory = directory,
                launcherNativeLibraryDirectory = directory
            )

            assertTrue(report.adapterImplemented)
            assertFalse(report.isReady)
            assertTrue(report.missingLibraries.contains("liblwjgl.so"))
            assertTrue(report.message.contains("отдельной HotSpot JVM"))
        } finally {
            directory.deleteRecursively()
        }
    }
}
