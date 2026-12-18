package com.nexor.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MinecraftLaunchPlanPreflightTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun missingOrdinaryLibraryIsNotReportedAsAnIntentionalPlatformSkip() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "type":"release",
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{
                "name":"org.example:required-lib:1.0",
                "downloads":{"artifact":{"path":"org/example/required-lib/1.0/required-lib-1.0.jar"}}
              }],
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

        assertEquals(listOf("org.example:required-lib:1.0"), plan.missingLibraries)
        assertEquals(0, plan.skippedLibraries)
        assertFalse(plan.isMetadataComplete)
    }

    @Test
    fun resolvesLoggingPathAndVersionTypeFromInstalledMetadata() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val loggingFile = File(game, "assets/log_configs/client.xml").apply {
            parentFile?.mkdirs()
            writeText("<configuration/>")
        }
        val metadata = JSONObject(
            """
            {
              "type":"release",
              "mainClass":"net.minecraft.client.main.Main",
              "logging":{
                "client":{
                  "argument":"-Dlog4j.configurationFile=${'$'}{path}",
                  "file":{"id":"client.xml"}
                }
              },
              "arguments":{
                "jvm":[{"rules":[{"action":"allow"}],"value":"-Dlog4j.configurationFile=${'$'}{path}"}],
                "game":["--versionType","${'$'}{version_type}"]
              }
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("java")
        )

        assertTrue(plan.jvmArguments.contains("-Dlog4j.configurationFile=${loggingFile.absolutePath}"))
        assertEquals(listOf("--versionType", "release"), plan.gameArguments)
        assertTrue(plan.isMetadataComplete)
    }
}
