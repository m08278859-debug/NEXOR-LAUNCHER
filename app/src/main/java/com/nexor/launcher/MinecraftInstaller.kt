package com.nexor.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

data class InstallResult(
    val versionId: String,
    val versionDirectory: File,
    val installedClient: File,
    val downloadedAssets: Int,
    val downloadedLibraries: Int
)

/**
 * Downloads the official Java Edition version metadata, client jar, ordinary
 * Java libraries and indexed assets. Desktop native classifiers are deliberately
 * not extracted: Android needs its own compatible runtime and native bindings.
 */
class MinecraftInstaller {
    suspend fun install(
        version: MinecraftVersion,
        gameDirectory: File,
        onProgress: suspend (String) -> Unit
    ): InstallResult = withContext(Dispatchers.IO) {
        require(version.id.matches(Regex("[A-Za-z0-9._-]{1,80}"))) {
            "Invalid version identifier"
        }
        require(gameDirectory.mkdirs() || gameDirectory.isDirectory) {
            "Cannot create game directory"
        }

        val versionsDirectory = File(gameDirectory, "versions")
        val versionDirectory = File(versionsDirectory, version.id)
        check(versionDirectory.mkdirs() || versionDirectory.isDirectory) {
            "Cannot create version directory"
        }

        onProgress("Получаем описание Minecraft ${version.id}…")
        val versionJsonFile = File(versionDirectory, "${version.id}.json")
        downloadTo(version.url, versionJsonFile, null)
        val metadata = JSONObject(versionJsonFile.readText(Charsets.UTF_8))

        val clientInfo = metadata.optJSONObject("downloads")
            ?.optJSONObject("client")
            ?: throw IllegalStateException("This version has no downloadable client jar")
        val clientUrl = clientInfo.optString("url")
        require(clientUrl.startsWith("https://")) { "Invalid client download URL" }
        val clientJar = File(versionDirectory, "${version.id}.jar")
        onProgress("Загружаем клиент Minecraft…")
        downloadTo(clientUrl, clientJar, clientInfo.optString("sha1").takeIf { it.isNotBlank() })

        onProgress("Загружаем Java-библиотеки…")
        val libraryItems = metadata.optJSONArray("libraries")
        val libraryDownloads = mutableListOf<Pair<String, String?>>()
        if (libraryItems != null) {
            for (index in 0 until libraryItems.length()) {
                val library = libraryItems.getJSONObject(index)
                if (!isAllowedOnLinuxArm64(library.optJSONArray("rules"))) continue
                val artifact = library.optJSONObject("downloads")?.optJSONObject("artifact")
                if (artifact != null) {
                    val address = artifact.optString("url")
                    val relativePath = artifact.optString("path")
                    if (address.startsWith("https://") && relativePath.isNotBlank()) {
                        libraryDownloads.add(
                            address to artifact.optString("sha1").takeIf { it.isNotBlank() }
                                ?.let { "${relativePath}|${it}" }
                        )
                    }
                } else {
                    val fallback = legacyArtifact(library)
                    if (fallback != null) libraryDownloads.add(fallback)
                }
            }
        }

        val librariesDirectory = File(gameDirectory, "libraries")
        var libraryCount = 0
        val semaphore = Semaphore(4)
        coroutineScope {
            libraryDownloads.map { (address, metadataValue) ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val parts = metadataValue?.split('|', limit = 2)
                        if (parts != null && parts.size == 2) {
                            val target = safeChild(librariesDirectory, parts[0])
                            downloadTo(address, target, parts[1])
                            synchronized(this@MinecraftInstaller) { libraryCount++ }
                        }
                    }
                }
            }.awaitAll()
        }

        var downloadedAssets = 0
        val assetIndexInfo = metadata.optJSONObject("assetIndex")
        if (assetIndexInfo != null) {
            onProgress("Загружаем индекс ресурсов…")
            val assetIndexId = assetIndexInfo.optString("id").ifBlank {
                metadata.optString("assets", version.id)
            }
            val assetIndexUrl = assetIndexInfo.optString("url")
            require(assetIndexUrl.startsWith("https://")) { "Invalid asset index URL" }
            val indexFile = File(File(gameDirectory, "assets/indexes"), "$assetIndexId.json")
            downloadTo(
                assetIndexUrl,
                indexFile,
                assetIndexInfo.optString("sha1").takeIf { it.isNotBlank() }
            )
            val objects = JSONObject(indexFile.readText(Charsets.UTF_8)).optJSONObject("objects")
            if (objects != null) {
                val entries = mutableListOf<Pair<String, String>>()
                val keys = objects.keys()
                while (keys.hasNext()) {
                    val value = objects.getJSONObject(keys.next())
                    val hash = value.optString("hash")
                    if (hash.matches(Regex("[a-fA-F0-9]{40}"))) {
                        entries.add(hash to hash)
                    }
                }
                val counter = AtomicInteger(0)
                onProgress("Загружаем ресурсы: ${entries.size} файлов…")
                coroutineScope {
                    entries.map { (hash, _) ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                val target = File(
                                    File(gameDirectory, "assets/objects"),
                                    "${hash.substring(0, 2)}/$hash"
                                )
                                val address = "https://resources.download.minecraft.net/${hash.substring(0, 2)}/$hash"
                                downloadTo(address, target, hash)
                                val done = counter.incrementAndGet()
                                if (done == entries.size || done % 50 == 0) {
                                    onProgress("Ресурсы: $done / ${entries.size}")
                                }
                            }
                        }
                    }.awaitAll()
                }
                downloadedAssets = entries.size
            }
        }

        onProgress("Файлы версии ${version.id} загружены и проверены.")
        InstallResult(
            versionId = version.id,
            versionDirectory = versionDirectory,
            installedClient = clientJar,
            downloadedAssets = downloadedAssets,
            downloadedLibraries = libraryCount
        )
    }

    private fun isAllowedOnLinuxArm64(rules: org.json.JSONArray?): Boolean {
        if (rules == null) return true
        var allowed = false
        for (index in 0 until rules.length()) {
            val rule = rules.getJSONObject(index)
            val os = rule.optJSONObject("os")
            val osName = os?.optString("name")
            val arch = os?.optString("arch")
            val osMatches = osName == null || osName == "linux"
            val archMatches = arch == null ||
                Regex(arch).matches("aarch64") ||
                Regex(arch).matches("arm64")
            val features = rule.optJSONObject("features")
            val featuresMatch = features == null || features.length() == 0
            if (osMatches && archMatches && featuresMatch) {
                allowed = rule.optString("action") == "allow"
            }
        }
        return allowed
    }

    private fun legacyArtifact(library: JSONObject): Pair<String, String?>? {
        val coordinate = library.optString("name")
        val parts = coordinate.split(':')
        if (parts.size < 3) return null
        val groupPath = parts[0].replace('.', '/')
        val artifact = parts[1]
        val version = parts[2]
        val classifier = parts.getOrNull(3)?.let { "-$it" } ?: ""
        val fileName = "$artifact-$version$classifier.jar"
        val relativePath = "$groupPath/$artifact/$version/$fileName"
        val base = library.optString("url", "https://libraries.minecraft.net/")
        val address = base.trimEnd('/') + "/" + relativePath
        return address to "${relativePath}|"
    }

    private fun safeChild(parent: File, relativePath: String): File {
        val root = parent.canonicalFile
        val target = File(root, relativePath).canonicalFile
        require(target.path.startsWith(root.path + File.separator)) {
            "Unsafe download path in version metadata"
        }
        return target
    }

    private fun downloadTo(address: String, destination: File, expectedSha1: String?) {
        require(address.startsWith("https://")) { "Only HTTPS downloads are allowed" }
        destination.parentFile?.let {
            check(it.mkdirs() || it.isDirectory) { "Cannot create download directory" }
        }
        if (destination.isFile && (expectedSha1 == null || sha1(destination) == expectedSha1.lowercase())) {
            return
        }

        val temporary = File(destination.parentFile, destination.name + ".part")
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.1 (Android)")
            instanceFollowRedirects = true
        }
        try {
            val status = connection.responseCode
            check(status in 200..299) { "Download failed: HTTP $status" }
            connection.inputStream.use { input ->
                temporary.outputStream().buffered().use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            }
            if (expectedSha1 != null) {
                check(sha1(temporary) == expectedSha1.lowercase()) {
                    "SHA-1 verification failed for ${destination.name}"
                }
            }
            if (destination.exists()) check(destination.delete()) { "Cannot replace existing file" }
            check(temporary.renameTo(destination)) { "Cannot finish download: ${destination.name}" }
        } finally {
            connection.disconnect()
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun sha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
