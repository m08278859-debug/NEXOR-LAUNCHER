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
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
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
        assertTrue(plan.classpath.any { it.name == "$versionId.jar" })
        assertTrue(plan.gameArguments.contains("NexorTester"))
        assertTrue(plan.gameArguments.contains(versionId))
        assertTrue(plan.gameArguments.contains(game.canonicalPath))
        assertTrue(plan.jvmArguments.any { it.contains(plan.classpath.joinToString(File.pathSeparator) { f -> f.absolutePath }) })
        assertTrue(plan.isMetadataComplete)
    }

    @Test
    fun reportsUnknownPlaceholdersWithoutSilentlyDeletingThem() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "arguments":{
                "jvm":["-Xmx2G"],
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
    fun expandsMinecraftIdentityArgumentsUsingOfflineProfileOnly() {
        val game = temporaryFolder.newFolder("offline-game")
        val versionId = "1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "arguments":{
                "jvm":["-Xmx1G"],
                "game":["--username","${'
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{
                "name":"org.example:demo:1.0",
                "downloads":{"artifact":{"path":"../../outside.jar"}}
              }],
              "arguments":{"jvm":["-Xmx2G"],"game":[]}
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
    fun parsesLegacyQuotedGameArguments() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.12.2"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "minecraftArguments":"--username \"Nexor Tester\" --version ${'$'}{version_name}"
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

        assertEquals(listOf("--username", "Nexor Tester", "--version", versionId), plan.gameArguments)
    }
    @Test
    fun usesPerLoaderInstanceDirectoryForGameDirectoryPlaceholder() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "fabric-loader-0.16.10-1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val instance = File(game, "profiles/1.20.1/fabric")
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient",
              "arguments":{
                "jvm":["-Xmx2G"],
                "game":["--gameDir","${'$'}{game_directory}"]
              }
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("java"),
            instanceDirectory = instance
        )

        assertEquals(instance.canonicalPath, plan.gameArguments[1])
        assertTrue(plan.isMetadataComplete)
    }

}
}{auth_player_name}","--uuid","${'
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{
                "name":"org.example:demo:1.0",
                "downloads":{"artifact":{"path":"../../outside.jar"}}
              }],
              "arguments":{"jvm":["-Xmx2G"],"game":[]}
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
    fun parsesLegacyQuotedGameArguments() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.12.2"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "minecraftArguments":"--username \"Nexor Tester\" --version ${'$'}{version_name}"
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

        assertEquals(listOf("--username", "Nexor Tester", "--version", versionId), plan.gameArguments)
    }
    @Test
    fun usesPerLoaderInstanceDirectoryForGameDirectoryPlaceholder() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "fabric-loader-0.16.10-1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val instance = File(game, "profiles/1.20.1/fabric")
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient",
              "arguments":{
                "jvm":["-Xmx2G"],
                "game":["--gameDir","${'$'}{game_directory}"]
              }
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("java"),
            instanceDirectory = instance
        )

        assertEquals(instance.canonicalPath, plan.gameArguments[1])
        assertTrue(plan.isMetadataComplete)
    }

}
}{auth_uuid}",
                  "--accessToken","${'
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{
                "name":"org.example:demo:1.0",
                "downloads":{"artifact":{"path":"../../outside.jar"}}
              }],
              "arguments":{"jvm":["-Xmx2G"],"game":[]}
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
    fun parsesLegacyQuotedGameArguments() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.12.2"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "minecraftArguments":"--username \"Nexor Tester\" --version ${'$'}{version_name}"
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

        assertEquals(listOf("--username", "Nexor Tester", "--version", versionId), plan.gameArguments)
    }
    @Test
    fun usesPerLoaderInstanceDirectoryForGameDirectoryPlaceholder() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "fabric-loader-0.16.10-1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val instance = File(game, "profiles/1.20.1/fabric")
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient",
              "arguments":{
                "jvm":["-Xmx2G"],
                "game":["--gameDir","${'$'}{game_directory}"]
              }
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("java"),
            instanceDirectory = instance
        )

        assertEquals(instance.canonicalPath, plan.gameArguments[1])
        assertTrue(plan.isMetadataComplete)
    }

}
}{auth_access_token}","--userType","${'
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{
                "name":"org.example:demo:1.0",
                "downloads":{"artifact":{"path":"../../outside.jar"}}
              }],
              "arguments":{"jvm":["-Xmx2G"],"game":[]}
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
    fun parsesLegacyQuotedGameArguments() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.12.2"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "minecraftArguments":"--username \"Nexor Tester\" --version ${'$'}{version_name}"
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

        assertEquals(listOf("--username", "Nexor Tester", "--version", versionId), plan.gameArguments)
    }
    @Test
    fun usesPerLoaderInstanceDirectoryForGameDirectoryPlaceholder() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "fabric-loader-0.16.10-1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val instance = File(game, "profiles/1.20.1/fabric")
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient",
              "arguments":{
                "jvm":["-Xmx2G"],
                "game":["--gameDir","${'$'}{game_directory}"]
              }
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("java"),
            instanceDirectory = instance
        )

        assertEquals(instance.canonicalPath, plan.gameArguments[1])
        assertTrue(plan.isMetadataComplete)
    }

}
}{user_type}"]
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
                "--userType", "legacy"
            ),
            plan.gameArguments
        )
        assertTrue(plan.isMetadataComplete)
    }

    @Test
    fun rejectsLibraryPathsThatEscapeTheLibrariesDirectory() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{
                "name":"org.example:demo:1.0",
                "downloads":{"artifact":{"path":"../../outside.jar"}}
              }],
              "arguments":{"jvm":["-Xmx2G"],"game":[]}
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
    fun parsesLegacyQuotedGameArguments() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.12.2"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "minecraftArguments":"--username \"Nexor Tester\" --version ${'$'}{version_name}"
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

        assertEquals(listOf("--username", "Nexor Tester", "--version", versionId), plan.gameArguments)
    }
    @Test
    fun usesPerLoaderInstanceDirectoryForGameDirectoryPlaceholder() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "fabric-loader-0.16.10-1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val instance = File(game, "profiles/1.20.1/fabric")
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient",
              "arguments":{
                "jvm":["-Xmx2G"],
                "game":["--gameDir","${'$'}{game_directory}"]
              }
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("java"),
            instanceDirectory = instance
        )

        assertEquals(instance.canonicalPath, plan.gameArguments[1])
        assertTrue(plan.isMetadataComplete)
    }

}
