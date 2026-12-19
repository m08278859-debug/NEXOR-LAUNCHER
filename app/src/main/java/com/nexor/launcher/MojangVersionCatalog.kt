package com.nexor.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.io.ByteArrayOutputStream

data class MinecraftVersion(
    val id: String,
    val type: String,
    val url: String,
    val releaseTime: String,
    val sha1: String? = null
)

object MojangVersionCatalog {
    private const val MANIFEST_URL =
        "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

    suspend fun load(): List<MinecraftVersion> = withContext(Dispatchers.IO) {
        parseManifest(readText(MANIFEST_URL))
    }

    internal fun parseManifest(json: String): List<MinecraftVersion> {
        val root = JSONObject(json)
        val entries = root.getJSONArray("versions")
        return buildList(entries.length()) {
            for (index in 0 until entries.length()) {
                val item = entries.getJSONObject(index)
                val sha1 = item.optString("sha1").takeIf { it.matches(Regex("[a-fA-F0-9]{40}")) }
                add(
                    MinecraftVersion(
                        id = item.getString("id"),
                        type = item.optString("type", "unknown"),
                        url = item.getString("url"),
                        releaseTime = item.optString("releaseTime", ""),
                        sha1 = sha1?.lowercase()
                    )
                )
            }
        }
    }

    /** Human-readable development era. Mojang groups several historical eras under old_alpha. */
    internal fun eraLabel(version: MinecraftVersion): String = when {
        version.id.startsWith("rd-", ignoreCase = true) -> "Pre-Classic"
        version.id.startsWith("c0.", ignoreCase = true) -> "Classic"
        version.id.startsWith("in-", ignoreCase = true) -> "Indev"
        version.id.startsWith("inf-", ignoreCase = true) -> "Infdev"
        version.type == "old_beta" -> "Beta"
        version.type == "old_alpha" && version.id.startsWith("a", ignoreCase = true) -> "Alpha"
        version.type == "release" -> "Релиз"
        version.type == "snapshot" -> "Снимок"
        else -> version.type
    }

    private fun matchesEra(version: MinecraftVersion, filter: String): Boolean = when (filter) {
        "all" -> true
        "release" -> version.type == "release"
        "snapshot" -> version.type == "snapshot"
        "old_beta" -> version.type == "old_beta"
        "old_alpha" -> version.type == "old_alpha"
        "pre_classic" -> version.id.startsWith("rd-", ignoreCase = true)
        "classic" -> version.id.startsWith("c0.", ignoreCase = true)
        "indev" -> version.id.startsWith("in-", ignoreCase = true)
        "infdev" -> version.id.startsWith("inf-", ignoreCase = true)
        "alpha" -> version.type == "old_alpha" && version.id.startsWith("a", ignoreCase = true)
        else -> false
    }

    /** Search and chronological filters preserve every version in the official manifest. */
    internal fun filterVersions(
        versions: List<MinecraftVersion>,
        query: String,
        typeFilter: String = "all",
        oldestFirst: Boolean = false
    ): List<MinecraftVersion> {
        val normalizedQuery = query.trim()
        val matching = versions.filter { version ->
            matchesEra(version, typeFilter) &&
                (normalizedQuery.isEmpty() ||
                    version.id.contains(normalizedQuery, ignoreCase = true) ||
                    version.type.contains(normalizedQuery, ignoreCase = true) ||
                    eraLabel(version).contains(normalizedQuery, ignoreCase = true))
        }
        val dated = matching.filter { it.releaseTime.isNotBlank() }
        val undated = matching.filter { it.releaseTime.isBlank() }
        val chronological = if (oldestFirst) {
            dated.sortedBy { it.releaseTime }
        } else {
            dated.sortedByDescending { it.releaseTime }
        }
        return chronological + undated
    }

    internal fun readText(address: String, expectedSha1: String? = null): String {
        require(address.startsWith("https://")) { "Only HTTPS metadata URLs are allowed" }
        if (expectedSha1 != null) {
            require(expectedSha1.matches(Regex("[a-fA-F0-9]{40}"))) { "Invalid metadata SHA-1" }
        }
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
            val bytes = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(32 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    check(total <= 8 * 1024 * 1024) { "Minecraft metadata exceeds 8 MiB" }
                    bytes.write(buffer, 0, count)
                }
            }
            val data = bytes.toByteArray()
            if (expectedSha1 != null) {
                val actual = MessageDigest.getInstance("SHA-1")
                    .digest(data)
                    .joinToString("") { "%02x".format(it) }
                check(actual == expectedSha1.lowercase()) {
                    "Minecraft metadata SHA-1 verification failed"
                }
            }
            return data.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }
}
