package com.nexor.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForgeNeoForgeInstallerTest {
    @Test
    fun selectsNewestForgeInstallerForExactMinecraftVersion() {
        val metadata = """
            <metadata><versioning><versions>
              <version>1.20.1-47.4.27</version>
              <version>1.20.1-47.4.29</version>
              <version>1.20.1-47.4.28</version>
              <version>1.20.2-48.1.0</version>
              <version>1.20.1-47.5.0-beta</version>
            </versions></versioning></metadata>
        """.trimIndent()

        val coordinate = ForgeNeoForgeInstaller.forgeCoordinate("1.20.1", metadata)

        assertEquals("net/minecraftforge/forge", coordinate.groupPath)
        assertEquals("forge", coordinate.artifact)
        assertEquals("1.20.1-47.4.29", coordinate.version)
        assertEquals(
            "https://maven.minecraftforge.net/net/minecraftforge/forge/1.20.1-47.4.29/forge-1.20.1-47.4.29-installer.jar",
            coordinate.url
        )
    }

    @Test
    fun selectsNeoForgeModernMavenForMinecraftOneTwentyFour() {
        val metadata = """
            <metadata><versioning><versions>
              <version>20.4.236</version>
              <version>20.4.237</version>
              <version>21.1.172</version>
            </versions></versioning></metadata>
        """.trimIndent()

        val coordinate = ForgeNeoForgeInstaller.neoForgeCoordinate(
            minecraftVersion = "1.20.4",
            modernMetadataXml = metadata,
            legacyMetadataXml = ""
        )

        assertEquals("net/neoforged/neoforge", coordinate.groupPath)
        assertEquals("neoforge", coordinate.artifact)
        assertEquals("20.4.237", coordinate.version)
        assertTrue(coordinate.url.startsWith("https://maven.neoforged.net/releases/"))
    }

    @Test
    fun selectsNeoForgeLegacyArtifactForMinecraftOneTwentyOne() {
        val legacy = """
            <metadata><versioning><versions>
              <version>1.20.1-47.1.105</version>
              <version>1.20.1-47.1.106</version>
            </versions></versioning></metadata>
        """.trimIndent()

        val coordinate = ForgeNeoForgeInstaller.neoForgeCoordinate(
            minecraftVersion = "1.20.1",
            modernMetadataXml = "",
            legacyMetadataXml = legacy
        )

        assertEquals("net/neoforged/forge", coordinate.groupPath)
        assertEquals("forge", coordinate.artifact)
        assertEquals("1.20.1-47.1.106", coordinate.version)
    }

    @Test
    fun mapsNeoForgeMinecraftVersionToMavenPrefix() {
        assertEquals("20.4.", ForgeNeoForgeInstaller.neoForgeVersionPrefix("1.20.4"))
        assertEquals("21.1.", ForgeNeoForgeInstaller.neoForgeVersionPrefix("1.21.1"))
        assertEquals("26.1.", ForgeNeoForgeInstaller.neoForgeVersionPrefix("26.1"))
    }

    @Test
    fun rejectsInvalidOrUnmatchedMavenVersions() {
        assertNull(ForgeNeoForgeInstaller.selectLatestVersion(
            "<metadata><versioning><versions><version>1.20.2-48.1.0</version></versions></versioning></metadata>",
            "1.20.1-"
        ))
        assertTrue(runCatching {
            ForgeNeoForgeInstaller.forgeCoordinate("../outside", "<metadata/>")
        }.isFailure)
        assertTrue(runCatching {
            ForgeNeoForgeInstaller.neoForgeVersionPrefix("1.20.1/../bad")
        }.isFailure)
    }
}
