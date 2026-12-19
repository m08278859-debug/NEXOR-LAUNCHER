package com.nexor.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class InstalledMinecraftVersionsTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun onlyCompleteVersionsWithMatchingEffectiveMetadataAreListed() {
        val gameDirectory = temporaryFolder.newFolder("minecraft")
        val versions = File(gameDirectory, "versions")
        File(versions, "1.20.1").mkdirs()
        File(versions, "1.21.1").mkdirs()
        File(versions, "broken").mkdirs()
        File(versions, "incomplete").mkdirs()

        File(versions, "1.20.1/1.20.1.effective.json")
            .writeText("""{"id":"1.20.1"}""")
        File(versions, "1.21.1/1.21.1.effective.json")
            .writeText("""{"id":"1.21.1"}""")
        File(versions, "broken/broken.effective.json")
            .writeText("""{"id":"some-other-id"}""")

        assertEquals(listOf("1.21.1", "1.20.1"), InstalledMinecraftVersions.list(gameDirectory))
    }

    @Test
    fun missingVersionsDirectoryReturnsEmptyList() {
        val gameDirectory = temporaryFolder.newFolder("empty-minecraft")
        assertTrue(InstalledMinecraftVersions.list(gameDirectory).isEmpty())
    }
}
