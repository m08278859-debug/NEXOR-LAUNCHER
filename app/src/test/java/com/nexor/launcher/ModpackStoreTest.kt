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

class ModpackStoreTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun namedModpacksKeepTheirOwnModDirectories() {
        val gameDirectory = temporaryFolder.newFolder("minecraft")
        val first = ModpackStore.create(gameDirectory, "Моя сборка", "1.20.1", "fabric")
        val second = ModpackStore.create(gameDirectory, "Тестовая сборка", "1.20.1", "forge")

        assertNotEquals(first.id, second.id)
        assertEquals(2, ModpackStore.list(gameDirectory).size)
        assertNotEquals(
            ModpackStore.modsDirectory(gameDirectory, first.id).canonicalPath,
            ModpackStore.modsDirectory(gameDirectory, second.id).canonicalPath
        )
        assertEquals(
            File(gameDirectory, "modpacks/${first.id}").canonicalPath,
            ModpackStore.instanceDirectory(gameDirectory, first.id).canonicalPath
        )
        assertNotEquals(
            ModpackStore.instanceDirectory(gameDirectory, first.id).canonicalPath,
            ModpackStore.instanceDirectory(gameDirectory, second.id).canonicalPath
        )

        val imported = ModsStore.importJar(
            ByteArrayInputStream(minimalModJar()),
            gameDirectory,
            first.minecraftVersion,
            first.loader,
            "custom-mod.jar",
            first.id
        )

        assertEquals(1, ModsStore.list(gameDirectory, first.minecraftVersion, first.loader, first.id).size)
        assertTrue(ModsStore.list(gameDirectory, second.minecraftVersion, second.loader, second.id).isEmpty())
        ModsStore.remove(imported)
        assertTrue(ModsStore.list(gameDirectory, first.minecraftVersion, first.loader, first.id).isEmpty())
    }

    @Test
    fun invalidModpackDataIsRejected() {
        val gameDirectory = temporaryFolder.newFolder("minecraft")
        try {
            ModpackStore.create(gameDirectory, "../outside", "1.20.1", "fabric")
            throw AssertionError("Invalid name should be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
        try {
            ModpackStore.create(gameDirectory, "Pack", "1.20.1", "optifine")
            throw AssertionError("Unsupported loader should be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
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
