package com.nexor.launcher

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Resolves Mojang's version inheritance before the installer processes libraries,
 * assets and launch arguments. The raw official metadata files remain untouched.
 */
internal object VersionMetadataResolver {
    private const val MAX_INHERITANCE_DEPTH = 12

    suspend fun resolve(
        selectedVersion: MinecraftVersion,
        selectedMetadata: JSONObject,
        gameDirectory: File
    ): JSONObject {
        val parentId = selectedMetadata.optString("inheritsFrom")
        if (parentId.isBlank()) return JSONObject(selectedMetadata.toString())
        val versions = MojangVersionCatalog.load().associateBy { it.id }
        val visited = linkedSetOf<String>()
        return resolveRecursive(
            version = selectedVersion,
            metadata = selectedMetadata,
            versions = versions,
            visited = visited,
            gameDirectory = gameDirectory,
            depth = 0
        )
    }

    private suspend fun resolveRecursive(
        version: MinecraftVersion,
        metadata: JSONObject,
        versions: Map<String, MinecraftVersion>,
        visited: MutableSet<String>,
        gameDirectory: File,
        depth: Int
    ): JSONObject {
        require(depth <= MAX_INHERITANCE_DEPTH) { "Minecraft version inheritance is too deep" }
        require(visited.add(version.id)) { "Circular Minecraft version inheritance: ${version.id}" }

        val parentId = metadata.optString("inheritsFrom").takeIf { it.isNotBlank() }
            ?: return JSONObject(metadata.toString())
        require(parentId.matches(Regex("[A-Za-z0-9._-]{1,80}"))) {
            "Invalid inherited Minecraft version identifier"
        }
        val parentVersion = versions[parentId]
            ?: throw IllegalStateException("Inherited Minecraft version $parentId is missing from Mojang manifest")
        require(parentVersion.url.startsWith("https://")) { "Inherited metadata must use HTTPS" }

        val parentDirectory = File(File(gameDirectory, "versions"), parentId)
        check(parentDirectory.mkdirs() || parentDirectory.isDirectory) {
            "Cannot create inherited version directory"
        }
        val parentFile = File(parentDirectory, "$parentId.json")
        val parentMetadata = JSONObject(
            MojangVersionCatalog.readText(parentVersion.url, parentVersion.sha1)
        )
        parentFile.writeText(parentMetadata.toString(2), Charsets.UTF_8)

        val resolvedParent = resolveRecursive(
            version = parentVersion,
            metadata = parentMetadata,
            versions = versions,
            visited = visited,
            gameDirectory = gameDirectory,
            depth = depth + 1
        )
        return mergeLauncherProfile(resolvedParent, metadata)
    }

    internal fun mergeLauncherProfile(parent: JSONObject, child: JSONObject): JSONObject {
        val result = JSONObject(parent.toString())
        val keys = child.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val childValue = child.get(key)
            when (key) {
                "libraries" -> result.put(
                    key,
                    mergeLibraries(result.optJSONArray(key), child.optJSONArray(key))
                )
                "arguments" -> result.put(
                    key,
                    mergeArguments(result.optJSONObject(key), child.optJSONObject(key))
                )
                "downloads" -> result.put(
                    key,
                    mergeObjects(result.optJSONObject(key), child.optJSONObject(key))
                )
                else -> result.put(key, childValue)
            }
        }
        return result
    }

    private fun mergeObjects(parent: JSONObject?, child: JSONObject?): JSONObject {
        val result = if (parent == null) JSONObject() else JSONObject(parent.toString())
        if (child == null) return result
        val keys = child.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result.put(key, child.get(key))
        }
        return result
    }

    private fun mergeArguments(parent: JSONObject?, child: JSONObject?): JSONObject {
        if (parent == null) return child?.let { JSONObject(it.toString()) } ?: JSONObject()
        if (child == null) return JSONObject(parent.toString())
        val result = JSONObject(parent.toString())
        val keys = child.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val parentArray = result.optJSONArray(key)
            val childArray = child.optJSONArray(key)
            if (parentArray != null && childArray != null) {
                val combined = JSONArray()
                for (index in 0 until parentArray.length()) combined.put(parentArray.get(index))
                for (index in 0 until childArray.length()) combined.put(childArray.get(index))
                result.put(key, combined)
            } else {
                result.put(key, child.get(key))
            }
        }
        return result
    }

    private fun mergeLibraries(parent: JSONArray?, child: JSONArray?): JSONArray {
        val ordered = LinkedHashMap<String, JSONObject>()
        fun addAll(source: JSONArray?) {
            if (source == null) return
            for (index in 0 until source.length()) {
                val library = source.optJSONObject(index) ?: continue
                val name = library.optString("name").ifBlank { "unnamed-$index" }
                ordered[name] = JSONObject(library.toString())
            }
        }
        addAll(parent)
        addAll(child)
        val result = JSONArray()
        ordered.values.forEach { result.put(it) }
        return result
    }
}
