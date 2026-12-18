package com.nexor.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModsStoreTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun importsListsTogglesAndRemovesJarInSelectedProfile() {
        val gameDirectory = temporaryFolder.newFolder("minecraft")
        val imported = ModsStore.importJar(
            ByteArrayInputStream(validJar()),
            gameDirectory,
            "1.20.1",
            "fabric",
            "example-mod.jar"
        )

        assertTrue(imported.enabled)
        assertTrue(imported.file.isFile)
        assertEquals(
            File(gameDirectory, "profiles/1.20.1/fabric/mods").canonicalFile,
            imported.file.parentFile.canonicalFile
        )
        assertEquals(1, ModsStore.list(gameDirectory, "1.20.1", "fabric").size)
        assertTrue(ModsStore.list(gameDirectory, "1.20.1", "forge").isEmpty())

        val disabled = ModsStore.setEnabled(imported, false)
        assertFalse(disabled.enabled)
        assertTrue(disabled.file.name.endsWith(".jar.disabled"))
        assertFalse(ModsStore.list(gameDirectory, "1.20.1", "fabric").single().enabled)

        val enabled = ModsStore.setEnabled(disabled, true)
        assertTrue(enabled.enabled)
        assertTrue(enabled.file.name.endsWith(".jar"))
        ModsStore.remove(enabled)
        assertTrue(ModsStore.list(gameDirectory, "1.20.1", "fabric").isEmpty())
    }

    @Test
    fun rejectsNonJarAndMalformedArchive() {
        val gameDirectory = temporaryFolder.newFolder("minecraft")

        val wrongExtension = runCatching {
            ModsStore.importJar(
                ByteArrayInputStream(validJar()),
                gameDirectory,
                "1.20.1",
                "fabric",
                "not-a-mod.zip"
            )
        }.exceptionOrNull()
        assertTrue(wrongExtension is IllegalArgumentException)

        val malformed = runCatching {
            ModsStore.importJar(
                ByteArrayInputStream("not a zip file".toByteArray()),
                gameDirectory,
                "1.20.1",
                "fabric",
                "broken.jar"
            )
        }.exceptionOrNull()
        assertTrue(malformed is IllegalArgumentException)
        assertTrue(ModsStore.list(gameDirectory, "1.20.1", "fabric").isEmpty())
    }

    @Test
    fun rejectsInvalidLoaderAndPathSegments() {
        val gameDirectory = temporaryFolder.newFolder("minecraft")
        assertTrue(runCatching {
            ModsStore.modsDirectory(gameDirectory, "../outside", "fabric")
        }.isFailure)
        assertTrue(runCatching {
            ModsStore.modsDirectory(gameDirectory, "1.20.1", "unknown")
        }.isFailure)
    }

    private fun validJar(): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("fabric.mod.json"))
            zip.write("{\"id\":\"example_mod\"}".toByteArray())
            zip.closeEntry()
        }
        return output.toByteArray()
    }
}
