package com.nexor.launcher

import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AndroidElfVerifierTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun acceptsArm64SharedObjectHeader() {
        AndroidElfVerifier.requireArm64SharedLibrary(arm64Elf("libtest.so"))
    }

    @Test
    fun rejectsPlaceholderAndWrongArchitectureFiles() {
        val placeholder = File(temporaryFolder.root, "placeholder.so").apply {
            writeText("not an ELF library")
        }
        val x86 = arm64Elf("x86.so").apply {
            val bytes = readBytes()
            bytes[18] = 62
            bytes[19] = 0
            writeBytes(bytes)
        }

        assertTrue(runCatching { AndroidElfVerifier.requireArm64SharedLibrary(placeholder) }.isFailure)
        assertTrue(runCatching { AndroidElfVerifier.requireArm64SharedLibrary(x86) }.isFailure)
    }

    private fun arm64Elf(name: String): File {
        val file = File(temporaryFolder.root, name)
        val header = ByteArray(64)
        header[0] = 0x7f
        header[1] = 'E'.code.toByte()
        header[2] = 'L'.code.toByte()
        header[3] = 'F'.code.toByte()
        header[4] = 2
        header[5] = 1
        header[6] = 1
        header[16] = 3
        header[18] = 0xB7.toByte()
        header[19] = 0
        file.writeBytes(header)
        return file
    }
}
