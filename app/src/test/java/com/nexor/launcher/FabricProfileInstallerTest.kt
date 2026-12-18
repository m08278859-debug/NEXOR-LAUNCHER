package com.nexor.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FabricProfileInstallerTest {
    @Test
    fun mergesFabricLaunchProfileWithVanillaMetadata() {
        val vanilla = JSONObject(
            """
            {
              "id":"1.20.1",
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{"name":"org.example:base-lib:1.0"}],
              "arguments":{
                "jvm":["-Xmx2G"],
                "game":["--version","\${version_name}"]
              },
              "downloads":{"client":{"url":"https://example.invalid/client.jar"}},
              "assetIndex":{"id":"1.20"}
            }
            """.trimIndent()
        )
        val fabric = JSONObject(
            """
            {
              "id":"fabric-loader-0.16.10-1.20.1",
              "inheritsFrom":"1.20.1",
              "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient",
              "libraries":[{"name":"net.fabricmc:fabric-loader:0.16.10","url":"https://maven.fabricmc.net/"}],
              "arguments":{
                "jvm":["-Dfabric.loader=true"],
                "game":["--launchTarget","fabricclient"]
              }
            }
            """.trimIndent()
        )

        val merged = VersionMetadataResolver.mergeLauncherProfile(vanilla, fabric)

        assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", merged.getString("mainClass"))
        assertEquals(17, merged.getJSONObject("javaVersion").getInt("majorVersion"))
        assertEquals("https://example.invalid/client.jar", merged.getJSONObject("downloads").getJSONObject("client").getString("url"))
        assertEquals("1.20", merged.getJSONObject("assetIndex").getString("id"))
        assertEquals(2, merged.getJSONArray("libraries").length())
        assertEquals(2, merged.getJSONObject("arguments").getJSONArray("jvm").length())
        assertEquals(4, merged.getJSONObject("arguments").getJSONArray("game").length())
    }

    @Test
    fun installedFabricProfileIsDiscoverableByVersion() {
        val game = java.io.File(System.getProperty("java.io.tmpdir"), "nexor-fabric-profile-test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val profileId = "fabric-loader-0.16.10-1.20.1"
            val directory = java.io.File(game, "versions/$profileId").apply { mkdirs() }
            java.io.File(directory, "$profileId.effective.json").writeText(
                """{"id":"$profileId","inheritsFrom":"1.20.1"}"""
            )

            assertEquals(
                profileId,
                FabricProfileInstaller.findInstalledProfile("1.20.1", game)
            )
            assertTrue(FabricProfileInstaller.findInstalledProfile("../invalid", game) == null)
        } finally {
            game.deleteRecursively()
        }
    }
}
 }{version_name}"]
              },
              "downloads":{"client":{"url":"https://example.invalid/client.jar"}},
              "assetIndex":{"id":"1.20"}
            }
            """.trimIndent()
        )
        val fabric = JSONObject(
            """
            {
              "id":"fabric-loader-0.16.10-1.20.1",
              "inheritsFrom":"1.20.1",
              "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient",
              "libraries":[{"name":"net.fabricmc:fabric-loader:0.16.10","url":"https://maven.fabricmc.net/"}],
              "arguments":{
                "jvm":["-Dfabric.loader=true"],
                "game":["--launchTarget","fabricclient"]
              }
            }
            """.trimIndent()
        )

        val merged = VersionMetadataResolver.mergeLauncherProfile(vanilla, fabric)

        assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", merged.getString("mainClass"))
        assertEquals(17, merged.getJSONObject("javaVersion").getInt("majorVersion"))
        assertEquals("https://example.invalid/client.jar", merged.getJSONObject("downloads").getJSONObject("client").getString("url"))
        assertEquals("1.20", merged.getJSONObject("assetIndex").getString("id"))
        assertEquals(2, merged.getJSONArray("libraries").length())
        assertEquals(2, merged.getJSONObject("arguments").getJSONArray("jvm").length())
        assertEquals(4, merged.getJSONObject("arguments").getJSONArray("game").length())
    }

    @Test
    fun installedFabricProfileIsDiscoverableByVersion() {
        val game = java.io.File(System.getProperty("java.io.tmpdir"), "nexor-fabric-profile-test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val profileId = "fabric-loader-0.16.10-1.20.1"
            val directory = java.io.File(game, "versions/$profileId").apply { mkdirs() }
            java.io.File(directory, "$profileId.effective.json").writeText(
                """{"id":"$profileId","inheritsFrom":"1.20.1"}"""
            )

            assertEquals(
                profileId,
                FabricProfileInstaller.findInstalledProfile("1.20.1", game)
            )
            assertTrue(FabricProfileInstaller.findInstalledProfile("../invalid", game) == null)
        } finally {
            game.deleteRecursively()
        }
    }
}
