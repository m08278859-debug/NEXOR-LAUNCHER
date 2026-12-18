package com.nexor.launcher

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MinecraftLaunchPlanBuilderTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun rulesWithoutConditionsAllowLibrary() {
        assertTrue(MojangRuleEvaluator.isAllowed(null))
    }

    @Test
    fun lastMatchingMojangRuleWins() {
        val rules = JSONArray(
            """
            [
              {"action":"allow","os":{"name":"linux","arch":"(aarch64|arm64)"}},
              {"action":"disallow","os":{"name":"windows"}}
            ]
            """.trimIndent()
        )
        assertTrue(MojangRuleEvaluator.isAllowed(rules))

        val denied = JSONArray(
            """
            [
              {"action":"allow"},
              {"action":"disallow","os":{"name":"linux","arch":"(aarch64|arm64)"}}
            ]
            """.trimIndent()
        )
        assertFalse(MojangRuleEvaluator.isAllowed(denied))
    }

    @Test
    fun buildsClasspathAndExpandsKnownPlaceholders() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.20.1"
        val clientJar = createClientJar(game, versionId)
        val library = File(
            game,
            "libraries/org/example/demo/1.0/demo-1.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("library")
        }
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{
                "name":"org.example:demo:1.0",
                "downloads":{"artifact":{"path":"org/example/demo/1.0/demo-1.0.jar"}},
                "rules":[{"action":"allow","os":{"name":"linux","arch":"(aarch64|arm64)"}}]
              }],
              "arguments":{
                "jvm":["-Xmx2G","-Dclasspath=${'$'}{classpath}"],
                "game":["--username","${'$'}{auth_player_name}","--version","${'$'}{version_name}","--gameDir","${'$'}{game_directory}"]
              }
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("java"),
            playerName = "NexorTester"
        )

        assertEquals(17, plan.javaMajor)
        assertEquals("net.minecraft.client.main.Main", plan.mainClass)
        assertTrue(plan.classpath.any { it.canonicalFile == library.canonicalFile })
        assertTrue(plan.classpath.any { it.canonicalFile == clientJar.canonicalFile })
        assertTrue(plan.gameArguments.containsAll(listOf("NexorTester", versionId, game.canonicalPath)))
        assertTrue(plan.jvmArguments.any {
            it.contains(plan.classpath.joinToString(File.pathSeparator) { file -> file.absolutePath })
        })
        assertTrue(plan.isMetadataComplete)
    }

    @Test
    fun expandsEveryAccountFieldToExplicitOfflineSentinels() {
        val game = temporaryFolder.newFolder("offline-game")
        val versionId = "1.20.1"
        createClientJar(game, versionId)
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "arguments":{
                "jvm":["-Xmx1G"],
                "game":[
                  "--username","${'$'}{auth_player_name}",
                  "--uuid","${'$'}{auth_uuid}",
                  "--accessToken","${'$'}{auth_access_token}",
                  "--session","${'$'}{auth_session}",
                  "--clientId","${'$'}{clientid}",
                  "--xuid","${'$'}{auth_xuid}",
                  "--userType","${'$'}{user_type}",
                  "--userProperties","${'$'}{user_properties}"
                ]
              }
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("offline-java"),
            playerName = "NexorTester"
        )

        assertEquals(
            listOf(
                "--username", "NexorTester",
                "--uuid", OfflinePlayerProfile.uuidWithoutDashes("NexorTester"),
                "--accessToken", "0",
                "--session", "0",
                "--clientId", "0",
                "--xuid", "0",
                "--userType", "legacy",
                "--userProperties", "{}"
            ),
            plan.gameArguments
        )
        assertTrue(plan.unresolvedPlaceholders.isEmpty())
        assertTrue(plan.isMetadataComplete)
    }

    @Test
    fun offlineProfileUsesMinecraftOfflineUuidAndRejectsInvalidNicknames() {
        val expected = java.util.UUID.nameUUIDFromBytes(
            "OfflinePlayer:Nexor".toByteArray(Charsets.UTF_8)
        )
        assertEquals(expected, OfflinePlayerProfile.uuid("Nexor"))
        assertTrue(OfflinePlayerProfile.isValidName("Nexor_123"))
        assertFalse(OfflinePlayerProfile.isValidName("ab"))
        assertFalse(OfflinePlayerProfile.isValidName("name with spaces"))
        assertFalse(OfflinePlayerProfile.isValidName("имя"))
    }

    @Test
    fun unknownPlaceholdersRemainVisibleAndMakePlanIncomplete() {
        val game = temporaryFolder.newFolder("unknown-placeholder-game")
        val versionId = "1.20.1"
        createClientJar(game, versionId)
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "arguments":{
                "jvm":["-Xmx1G"],
                "game":["--token","${'$'}{unsupported_future_placeholder}"]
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

        assertTrue(plan.unresolvedPlaceholders.contains("unsupported_future_placeholder"))
        assertFalse(plan.isMetadataComplete)
        assertTrue(plan.gameArguments.contains("${'$'}{unsupported_future_placeholder}"))
    }

    @Test
    fun rejectsLibraryArtifactPathsThatEscapeTheLibrariesDirectory() {
        val game = temporaryFolder.newFolder("unsafe-path-game")
        val versionId = "1.20.1"
        createClientJar(game, versionId)
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{
                "name":"org.example:demo:1.0",
                "downloads":{"artifact":{"path":"../../outside.jar"}}
              }],
              "arguments":{"jvm":["-Xmx1G"],"game":[]}
            }
            """.trimIndent()
        )

        val error = runCatching {
            MinecraftLaunchPlanBuilder.build(
                versionId = versionId,
                metadata = metadata,
                gameDirectory = game,
                runtimeHome = temporaryFolder.newFolder("java")
            )
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun parsesLegacyQuotedGameArgumentsAndSuppliesOfflineSessionValue() {
        val game = temporaryFolder.newFolder("legacy-game")
        val versionId = "1.12.2"
        createClientJar(game, versionId)
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "minecraftArguments":"--username \"Nexor Tester\" --session ${'$'}{auth_session} --version ${'$'}{version_name}"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("java"),
            playerName = "NexorTester"
        )

        assertEquals(
            listOf("--username", "Nexor Tester", "--session", "0", "--version", versionId),
            plan.gameArguments
        )
        assertTrue(plan.unresolvedPlaceholders.isEmpty())
    }

    private fun createClientJar(game: File, versionId: String): File {
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        return File(versionDirectory, "$versionId.jar").apply { writeText("client") }
    }
}
