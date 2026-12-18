package com.nexor.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JavaRuntimeCompatibilityTest {
    @Test
    fun mapsLegacyAndModernMinecraftRequirementsToAndroidRuntimes() {
        assertEquals(8, JavaRuntimeManager.runtimeMajorFor(5))
        assertEquals(8, JavaRuntimeManager.runtimeMajorFor(6))
        assertEquals(8, JavaRuntimeManager.runtimeMajorFor(8))
        assertEquals(17, JavaRuntimeManager.runtimeMajorFor(16))
        assertEquals(17, JavaRuntimeManager.runtimeMajorFor(17))
        assertEquals(21, JavaRuntimeManager.runtimeMajorFor(18))
        assertEquals(21, JavaRuntimeManager.runtimeMajorFor(20))
        assertEquals(21, JavaRuntimeManager.runtimeMajorFor(21))
        assertEquals(25, JavaRuntimeManager.runtimeMajorFor(22))
        assertEquals(25, JavaRuntimeManager.runtimeMajorFor(24))
        assertEquals(25, JavaRuntimeManager.runtimeMajorFor(25))
        assertNull(JavaRuntimeManager.runtimeMajorFor(26))
    }

    @Test
    fun parsesLegacyOneDotEightAndModernJavaReleaseFiles() {
        assertEquals(
            8,
            JavaRuntimeManager.javaMajorFromRelease(
                "JAVA_VERSION=\"1.8.0_452\"\nIMPLEMENTOR=\"OpenJDK\""
            )
        )
        assertEquals(
            17,
            JavaRuntimeManager.javaMajorFromRelease("JAVA_VERSION=\"17.0.21\"")
        )
        assertEquals(
            21,
            JavaRuntimeManager.javaMajorFromRelease("JAVA_VERSION=\"21.0.12.8\"")
        )
        assertEquals(
            25,
            JavaRuntimeManager.javaMajorFromRelease("JAVA_VERSION=\"25.0.1\"")
        )
        assertNull(JavaRuntimeManager.javaMajorFromRelease("IMPLEMENTOR=\"OpenJDK\""))
    }

    @Test
    fun resolvesModernAndLegacyAndroidHotspotLayouts() {
        val modern = java.io.File.createTempFile("runtime-modern", "dir")
        modern.delete()
        modern.mkdirs()
        try {
            val modernVm = java.io.File(modern, "lib/server/libjvm.so")
            modernVm.parentFile?.mkdirs()
            modernVm.writeBytes(byteArrayOf(1))
            assertEquals(modernVm, JavaRuntimeManager.hotspotLibrary(modern))
        } finally {
            modern.deleteRecursively()
        }

        val legacy = java.io.File.createTempFile("runtime-legacy", "dir")
        legacy.delete()
        legacy.mkdirs()
        try {
            val legacyVm = java.io.File(legacy, "lib/aarch64/server/libjvm.so")
            legacyVm.parentFile?.mkdirs()
            legacyVm.writeBytes(byteArrayOf(1))
            assertEquals(legacyVm, JavaRuntimeManager.hotspotLibrary(legacy))
            assertTrue(JavaRuntimeManager.nativeLibraryDirectories(legacy).contains(legacyVm.parentFile))
        } finally {
            legacy.deleteRecursively()
        }
    }

    @Test
    fun exposesOnlyRuntimesWithPinnedArm64Archives() {
        assertEquals(listOf(8, 17, 21, 25), JavaRuntimeManager.supportedMajors())
        assertEquals(17, JavaRuntimeManager.runtimeMajorFor(16))
    }
}
