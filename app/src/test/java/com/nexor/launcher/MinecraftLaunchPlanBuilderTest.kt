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
              "minecraftArguments":"${'
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.12.2"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val oldLwjgl = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.4/lwjgl-2.9.4.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[
                {"name":"org.lwjgl.lwjgl:lwjgl:2.9.4"},
                {"name":"org.lwjgl.lwjgl:lwjgl-platform:2.9.4:windows-natives"}
              ],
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
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(oldLwjgl))
        assertEquals(1, plan.skippedLibraries)
        assertTrue(plan.missingLibraries.isEmpty())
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
}{auth_player_name} ${'
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.12.2"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val oldLwjgl = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.4/lwjgl-2.9.4.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[
                {"name":"org.lwjgl.lwjgl:lwjgl:2.9.4"},
                {"name":"org.lwjgl.lwjgl:lwjgl-platform:2.9.4:windows-natives"}
              ],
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
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(oldLwjgl))
        assertEquals(1, plan.skippedLibraries)
        assertTrue(plan.missingLibraries.isEmpty())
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
}{auth_session} --gameDir ${'
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.12.2"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val oldLwjgl = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.4/lwjgl-2.9.4.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[
                {"name":"org.lwjgl.lwjgl:lwjgl:2.9.4"},
                {"name":"org.lwjgl.lwjgl:lwjgl-platform:2.9.4:windows-natives"}
              ],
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
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(oldLwjgl))
        assertEquals(1, plan.skippedLibraries)
        assertTrue(plan.missingLibraries.isEmpty())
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
}{game_directory} --assetsDir ${'
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.12.2"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val oldLwjgl = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.4/lwjgl-2.9.4.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[
                {"name":"org.lwjgl.lwjgl:lwjgl:2.9.4"},
                {"name":"org.lwjgl.lwjgl:lwjgl-platform:2.9.4:windows-natives"}
              ],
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
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(oldLwjgl))
        assertEquals(1, plan.skippedLibraries)
        assertTrue(plan.missingLibraries.isEmpty())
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
}{game_assets} --tweakClass net.minecraft.launchwrapper.AlphaVanillaTweaker"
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
                "${'
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.12.2"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val oldLwjgl = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.4/lwjgl-2.9.4.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[
                {"name":"org.lwjgl.lwjgl:lwjgl:2.9.4"},
                {"name":"org.lwjgl.lwjgl:lwjgl-platform:2.9.4:windows-natives"}
              ],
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
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(oldLwjgl))
        assertEquals(1, plan.skippedLibraries)
        assertTrue(plan.missingLibraries.isEmpty())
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
}{auth_session}",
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
    fun parsesLegacyQuotedGameArgumentsAndSkipsDesktopNativeClassifiers() {
        val game = temporaryFolder.newFolder("game")
        val versionId = "1.12.2"
        val versionDirectory = File(File(game, "versions"), versionId).apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val oldLwjgl = File(
            game,
            "libraries/org/lwjgl/lwjgl/lwjgl/2.9.4/lwjgl-2.9.4.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("lwjgl2")
        }
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[
                {"name":"org.lwjgl.lwjgl:lwjgl:2.9.4"},
                {"name":"org.lwjgl.lwjgl:lwjgl-platform:2.9.4:windows-natives"}
              ],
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
        assertEquals(8, plan.javaMajor)
        assertTrue(plan.classpath.contains(oldLwjgl))
        assertEquals(1, plan.skippedLibraries)
        assertTrue(plan.missingLibraries.isEmpty())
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
