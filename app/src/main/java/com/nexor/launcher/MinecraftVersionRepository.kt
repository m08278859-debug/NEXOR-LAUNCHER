package com.nexor.launcher

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MinecraftVersion(
    val id: String,
    val type: String,
    val releaseTime: String,
    val metadataUrl: String
)

data class MinecraftManifest(
    val latestRelease: String?,
    val latestSnapshot: String?,
    val versions: List<MinecraftVersion>
)

object MinecraftVersionRepository {
    private const val MANIFEST_URL =
        "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

    suspend fun fetchManifest(): MinecraftManifest = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(MANIFEST_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 20_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "NEXOR-Launcher/0.1.0")
            }
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw IOException("Сервер вернул HTTP $responseCode")
            }
            val response = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(response)
            val latest = root.optJSONObject("latest")
            val versionsArray = root.getJSONArray("versions")
            val versions = buildList {
                for (index in 0 until versionsArray.length()) {
                    val item = versionsArray.getJSONObject(index)
                    add(
                        MinecraftVersion(
                            id = item.getString("id"),
                            type = item.optString("type", "unknown"),
                            releaseTime = item.optString("releaseTime", ""),
                            metadataUrl = item.getString("url")
                        )
                    )
                }
            }
            MinecraftManifest(
                latestRelease = latest?.optString("release")?.takeIf { !it.isNullOrBlank() },
                latestSnapshot = latest?.optString("snapshot")?.takeIf { !it.isNullOrBlank() },
                versions = versions
            )
        } catch (error: Exception) {
            if (error is IOException) throw error
            throw IOException("Не удалось прочитать список версий Minecraft", error)
        } finally {
            connection?.disconnect()
        }
    }
}
