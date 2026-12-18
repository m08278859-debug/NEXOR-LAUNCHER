package com.nexor.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModsStoreProfileIsolationTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun identicalModNamesRemainIsolatedAcrossGameVersionsAndLoaders() {
        val gameDirectory = temporaryFolder.newFolder("minecraft")
        val bytes = minimalModJar()

        val fabric = ModsStore.importJar(
            ByteArrayInputStream(bytes),
            gameDirectory,
            "1.20.1",
            "fabric",
            "sample-mod.jar"
        )
        val quilt = ModsStore.importJar(
            ByteArrayInputStream(bytes),
            gameDirectory,
            "1.21.1",
            "quilt",
            "sample-mod.jar"
        )

        assertNotEquals(fabric.file.canonicalPath, quilt.file.canonicalPath)
        assertEquals(
            File(gameDirectory, "profiles/1.20.1/fabric/mods").canonicalPath,
            fabric.file.parentFile.canonicalPath
        )
        assertEquals(
            File(gameDirectory, "profiles/1.21.1/quilt/mods").canonicalPath,
            quilt.file.parentFile.canonicalPath
        )
        assertTrue(fabric.enabled)
        assertTrue(quilt.enabled)
        assertEquals(1, ModsStore.list(gameDirectory, "1.20.1", "fabric").size)
        assertEquals(1, ModsStore.list(gameDirectory, "1.21.1", "quilt").size)
        assertTrue(ModsStore.list(gameDirectory, "1.20.1", "quilt").isEmpty())
    }

    private fun minimalModJar(): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("fabric.mod.json"))
            zip.write("{\"id\":\"sample_mod\"}".toByteArray())
            zip.closeEntry()
        }
        return output.toByteArray()
    }
}
