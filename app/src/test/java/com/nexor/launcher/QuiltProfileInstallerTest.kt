package com.nexor.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuiltProfileInstallerTest {
    @Test
    fun mapsMavenCoordinatesToSafeRelativeArtifactPath() {
        assertEquals(
            "org/quiltmc/quilt-loader/0.28.1/quilt-loader-0.28.1.jar",
            QuiltProfileInstaller.mavenPath("org.quiltmc:quilt-loader:0.28.1")
        )
        assertEquals(
            "org/quiltmc/quilt-mappings/1.20.1+build.2/quilt-mappings-1.20.1+build.2.jar",
            QuiltProfileInstaller.mavenPath("org.quiltmc:quilt-mappings:1.20.1+build.2")
        )
        assertEquals(
            "example/library/library/1.2/library-1.2-client.jar",
            QuiltProfileInstaller.mavenPath("example.library:library:1.2:client")
        )
    }

    @Test
    fun supportsExplicitArtifactExtensions() {
        assertEquals(
            "example/library/library/1.2/library-1.2.pom",
            QuiltProfileInstaller.mavenPath("example.library:library:1.2@pom")
        )
    }

    @Test
    fun rejectsTraversalAndMalformedCoordinates() {
        assertNull(QuiltProfileInstaller.mavenPath("example:../library:1.0"))
        assertNull(QuiltProfileInstaller.mavenPath("example.library:library:../1.0"))
        assertNull(QuiltProfileInstaller.mavenPath("example.library:library:1.0:../escape"))
        assertNull(QuiltProfileInstaller.mavenPath("not-a-maven-coordinate"))
        assertNull(QuiltProfileInstaller.mavenPath("example.library:library:1.0@../../zip"))
    }

    @Test
    fun safeRelativePathNormalizesWindowsSeparatorsAndRejectsTraversal() {
        assertEquals(
            "org/quiltmc/quilt-loader/1.0/quilt-loader-1.0.jar",
            QuiltProfileInstaller.safeRelativePathForTest("org\\quiltmc\\quilt-loader\\1.0\\quilt-loader-1.0.jar")
        )
        assertTrue(runCatching {
            QuiltProfileInstaller.safeRelativePathForTest("../outside.jar")
        }.isFailure)
        assertTrue(runCatching {
            QuiltProfileInstaller.safeRelativePathForTest("/absolute/path.jar")
        }.isFailure)
    }
}
