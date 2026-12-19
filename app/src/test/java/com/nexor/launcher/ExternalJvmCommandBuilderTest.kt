package com.nexor.launcher

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExternalJvmCommandBuilderTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun commandUsesStandaloneJavaExecutableAndPreservesArgumentBoundaries() {
        val root = temporaryFolder.newFolder("runtime")
        val java = File(root, "bin/java").apply {
            parentFile?.mkdirs()
            writeText("#!/bin/sh\nexit 0\n")
            setExecutable(true)
        }
        val working = temporaryFolder.newFolder("instance")
        val native = temporaryFolder.newFolder("native")
        val clientJar = temporaryFolder.newFile("client.jar")
        val framebuffer = temporaryFolder.newFile("framebuffer.bin")

        val configuration = MinecraftLaunchConfiguration(
            javaHome = root,
            windowingBackend = MinecraftWindowingBackend.GLFW,
            workingDirectory = working,
            nativeLibraryDirectory = native,
            mainClass = "net.minecraft.client.main.Main",
            classpath = listOf(clientJar),
            jvmArguments = listOf(
                "-Xmx512M",
                "-cp",
                clientJar.absolutePath,
                "-Djava.library.path=${native.absolutePath}"
            ),
            gameArguments = listOf("--username", "player with spaces", "--width", "640")
        )

        val command = ExternalJvmCommandBuilder.build(configuration, "nexor_test_socket", framebuffer)

        assertEquals(java.absolutePath, command.first())
        assertTrue(command.contains("-Xmx512M"))
        assertTrue(command.contains("-Dnexor.bridge.socket=nexor_test_socket"))
        assertTrue(command.contains("-Dnexor.framebuffer.path=${framebuffer.absolutePath}"))
        assertEquals("player with spaces", command[command.indexOf("--username") + 1])
        assertEquals("net.minecraft.client.main.Main", command[command.indexOf("net.minecraft.client.main.Main")])
    }
}
