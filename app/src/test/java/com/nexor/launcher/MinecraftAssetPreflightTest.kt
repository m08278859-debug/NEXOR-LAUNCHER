package com.nexor.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MinecraftAssetPreflightTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun reportsMissingAssetObjectsBeforeGameLaunch() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val assetHash = "0123456789abcdef0123456789abcdef01234567"
        val indexFile = File(game, "assets/indexes/1.20.json").apply {
            parentFile?.mkdirs()
            writeText(
                """
                {
                  "objects": {
                    "textures/test.png": {
                      "hash": "$assetHash",
                      "size": 12
                    }
                  }
                }
                """.trimIndent()
            )
        }
        check(indexFile.isFile)
        val metadata = JSONObject(
            """
            {
              "type":"release",
              "assets":"1.20",
              "assetIndex":{"id":"1.20"},
              "mainClass":"net.minecraft.client.main.Main",
              "arguments":{"jvm":["-Xmx1G"],"game":[]}
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("java")
        )

        assertEquals(1, plan.missingAssetObjects)
        assertFalse(plan.isMetadataComplete)
    }
}
