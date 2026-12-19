package com.nexor.launcher

import org.json.JSONObject
import java.io.File

/**
 * Finds complete vanilla Minecraft installations. A version is considered
 * installed only when its effective metadata exists and belongs to that ID.
 */
object InstalledMinecraftVersions {
    fun list(gameDirectory: File): List<String> {
        val root = File(gameDirectory, "versions")
        return root.listFiles()
            .orEmpty()
            .asSequence()
            .filter { it.isDirectory && it.name.matches(Regex("[A-Za-z0-9._-]{1,80}")) }
            .filter { directory ->
                val metadata = File(directory, "${directory.name}.effective.json")
                metadata.isFile && runCatching {
                    JSONObject(metadata.readText(Charsets.UTF_8)).optString("id") == directory.name
                }.getOrDefault(false)
            }
            .map { it.name }
            .sortedWith(compareByDescending<String> { it })
            .toList()
    }
}
