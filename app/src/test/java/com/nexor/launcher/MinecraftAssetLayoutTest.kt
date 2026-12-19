package com.nexor.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MinecraftAssetLayoutTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun pre16VirtualAssetsUseCanonicalLegacyFolderRegardlessOfIndexName() {
        val game = temporaryFolder.newFolder("game")

        val virtualDirectory = MinecraftAssetLayout.legacyVirtualDirectory(game)
        val icon = MinecraftAssetLayout.legacyVirtualAssetFile(game, "icons/icon_16x16.png")

        assertEquals(
            File(game, "assets/virtual/legacy").canonicalPath,
            virtualDirectory.canonicalPath
        )
        assertEquals(
            File(game, "assets/virtual/legacy/icons/icon_16x16.png").canonicalPath,
            icon.canonicalPath
        )
    }

    @Test
    fun rejectsTraversalInLegacyVirtualAssetKeys() {
        val game = temporaryFolder.newFolder("game")

        val result = runCatching {
            MinecraftAssetLayout.legacyVirtualAssetFile(game, "../outside.txt")
        }

        assertTrue(result.isFailure)
    }
}
