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
    fun fillsLocalNicknameAndUuidButDoesNotFabricateAnAccountToken() {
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
                "game":["--username","${'$'}{auth_player_name}","--uuid","${'$'}{auth_uuid}",
                  "--accessToken","${'$'}{auth_access_token}"]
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
                "--accessToken", "${'$'}{auth_access_token}"
            ),
            plan.gameArguments
        )
        assertTrue(plan.unresolvedPlaceholders.contains("auth_access_token"))
        assertFalse(plan.isMetadataComplete)
    }

    @Test
    fun authenticatedSessionFillsOfficialMinecraftAccountPlaceholders() {
        val game = temporaryFolder.newFolder("authenticated-game")
        val versionId = "1.20.1"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "arguments":{
                "jvm":["-Xmx2G"],
                "game":[
                  "--username","${'        val game = temporaryFolder.newFolder("game")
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

    @Test
    fun supportsAlphaAndBetaLegacyAssetsDirectoryWithoutInventingSessionTokens() {
        val game = temporaryFolder.newFolder("alpha-beta-game")
        val versionId = "a1.0.4"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"virtual":true,"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"a1.0.4",
              "type":"old_alpha",
              "mainClass":"net.minecraft.launchwrapper.Launch",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session} --gameDir ${'$'}{game_directory} --assetsDir ${'$'}{game_assets} --tweakClass net.minecraft.launchwrapper.AlphaVanillaTweaker"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("alpha-beta-java"),
            playerName = "Nexor"
        )

        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(
            listOf(
                "Nexor",
                "${'$'}{auth_session}",
                "--gameDir",
                game.canonicalPath,
                "--assetsDir",
                MinecraftAssetLayout.legacyVirtualDirectory(game).canonicalPath,
                "--tweakClass",
                "net.minecraft.launchwrapper.AlphaVanillaTweaker"
            ),
            plan.gameArguments
        )
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_assets"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_directory"))
        assertTrue(plan.missingFiles.isEmpty())
    }

    @Test
    fun supportsClassicRedstoneDeveloperReleaseWithNonStandardMainClass() {
        val game = temporaryFolder.newFolder("classic-rd-game")
        val versionId = "rd-132211"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"rd-132211",
              "type":"old_alpha",
              "mainClass":"com.mojang.rubydung.RubyDung",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session}"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("classic-rd-java"),
            playerName = "Nexor"
        )

        assertEquals("com.mojang.rubydung.RubyDung", plan.mainClass)
        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(listOf("Nexor", "${'$'}{auth_session}"), plan.gameArguments)
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertTrue(plan.missingFiles.isEmpty())
    }
}
}{auth_player_name}",
                  "--uuid","${'        val game = temporaryFolder.newFolder("game")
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

    @Test
    fun supportsAlphaAndBetaLegacyAssetsDirectoryWithoutInventingSessionTokens() {
        val game = temporaryFolder.newFolder("alpha-beta-game")
        val versionId = "a1.0.4"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"virtual":true,"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"a1.0.4",
              "type":"old_alpha",
              "mainClass":"net.minecraft.launchwrapper.Launch",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session} --gameDir ${'$'}{game_directory} --assetsDir ${'$'}{game_assets} --tweakClass net.minecraft.launchwrapper.AlphaVanillaTweaker"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("alpha-beta-java"),
            playerName = "Nexor"
        )

        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(
            listOf(
                "Nexor",
                "${'$'}{auth_session}",
                "--gameDir",
                game.canonicalPath,
                "--assetsDir",
                MinecraftAssetLayout.legacyVirtualDirectory(game).canonicalPath,
                "--tweakClass",
                "net.minecraft.launchwrapper.AlphaVanillaTweaker"
            ),
            plan.gameArguments
        )
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_assets"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_directory"))
        assertTrue(plan.missingFiles.isEmpty())
    }

    @Test
    fun supportsClassicRedstoneDeveloperReleaseWithNonStandardMainClass() {
        val game = temporaryFolder.newFolder("classic-rd-game")
        val versionId = "rd-132211"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"rd-132211",
              "type":"old_alpha",
              "mainClass":"com.mojang.rubydung.RubyDung",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session}"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("classic-rd-java"),
            playerName = "Nexor"
        )

        assertEquals("com.mojang.rubydung.RubyDung", plan.mainClass)
        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(listOf("Nexor", "${'$'}{auth_session}"), plan.gameArguments)
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertTrue(plan.missingFiles.isEmpty())
    }
}
}{auth_uuid}",
                  "--accessToken","${'        val game = temporaryFolder.newFolder("game")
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

    @Test
    fun supportsAlphaAndBetaLegacyAssetsDirectoryWithoutInventingSessionTokens() {
        val game = temporaryFolder.newFolder("alpha-beta-game")
        val versionId = "a1.0.4"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"virtual":true,"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"a1.0.4",
              "type":"old_alpha",
              "mainClass":"net.minecraft.launchwrapper.Launch",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session} --gameDir ${'$'}{game_directory} --assetsDir ${'$'}{game_assets} --tweakClass net.minecraft.launchwrapper.AlphaVanillaTweaker"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("alpha-beta-java"),
            playerName = "Nexor"
        )

        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(
            listOf(
                "Nexor",
                "${'$'}{auth_session}",
                "--gameDir",
                game.canonicalPath,
                "--assetsDir",
                MinecraftAssetLayout.legacyVirtualDirectory(game).canonicalPath,
                "--tweakClass",
                "net.minecraft.launchwrapper.AlphaVanillaTweaker"
            ),
            plan.gameArguments
        )
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_assets"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_directory"))
        assertTrue(plan.missingFiles.isEmpty())
    }

    @Test
    fun supportsClassicRedstoneDeveloperReleaseWithNonStandardMainClass() {
        val game = temporaryFolder.newFolder("classic-rd-game")
        val versionId = "rd-132211"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"rd-132211",
              "type":"old_alpha",
              "mainClass":"com.mojang.rubydung.RubyDung",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session}"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("classic-rd-java"),
            playerName = "Nexor"
        )

        assertEquals("com.mojang.rubydung.RubyDung", plan.mainClass)
        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(listOf("Nexor", "${'$'}{auth_session}"), plan.gameArguments)
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertTrue(plan.missingFiles.isEmpty())
    }
}
}{auth_access_token}",
                  "--userType","${'        val game = temporaryFolder.newFolder("game")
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

    @Test
    fun supportsAlphaAndBetaLegacyAssetsDirectoryWithoutInventingSessionTokens() {
        val game = temporaryFolder.newFolder("alpha-beta-game")
        val versionId = "a1.0.4"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"virtual":true,"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"a1.0.4",
              "type":"old_alpha",
              "mainClass":"net.minecraft.launchwrapper.Launch",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session} --gameDir ${'$'}{game_directory} --assetsDir ${'$'}{game_assets} --tweakClass net.minecraft.launchwrapper.AlphaVanillaTweaker"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("alpha-beta-java"),
            playerName = "Nexor"
        )

        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(
            listOf(
                "Nexor",
                "${'$'}{auth_session}",
                "--gameDir",
                game.canonicalPath,
                "--assetsDir",
                MinecraftAssetLayout.legacyVirtualDirectory(game).canonicalPath,
                "--tweakClass",
                "net.minecraft.launchwrapper.AlphaVanillaTweaker"
            ),
            plan.gameArguments
        )
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_assets"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_directory"))
        assertTrue(plan.missingFiles.isEmpty())
    }

    @Test
    fun supportsClassicRedstoneDeveloperReleaseWithNonStandardMainClass() {
        val game = temporaryFolder.newFolder("classic-rd-game")
        val versionId = "rd-132211"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"rd-132211",
              "type":"old_alpha",
              "mainClass":"com.mojang.rubydung.RubyDung",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session}"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("classic-rd-java"),
            playerName = "Nexor"
        )

        assertEquals("com.mojang.rubydung.RubyDung", plan.mainClass)
        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(listOf("Nexor", "${'$'}{auth_session}"), plan.gameArguments)
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertTrue(plan.missingFiles.isEmpty())
    }
}
}{user_type}",
                  "--userProperties","${'        val game = temporaryFolder.newFolder("game")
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

    @Test
    fun supportsAlphaAndBetaLegacyAssetsDirectoryWithoutInventingSessionTokens() {
        val game = temporaryFolder.newFolder("alpha-beta-game")
        val versionId = "a1.0.4"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"virtual":true,"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"a1.0.4",
              "type":"old_alpha",
              "mainClass":"net.minecraft.launchwrapper.Launch",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session} --gameDir ${'$'}{game_directory} --assetsDir ${'$'}{game_assets} --tweakClass net.minecraft.launchwrapper.AlphaVanillaTweaker"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("alpha-beta-java"),
            playerName = "Nexor"
        )

        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(
            listOf(
                "Nexor",
                "${'$'}{auth_session}",
                "--gameDir",
                game.canonicalPath,
                "--assetsDir",
                MinecraftAssetLayout.legacyVirtualDirectory(game).canonicalPath,
                "--tweakClass",
                "net.minecraft.launchwrapper.AlphaVanillaTweaker"
            ),
            plan.gameArguments
        )
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_assets"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_directory"))
        assertTrue(plan.missingFiles.isEmpty())
    }

    @Test
    fun supportsClassicRedstoneDeveloperReleaseWithNonStandardMainClass() {
        val game = temporaryFolder.newFolder("classic-rd-game")
        val versionId = "rd-132211"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"rd-132211",
              "type":"old_alpha",
              "mainClass":"com.mojang.rubydung.RubyDung",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session}"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("classic-rd-java"),
            playerName = "Nexor"
        )

        assertEquals("com.mojang.rubydung.RubyDung", plan.mainClass)
        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(listOf("Nexor", "${'$'}{auth_session}"), plan.gameArguments)
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertTrue(plan.missingFiles.isEmpty())
    }
}
}{user_properties}",
                  "--xuid","${'        val game = temporaryFolder.newFolder("game")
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

    @Test
    fun supportsAlphaAndBetaLegacyAssetsDirectoryWithoutInventingSessionTokens() {
        val game = temporaryFolder.newFolder("alpha-beta-game")
        val versionId = "a1.0.4"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"virtual":true,"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"a1.0.4",
              "type":"old_alpha",
              "mainClass":"net.minecraft.launchwrapper.Launch",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session} --gameDir ${'$'}{game_directory} --assetsDir ${'$'}{game_assets} --tweakClass net.minecraft.launchwrapper.AlphaVanillaTweaker"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("alpha-beta-java"),
            playerName = "Nexor"
        )

        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(
            listOf(
                "Nexor",
                "${'$'}{auth_session}",
                "--gameDir",
                game.canonicalPath,
                "--assetsDir",
                MinecraftAssetLayout.legacyVirtualDirectory(game).canonicalPath,
                "--tweakClass",
                "net.minecraft.launchwrapper.AlphaVanillaTweaker"
            ),
            plan.gameArguments
        )
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_assets"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_directory"))
        assertTrue(plan.missingFiles.isEmpty())
    }

    @Test
    fun supportsClassicRedstoneDeveloperReleaseWithNonStandardMainClass() {
        val game = temporaryFolder.newFolder("classic-rd-game")
        val versionId = "rd-132211"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"rd-132211",
              "type":"old_alpha",
              "mainClass":"com.mojang.rubydung.RubyDung",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session}"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("classic-rd-java"),
            playerName = "Nexor"
        )

        assertEquals("com.mojang.rubydung.RubyDung", plan.mainClass)
        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(listOf("Nexor", "${'$'}{auth_session}"), plan.gameArguments)
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertTrue(plan.missingFiles.isEmpty())
    }
}
}{auth_xuid}"
                ]
              }
            }
            """.trimIndent()
        )
        val session = MinecraftAccountSession(
            playerName = "NexorTester",
            uuid = "0123456789abcdef0123456789abcdef",
            accessToken = "test-minecraft-access-token",
            refreshToken = "test-refresh-token",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000L + 3600,
            xuid = "1234567890123456",
            clientId = "01234567-89ab-cdef-0123-456789abcdef"
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("authenticated-java"),
            session = session
        )

        assertEquals(
            listOf(
                "--username", "NexorTester",
                "--uuid", "0123456789abcdef0123456789abcdef",
                "--accessToken", "test-minecraft-access-token",
                "--userType", "msa",
                "--userProperties", "{}",
                "--xuid", "1234567890123456"
            ),
            plan.gameArguments
        )
        assertTrue(plan.unresolvedPlaceholders.isEmpty())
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

    @Test
    fun supportsAlphaAndBetaLegacyAssetsDirectoryWithoutInventingSessionTokens() {
        val game = temporaryFolder.newFolder("alpha-beta-game")
        val versionId = "a1.0.4"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"virtual":true,"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"a1.0.4",
              "type":"old_alpha",
              "mainClass":"net.minecraft.launchwrapper.Launch",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session} --gameDir ${'$'}{game_directory} --assetsDir ${'$'}{game_assets} --tweakClass net.minecraft.launchwrapper.AlphaVanillaTweaker"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("alpha-beta-java"),
            playerName = "Nexor"
        )

        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(
            listOf(
                "Nexor",
                "${'$'}{auth_session}",
                "--gameDir",
                game.canonicalPath,
                "--assetsDir",
                MinecraftAssetLayout.legacyVirtualDirectory(game).canonicalPath,
                "--tweakClass",
                "net.minecraft.launchwrapper.AlphaVanillaTweaker"
            ),
            plan.gameArguments
        )
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_assets"))
        assertFalse(plan.unresolvedPlaceholders.contains("game_directory"))
        assertTrue(plan.missingFiles.isEmpty())
    }

    @Test
    fun supportsClassicRedstoneDeveloperReleaseWithNonStandardMainClass() {
        val game = temporaryFolder.newFolder("classic-rd-game")
        val versionId = "rd-132211"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")

        val legacyLibrary = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.0/lwjgl-2.9.0.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val indexFile = File(game, "assets/indexes/pre-1.6.json").apply {
            parentFile?.mkdirs()
            writeText("""{"objects":{}}""")
        }
        assertTrue(indexFile.isFile)

        val metadata = JSONObject(
            """
            {
              "id":"rd-132211",
              "type":"old_alpha",
              "mainClass":"com.mojang.rubydung.RubyDung",
              "assets":"pre-1.6",
              "assetIndex":{"id":"pre-1.6"},
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.0"}],
              "minecraftArguments":"${'$'}{auth_player_name} ${'$'}{auth_session}"
            }
            """.trimIndent()
        )

        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = game,
            runtimeHome = temporaryFolder.newFolder("classic-rd-java"),
            playerName = "Nexor"
        )

        assertEquals("com.mojang.rubydung.RubyDung", plan.mainClass)
        assertEquals(MinecraftWindowingBackend.LEGACY_LWJGL2, plan.windowingBackend)
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(legacyLibrary))
        assertEquals(listOf("Nexor", "${'$'}{auth_session}"), plan.gameArguments)
        assertTrue(plan.unresolvedPlaceholders.contains("auth_session"))
        assertTrue(plan.missingFiles.isEmpty())
    }
}
