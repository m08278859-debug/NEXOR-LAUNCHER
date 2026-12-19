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
    fun commandUsesApkBundledHostAndPreservesJvmAndGameArgumentBoundaries() {
        val root = temporaryFolder.newFolder("runtime")
        val host = File(temporaryFolder.root, "libnexor_gamehost.so").apply {
            writeText("#!/bin/sh\nexit 0\n")
            setExecutable(true)
        }
        val dependencyDirectory = temporaryFolder.newFolder("runtime-dependencies")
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

        val command = ExternalJvmCommandBuilder.build(
            configuration = configuration,
            socketName = "nexor_test_socket",
            framebufferFile = framebuffer,
            hostExecutable = host,
            dependencyDirectory = dependencyDirectory
        )

        assertEquals(host.absolutePath, command.first())
        assertTrue(command.contains("--java-home"))
        assertTrue(command.contains(root.absolutePath))
        assertTrue(command.contains("--main-class"))
        assertTrue(command.contains("net.minecraft.client.main.Main"))
        assertTrue(command.contains("-Xmx512M"))
        assertTrue(command.contains("-Djava.class.path=${clientJar.absolutePath}"))
        assertTrue(command.contains("--"))
        assertEquals(
            "player with spaces",
            command[command.indexOf("--") + 2]
        )
    }
}
