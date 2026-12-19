package com.nexor.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MinecraftInstallerLegacyArtifactTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()
    private val installer = MinecraftInstaller()

    @Test
    fun routesPre16VirtualAssetsToLegacyFolderInsteadOfIndexNamedFolder() {
        val game = temporaryFolder.newFolder("legacy-assets")
        val targets = installer.assetAliasTargets(
            gameDirectory = game,
            assetIndexId = "pre-1.6",
            assetIndexMetadata = JSONObject(
                """{"virtual":true,"objects":{}}"""
            ),
            objectKey = "icons/icon_16x16.png"
        )

        assertEquals(
            listOf(
                java.io.File(
                    game,
                    "assets/virtual/legacy/icons/icon_16x16.png"
                ).canonicalFile
            ),
            targets
        )
        assertFalse(targets.single().path.contains("pre-1.6"))
    }

    @Test
    fun routesTheSixteenLegacyAssetIndexToTheSameVirtualDirectory() {
        val game = temporaryFolder.newFolder("legacy-index-game")
        val targets = installer.assetAliasTargets(
            gameDirectory = game,
            assetIndexId = "legacy",
            assetIndexMetadata = JSONObject(
                """{"virtual":true,"objects":{}}"""
            ),
            objectKey = "icons/icon_16x16.png"
        )

        assertEquals(
            listOf(
                java.io.File(
                    game,
                    "assets/virtual/legacy/icons/icon_16x16.png"
                ).canonicalFile
            ),
            targets
        )
    }

    @Test
    fun routesMapToResourcesAssetsToSharedResourcesFolder() {
        val game = temporaryFolder.newFolder("mapped-assets")
        val targets = installer.assetAliasTargets(
            gameDirectory = game,
            assetIndexId = "legacy",
            assetIndexMetadata = JSONObject(
                """{"map_to_resources":true,"objects":{}}"""
            ),
            objectKey = "sounds/test.ogg"
        )

        assertEquals(
            listOf(java.io.File(game, "resources/sounds/test.ogg").canonicalFile),
            targets
        )
    }

    @Test
    fun resolvesExplicitLegacyArchiveExtension() {
        val artifact = installer.legacyArtifact(
            JSONObject(
                """
                {
                  "name":"org.example:demo:1.2@zip",
                  "url":"https://repo.example/maven/"
                }
                """.trimIndent()
            )
        )

        assertEquals(
            LibraryArtifact(
                url = "https://repo.example/maven/org/example/demo/1.2/demo-1.2.zip",
                path = "org/example/demo/1.2/demo-1.2.zip",
                sha1 = null
            ),
            artifact
        )
    }

    @Test
    fun resolvesOrdinaryLegacyMavenJarWithoutAClassifier() {
        val artifact = installer.legacyArtifact(
            JSONObject(
                """
                {
                  "name":"org.lwjgl.lwjgl:lwjgl:2.9.4",
                  "url":"https://libraries.minecraft.net/"
                }
                """.trimIndent()
            )
        )

        assertEquals(
            "org/lwjgl/lwjgl/lwjgl/2.9.4/lwjgl-2.9.4.jar",
            artifact?.path
        )
        assertEquals(
            "https://libraries.minecraft.net/org/lwjgl/lwjgl/lwjgl/2.9.4/lwjgl-2.9.4.jar",
            artifact?.url
        )
    }

    @Test
    fun preservesLegacyClassifierAndJarExtension() {
        val artifact = installer.legacyArtifact(
            JSONObject(
                """
                {
                  "name":"org.example:demo:1.2:all@jar",
                  "url":"https://repo.example/"
                }
                """.trimIndent()
            )
        )

        assertEquals("org/example/demo/1.2/demo-1.2-all.jar", artifact?.path)
    }

    @Test
    fun skipsDesktopNativeClassifiersAndUnsafeCoordinates() {
        val nativeArtifact = installer.legacyArtifact(
            JSONObject("""{"name":"org.example:demo:1.2:natives-windows"}""")
        )
        val windowsNativeArtifact = installer.legacyArtifact(
            JSONObject("""{"name":"org.lwjgl.lwjgl:lwjgl-platform:2.9.1:windows-natives"}""")
        )
        val traversalArtifact = installer.legacyArtifact(
            JSONObject("""{"name":"org.example..evil:demo:1.2"}""")
        )

        assertNull(nativeArtifact)
        assertNull(windowsNativeArtifact)
        assertNull(traversalArtifact)
    }
}
