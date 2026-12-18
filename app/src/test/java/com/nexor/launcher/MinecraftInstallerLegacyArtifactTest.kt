package com.nexor.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MinecraftInstallerLegacyArtifactTest {
    private val installer = MinecraftInstaller()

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
