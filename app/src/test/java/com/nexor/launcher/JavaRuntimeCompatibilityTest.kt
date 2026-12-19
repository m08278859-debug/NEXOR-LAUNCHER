package com.nexor.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JavaRuntimeCompatibilityTest {
    @Test
    fun acceptsCompleteArchiveWhenHttpContentLengthIsUnknown() {
        JavaRuntimeManager.validateArchiveTransferLength(-1L, 28_000_000L)
    }

    @Test
    fun rejectsEmptyOversizedAndTruncatedArchiveTransfers() {
        assertTrue(runCatching { JavaRuntimeManager.validateArchiveTransferLength(-1L, 0L) }.isFailure)
        assertTrue(runCatching { JavaRuntimeManager.validateArchiveTransferLength(-1L, 130L * 1024L * 1024L + 1L) }.isFailure)
        assertTrue(runCatching { JavaRuntimeManager.validateArchiveTransferLength(100L, 99L) }.isFailure)
        assertTrue(runCatching { JavaRuntimeManager.validateArchiveTransferLength(-2L, 99L) }.isFailure)
    }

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
    fun acceptsHotspotRuntimeWithoutCommandLineJavaWrapper() {
        val staging = java.nio.file.Files.createTempDirectory("nexor-runtime-test").toFile()
        try {
            val home = java.io.File(staging, "jdk-17")
            check(home.mkdirs())
            java.io.File(home, "release").writeText("JAVA_VERSION=\"17.0.21\"\\n")

            val vm = java.io.File(home, "lib/server/libjvm.so")
            check(vm.parentFile?.mkdirs() == true)
            val elf = ByteArray(20)
            elf[0] = 0x7f.toByte()
            elf[1] = 'E'.code.toByte()
            elf[2] = 'L'.code.toByte()
            elf[3] = 'F'.code.toByte()
            elf[4] = 2 // ELFCLASS64
            elf[5] = 1 // little-endian
            elf[6] = 1 // current ELF version
            elf[16] = 3 // ET_DYN shared library
            elf[18] = 183.toByte() // EM_AARCH64
            vm.writeBytes(elf)

            assertTrue(!java.io.File(home, "bin/java").exists())
            assertEquals(home, JavaRuntimeManager.findRuntimeHome(staging, 17))
        } finally {
            staging.deleteRecursively()
        }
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
