package com.nexor.launcher

import java.io.File

/**
 * On-disk asset locations shared by old and modern Minecraft clients.
 *
 * The pre-1.6 asset index is named "pre-1.6", but its virtual files are read
 * from the literal assets/virtual/legacy directory by old game clients.
 */
internal object MinecraftAssetLayout {
    fun legacyVirtualDirectory(gameDirectory: File): File =
        File(File(gameDirectory, "assets"), "virtual/legacy")

    fun legacyVirtualAssetFile(gameDirectory: File, objectKey: String): File =
        safeChild(legacyVirtualDirectory(gameDirectory), objectKey)

    private fun safeChild(parent: File, relativePath: String): File {
        require(relativePath.isNotBlank()) { "Empty asset key" }
        val normalized = relativePath.replace('\\', '/')
        val segments = normalized.split('/')
        require(!normalized.startsWith('/') && segments.none { it.isBlank() || it == "." || it == ".." }) {
            "Unsafe asset key"
        }
        val root = parent.canonicalFile
        val target = File(root, normalized).canonicalFile
        require(target.path.startsWith(root.path + File.separator)) {
            "Asset key escapes legacy virtual directory"
        }
        return target
    }
}
