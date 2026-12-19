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
    @get:Rule
    val temporaryFolder = TemporaryFolder()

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

    private fun createJavaRuntime(major: Int): File {
        val javaHome = temporaryFolder.newFolder("java-$major")
        File(javaHome, "release").writeText("JAVA_VERSION=\"$major.0.1\"")
        writeArm64Library(File(javaHome, "lib/server/libjvm.so"))
        return javaHome
    }

    private fun createVersion(root: File, versionId: String): File {
        val versionDirectory = File(root, "versions/$versionId").apply { mkdirs() }
        File(versionDirectory, "$versionId.jar").writeText("client")
        return File(root, "profiles/$versionId/default").apply { mkdirs() }
    }

    private fun createLibrary(root: File, coordinate: String): File {
        val parts = coordinate.split(':')
        val groupPath = parts[0].replace('.', '/')
        val artifact = parts[1]
        val version = parts[2]
        return File(
            root,
            "libraries/$groupPath/$artifact/$version/$artifact-$version.jar"
        ).apply {
            parentFile?.mkdirs()
            writeText("library")
        }
    }

    private fun createNativeSet(root: File, names: List<String>): File {
        val nativeDirectory = File(root, "native/android-arm64").apply { mkdirs() }
        names.forEach { writeArm64Library(File(nativeDirectory, it)) }
        return nativeDirectory
    }

    @Test
    fun createsCompleteJvmArgumentsForGlfwGeneration() {
        val root = temporaryFolder.newFolder("glfw-game")
        val versionId = "fabric-loader-0.16.10-1.20.1"
        val instance = createVersion(root, versionId)
        val javaHome = createJavaRuntime(17)
        val lwjglGlfwJar = createLibrary(root, "org.lwjgl:lwjgl-glfw:3.3.1")
        val nativeDirectory = createNativeSet(
            root,
            listOf(
                "liblwjgl.so",
                "liblwjgl_opengl.so",
                "liblwjgl_stb.so",
                "liblwjgl_freetype.so",
                "libglfw.so",
                "libopenal.so",
                "libmobileglues.so",
                "libnexor_gamehost.so"
            )
        )
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient",
              "libraries":[{"name":"org.lwjgl:lwjgl-glfw:3.3.1"}],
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

        assertEquals(MinecraftWindowingBackend.GLFW, plan.windowingBackend)
        assertEquals(instance.canonicalPath, config.workingDirectory.canonicalPath)
        assertEquals(MinecraftWindowingBackend.GLFW, config.windowingBackend)
        assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", config.mainClass)
        assertTrue(config.classpath.contains(lwjglGlfwJar))
        assertTrue(config.jvmArguments.contains("-cp"))
        assertTrue(config.jvmArguments.any {
            it == config.classpath.joinToString(File.pathSeparator) { file -> file.absolutePath }
        })
        assertTrue(config.jvmArguments.any {
            it == "-Djava.library.path=" + nativeDirectory.canonicalPath
        })
        assertTrue(config.jvmArguments.any {
            it == "-Duser.dir=" + instance.canonicalPath
        })
        assertEquals(instance.canonicalPath, config.gameArguments[1])
        assertEquals(config.jvmArguments + config.mainClass + config.gameArguments, config.mainArguments)
    }

    @Test
    fun selectsSdl3NativeSetForNewMinecraftMetadata() {
        val root = temporaryFolder.newFolder("sdl3-game")
        val versionId = "26.3"
        val instance = createVersion(root, versionId)
        val javaHome = createJavaRuntime(25)
        val sdlJar = createLibrary(root, "org.lwjgl:lwjgl-sdl:3.4.3")
        val nativeDirectory = createNativeSet(
            root,
            listOf(
                "libSDL3.so",
                "liblwjgl.so",
                "liblwjgl_opengl.so",
                "liblwjgl_stb.so",
                "liblwjgl_vma.so",
                "libshaderc.so",
                "libspirv-cross.so",
                "libfreetype.so",
                "libopenal.so"
            )
        )
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":25},
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{"name":"org.lwjgl:lwjgl-sdl:3.4.3"}],
              "arguments":{"jvm":["-Xmx2G"],"game":[]}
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

        assertEquals(MinecraftWindowingBackend.SDL3, plan.windowingBackend)
        assertTrue(plan.classpath.contains(sdlJar))

        val configuration = MinecraftLaunchConfigurationBuilder.build(
            plan = plan,
            runtimeHome = javaHome,
            gameRoot = root,
            nativeLibraryDirectory = nativeDirectory
        )

        assertEquals(MinecraftWindowingBackend.SDL3, configuration.windowingBackend)
    }

    @Test
    fun refusesToBuildWhenGlfwBackendIsIncomplete() {
        val root = temporaryFolder.newFolder("missing-glfw-game")
        val versionId = "1.20.1"
        val instance = createVersion(root, versionId)
        val javaHome = createJavaRuntime(17)
        createLibrary(root, "org.lwjgl:lwjgl-glfw:3.3.1")
        val nativeDirectory = createNativeSet(
            root,
            listOf(
                "liblwjgl.so",
                "liblwjgl_opengl.so",
                "liblwjgl_stb.so",
                "libopenal.so"
            )
        )
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{"name":"org.lwjgl:lwjgl-glfw:3.3.1"}],
              "arguments":{"jvm":["-Xmx1G"],"game":[]}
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

        val error = runCatching {
            MinecraftLaunchConfigurationBuilder.build(plan, javaHome, root, nativeDirectory)
        }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("libglfw.so"))
    }

    @Test
    fun refusesToBuildLegacyLwjgl2WhenRequiredNativeLibrariesAreMissing() {
        val root = temporaryFolder.newFolder("legacy-lwjgl-game")
        val versionId = "1.7.10"
        val instance = createVersion(root, versionId)
        val javaHome = createJavaRuntime(8)
        createLibrary(root, "org.lwjgl.lwjgl:lwjgl:2.9.4")
        val nativeDirectory = createNativeSet(root, emptyList())
        val metadata = JSONObject(
            """
            {
              "mainClass":"net.minecraft.client.Minecraft",
              "libraries":[{"name":"org.lwjgl.lwjgl:lwjgl:2.9.4"}],
              "minecraftArguments":"--username Player"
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

        val error = runCatching {
            MinecraftLaunchConfigurationBuilder.build(plan, javaHome, root, nativeDirectory)
        }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("liblwjgl.so"))
    }

    @Test
    fun refusesToBuildWhenAnUnsupportedPlaceholderRemainsUnresolved() {
        val root = temporaryFolder.newFolder("unresolved-game")
        val versionId = "1.20.1"
        val instance = createVersion(root, versionId)
        val javaHome = createJavaRuntime(17)
        createLibrary(root, "org.lwjgl:lwjgl-glfw:3.3.1")
        val nativeDirectory = createNativeSet(
            root,
            listOf(
                "liblwjgl.so",
                "liblwjgl_opengl.so",
                "liblwjgl_stb.so",
                "liblwjgl_freetype.so",
                "libglfw.so",
                "libopenal.so",
                "libmobileglues.so"
            )
        )
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{"name":"org.lwjgl:lwjgl-glfw:3.3.1"}],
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
            runtimeHome = javaHome,
            instanceDirectory = instance
        )

        val error = runCatching {
            MinecraftLaunchConfigurationBuilder.build(plan, javaHome, root, nativeDirectory)
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertFalse(plan.isMetadataComplete)
    }
    @Test
    fun glfwAndOpenAlReuseProcessSharedLibrariesInsteadOfCopyingDuplicates() {
        val root = temporaryFolder.newFolder("shared-native-game")
        val versionId = "1.20.1"
        val instance = createVersion(root, versionId)
        val javaHome = createJavaRuntime(17)
        createLibrary(root, "org.lwjgl:lwjgl-glfw:3.3.1")
        val launcherNativeDirectory = File(root, "apk-native").apply { mkdirs() }
        listOf(
            "liblwjgl.so",
            "liblwjgl_opengl.so",
            "liblwjgl_stb.so",
            "liblwjgl_freetype.so",
            "libglfw.so",
            "libopenal.so",
            "libmobileglues.so",
            "libnexor_gamehost.so"
        ).forEach { writeArm64Library(File(launcherNativeDirectory, it)) }
        val gameNativeDirectory = File(root, "native/android-arm64").apply { mkdirs() }
        val metadata = JSONObject(
            """
            {
              "javaVersion":{"majorVersion":17},
              "mainClass":"net.minecraft.client.main.Main",
              "libraries":[{"name":"org.lwjgl:lwjgl-glfw:3.3.1"}],
              "arguments":{"jvm":["-Xmx1G"],"game":[]}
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
            nativeLibraryDirectory = gameNativeDirectory,
            launcherNativeLibraryDirectory = launcherNativeDirectory
        )

        assertTrue(config.jvmArguments.contains(
            "-Dorg.lwjgl.glfw.libname=" +
                File(launcherNativeDirectory, "libglfw.so").canonicalPath
        ))
        assertTrue(config.jvmArguments.contains(
            "-Dorg.lwjgl.openal.libname=" +
                File(launcherNativeDirectory, "libopenal.so").canonicalPath
        ))
        assertFalse(File(gameNativeDirectory, "libglfw.so").exists())
        assertFalse(File(gameNativeDirectory, "libopenal.so").exists())
        assertFalse(File(gameNativeDirectory, "libmobileglues.so").exists())
        assertFalse(File(gameNativeDirectory, "libnexor_gamehost.so").exists())
        assertTrue(File(launcherNativeDirectory, "libnexor_gamehost.so").isFile)
        assertEquals(
            launcherNativeDirectory.canonicalPath,
            config.launcherNativeLibraryDirectory?.canonicalPath
        )
        assertTrue(File(gameNativeDirectory, "liblwjgl.so").isFile)
        assertTrue(File(gameNativeDirectory, "liblwjgl_opengl.so").isFile)
    }

}
