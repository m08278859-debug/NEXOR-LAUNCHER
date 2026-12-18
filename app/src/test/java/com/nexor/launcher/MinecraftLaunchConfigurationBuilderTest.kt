package com.nexor.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MinecraftLaunchConfigurationBuilderTest {
    private fun writeArm64Library(file: File) {
        file.parentFile?.mkdirs()
        val header = ByteArray(64)
        header[0] = 0x7f
        header[1] = 'E'.code.toByte()
        header[2] = 'L'.code.toByte()
        header[3] = 'F'.code.toByte()
        header[4] = 2
        header[5] = 1
        header[6] = 1
        header[16] = 3
        header[18] = 0xB7.toByte()
        header[19] = 0
        file.writeBytes(header)
    }

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun createsCompleteJvmArgumentsForFabricProfileAndAndroidLibraries() {
        val root = temporaryFolder.newFolder("game")
        val versionId = "fabric-loader-0.16.10-1.20.1"
        val versionDirectory = File(root, "versions/$versionId").apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val instance = File(root, "profiles/1.20.1/fabric").apply { mkdirs() }
        val javaHome = temporaryFolder.newFolder("java")
        File(javaHome, "release").writeText("JAVA_VERSION=\"17.0.12\"")
        File(javaHome, "lib/server").mkdirs()
        writeArm64Library(File(javaHome, "lib/server/libjvm.so"))
        val nativeDirectory = File(root, "native/android-arm64").apply { mkdirs() }
        listOf("liblwjgl.so", "liblwjgl_opengl.so", "liblwjgl_glfw.so", "libglfw.so", "liblwjgl_openal.so", "libopenal.so", "liblwjgl_stb.so")
            .forEach { writeArm64Library(File(nativeDirectory, it)) }

        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient",
              "arguments":{
                "jvm":["-Xmx1G","-cp","${'$'}{classpath}","-Djava.library.path=${'$'}{natives_directory}"],
                "game":["--gameDir","${'$'}{game_directory}"]
              }
            }
            """.trimIndent()
        )
        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = root,
            runtimeHome = javaHome,
            instanceDirectory = instance
        )

        val config = MinecraftLaunchConfigurationBuilder.build(
            plan = plan,
            runtimeHome = javaHome,
            gameRoot = root,
            nativeLibraryDirectory = nativeDirectory
        )

        assertEquals(instance.canonicalPath, config.workingDirectory.canonicalPath)
        assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", config.mainClass)
        assertTrue(config.jvmArguments.contains("-cp"))
        assertTrue(config.jvmArguments.any { it == config.classpath.joinToString(File.pathSeparator) { f -> f.absolutePath } })
        assertTrue(config.jvmArguments.any { it == "-Djava.library.path=" + nativeDirectory.canonicalPath })
        assertTrue(config.jvmArguments.any { it == "-Duser.dir=" + instance.canonicalPath })
        assertEquals(instance.canonicalPath, config.gameArguments[1])
        assertEquals(config.jvmArguments + config.mainClass + config.gameArguments, config.mainArguments)
    }

    @Test
    fun refusesToBuildWhenAndroidGlfwBackendIsIncomplete() {
        val root = temporaryFolder.newFolder("game")
        val versionId = "1.20.1"
        val versionDirectory = File(root, "versions/$versionId").apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val javaHome = temporaryFolder.newFolder("java")
        File(javaHome, "release").writeText("JAVA_VERSION=\"17.0.12\"")
        File(javaHome, "lib/server").mkdirs()
        writeArm64Library(File(javaHome, "lib/server/libjvm.so"))
        val nativeDirectory = File(root, "native/android-arm64").apply { mkdirs() }
        listOf("liblwjgl.so", "liblwjgl_opengl.so", "liblwjgl_openal.so", "libopenal.so", "liblwjgl_stb.so")
            .forEach { writeArm64Library(File(nativeDirectory, it)) }
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "arguments":{"jvm":["-Xmx1G"],"game":[]}
            }
            """.trimIndent()
        )
        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = root,
            runtimeHome = javaHome
        )

        val error = runCatching {
            MinecraftLaunchConfigurationBuilder.build(plan, javaHome, root, nativeDirectory)
        }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("libglfw.so"))
    }

    @Test
    fun refusesToBuildWhenAnUnsupportedPlaceholderRemainsUnresolved() {
        val root = temporaryFolder.newFolder("game")
        val versionId = "1.20.1"
        val versionDirectory = File(root, "versions/$versionId").apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        val javaHome = temporaryFolder.newFolder("java")
        File(javaHome, "release").writeText("JAVA_VERSION=\"17.0.12\"")
        File(javaHome, "lib/server").mkdirs()
        writeArm64Library(File(javaHome, "lib/server/libjvm.so"))
        val nativeDirectory = File(root, "native/android-arm64").apply { mkdirs() }
        listOf("liblwjgl.so", "liblwjgl_opengl.so", "liblwjgl_glfw.so", "libglfw.so", "liblwjgl_openal.so", "libopenal.so", "liblwjgl_stb.so")
            .forEach { writeArm64Library(File(nativeDirectory, it)) }
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "arguments":{
                "jvm":["-Xmx1G"],
                "game":["--accessToken","${'$'}{unsupported_future_placeholder}"]
              }
            }
            """.trimIndent()
        )
        val plan = MinecraftLaunchPlanBuilder.build(
            versionId = versionId,
            metadata = metadata,
            gameDirectory = root,
            runtimeHome = javaHome
        )

        val error = runCatching {
            MinecraftLaunchConfigurationBuilder.build(plan, javaHome, root, nativeDirectory)
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertFalse(plan.isMetadataComplete)
    }
}
