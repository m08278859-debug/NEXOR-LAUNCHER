package com.nexor.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EmbeddedJvmInvocationBuilderTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()
    private var configurationIndex = 0

    private fun configuration(
        jvmArguments: List<String>,
        gameArguments: List<String> = listOf("--username", "Nexor")
    ): MinecraftLaunchConfiguration {
        val fixtureId = configurationIndex++
        val game = temporaryFolder.newFolder("game-$fixtureId")
        val client = File(game, "client.jar").apply { writeText("test") }
        val library = File(game, "library.jar").apply { writeText("test") }
        return MinecraftLaunchConfiguration(
            javaHome = temporaryFolder.newFolder("java-$fixtureId"),
            windowingBackend = MinecraftWindowingBackend.GLFW,
            workingDirectory = game,
            nativeLibraryDirectory = temporaryFolder.newFolder("native-$fixtureId"),
            mainClass = "net.minecraft.client.main.Main",
            classpath = listOf(client, library),
            jvmArguments = jvmArguments,
            gameArguments = gameArguments
        )
    }

    @Test
    fun convertsCommandLineClasspathIntoJniSystemProperty() {
        val config = configuration(
            listOf("-Xmx2G", "-cp", "/wrong/path", "-Duser.dir=/game", "-Djava.class.path=old")
        )

        val invocation = EmbeddedJvmInvocationBuilder.build(config)

        assertEquals("net.minecraft.client.main.Main", invocation.mainClass)
        assertTrue(invocation.vmOptions.contains("-Xmx2G"))
        assertTrue(invocation.vmOptions.contains("-Duser.dir=/game"))
        assertFalse(invocation.vmOptions.contains("-cp"))
        assertFalse(invocation.vmOptions.contains("/wrong/path"))
        val classpath = invocation.vmOptions.single { it.startsWith("-Djava.class.path=") }
            .substringAfter("=")
        assertEquals(
            config.classpath.joinToString(File.pathSeparator) { it.canonicalPath },
            classpath
        )
    }

    @Test
    fun rejectsUnresolvedPlaceholdersAndLauncherOnlyOptions() {
        val placeholder = configuration(listOf("-Xmx1G"), listOf("--accessToken", "${'$'}{auth_access_token}"))
        assertTrue(runCatching { EmbeddedJvmInvocationBuilder.build(placeholder) }.isFailure)

        val commandLineOnly = configuration(listOf("-jar", "game.jar"))
        assertTrue(runCatching { EmbeddedJvmInvocationBuilder.build(commandLineOnly) }.isFailure)
    }

    @Test
    fun preservesGameArgumentsInOriginalOrder() {
        val gameArgs = listOf("--username", "Nexor", "--version", "fabric-profile")
        val invocation = EmbeddedJvmInvocationBuilder.build(configuration(listOf("-Xmx1G"), gameArgs))
        assertEquals(gameArgs, invocation.gameArguments)
    }
}
