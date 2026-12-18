package com.nexor.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class MinecraftVersion(
    val id: String,
    val type: String,
    val url: String,
    val releaseTime: String
)

object MojangVersionCatalog {
    private const val MANIFEST_URL =
        "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

    suspend fun load(): List<MinecraftVersion> = withContext(Dispatchers.IO) {
        val root = JSONObject(readText(MANIFEST_URL))
        val entries = root.getJSONArray("versions")
        buildList(entries.length()) {
            for (index in 0 until entries.length()) {
                val item = entries.getJSONObject(index)
                add(
                    MinecraftVersion(
                        id = item.getString("id"),
                        type = item.optString("type", "unknown"),
                        url = item.getString("url"),
                        releaseTime = item.optString("releaseTime", "")
                    )
                )
            }
        }
    }

    internal fun readText(address: String): String {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.1 (Android)")
            instanceFollowRedirects = true
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IllegalStateException("HTTP $status while requesting metadata")
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
