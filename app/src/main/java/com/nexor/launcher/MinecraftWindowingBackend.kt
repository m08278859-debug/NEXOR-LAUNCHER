package com.nexor.launcher

import org.json.JSONObject

/** Rendering/window API generation requested by the selected official version metadata. */
internal enum class MinecraftWindowingBackend {
    LEGACY_LWJGL2,
    GLFW,
    SDL3,
    UNKNOWN
}

internal object MinecraftWindowingBackendDetector {
    fun detect(metadata: JSONObject): MinecraftWindowingBackend {
        val libraries = metadata.optJSONArray("libraries") ?: return MinecraftWindowingBackend.UNKNOWN
        val coordinates = (0 until libraries.length())
            .mapNotNull { libraries.optJSONObject(it)?.optString("name")?.substringBefore('@') }

        return when {
            coordinates.any { it.startsWith("org.lwjgl:lwjgl-sdl:") } ->
                MinecraftWindowingBackend.SDL3
            coordinates.any { it.startsWith("org.lwjgl:lwjgl-glfw:") } ->
                MinecraftWindowingBackend.GLFW
            coordinates.any { it.startsWith("org.lwjgl.lwjgl:lwjgl:") } ->
                MinecraftWindowingBackend.LEGACY_LWJGL2
            else -> MinecraftWindowingBackend.UNKNOWN
        }
    }
}
