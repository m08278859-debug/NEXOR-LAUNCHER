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
        assertEquals(21, JavaRuntimeManager.runtimeMajorFor(21))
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
    fun exposesOnlyRuntimesWithPinnedArm64Archives() {
        assertEquals(listOf(8, 17, 21, 25), JavaRuntimeManager.supportedMajors())
        assertTrue(JavaRuntimeManager.runtimeMajorFor(16) in JavaRuntimeManager.supportedMajors())
    }
}
