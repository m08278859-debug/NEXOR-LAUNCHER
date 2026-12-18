package com.nexor.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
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
    val downloadedLibraries: Int,
    val requiredJavaMajor: Int,
    val downloadedLoggingConfig: Boolean = false,
    val virtualizedAssets: Int = 0
)

private data class LibraryArtifact(val url: String, val path: String, val sha1: String?)

class MinecraftInstaller {
    suspend fun install(
        version: MinecraftVersion,
        gameDirectory: File,
        onProgress: suspend (String) -> Unit
    ): InstallResult = withContext(Dispatchers.IO) {
        require(version.id.matches(Regex("[A-Za-z0-9._-]{1,80}"))) { "Invalid version identifier" }
        check(gameDirectory.mkdirs() || gameDirectory.isDirectory) { "Cannot create game directory" }

        val versionDirectory = File(File(gameDirectory, "versions"), version.id)
        check(versionDirectory.mkdirs() || versionDirectory.isDirectory) { "Cannot create version directory" }

        onProgress("Получаем описание Minecraft ${version.id}…")
        val versionJsonFile = File(versionDirectory, "${version.id}.json")
        downloadTo(version.url, versionJsonFile, null)
        val rawMetadata = JSONObject(versionJsonFile.readText(Charsets.UTF_8))
        val metadata = VersionMetadataResolver.resolve(version, rawMetadata, gameDirectory)
        val effectiveMetadataFile = File(versionDirectory, "${version.id}.effective.json")
        effectiveMetadataFile.writeText(metadata.toString(2), Charsets.UTF_8)
        val requiredJavaMajor = metadata.optJSONObject("javaVersion")?.optInt("majorVersion") ?: 8
        require(requiredJavaMajor in 8..99) { "Invalid required Java major version" }

        val clientInfo = metadata.optJSONObject("downloads")?.optJSONObject("client")
            ?: throw IllegalStateException("У этой версии нет клиентского JAR для загрузки")
        val clientUrl = clientInfo.optString("url")
        require(clientUrl.startsWith("https://")) { "Invalid client download URL" }
        val clientJar = File(versionDirectory, "${version.id}.jar")
        onProgress("Загружаем клиент Minecraft…")
        downloadTo(clientUrl, clientJar, clientInfo.optString("sha1").takeIf { it.isNotBlank() })

        onProgress("Загружаем конфигурацию логирования…")
        val loggingConfig = metadata.optJSONObject("logging")?.optJSONObject("client")
        var downloadedLoggingConfig = false
        if (loggingConfig != null) {
            val fileInfo = loggingConfig.optJSONObject("file")
            if (fileInfo != null) {
                val configId = fileInfo.optString("id")
                require(configId.matches(Regex("[A-Za-z0-9._-]{1,120}"))) {
                    "Invalid logging configuration id"
                }
                val configUrl = fileInfo.optString("url")
                require(configUrl.startsWith("https://")) { "Invalid logging configuration URL" }
                val configFile = safeChild(File(gameDirectory, "assets/log_configs"), configId)
                downloadTo(
                    configUrl,
                    configFile,
                    fileInfo.optString("sha1").takeIf { it.isNotBlank() }
                )
                downloadedLoggingConfig = true
            }
        }

        onProgress("Загружаем Java-библиотеки…")
        val libraryItems = metadata.optJSONArray("libraries")
        val libraryDownloads = mutableListOf<LibraryArtifact>()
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
                            LibraryArtifact(
                                url = address,
                                path = relativePath,
                                sha1 = artifact.optString("sha1").takeIf { it.isNotBlank() }
                            )
                        )
                    }
                } else {
                    legacyArtifact(library)?.let { libraryDownloads.add(it) }
                }
            }
        }

        val librariesDirectory = File(gameDirectory, "libraries")
        val semaphore = Semaphore(4)
        val libraryCounter = AtomicInteger(0)
        libraryDownloads.chunked(4).forEach { batch ->
            coroutineScope {
                batch.map { artifact ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val target = safeChild(librariesDirectory, artifact.path)
                            downloadTo(artifact.url, target, artifact.sha1)
                            libraryCounter.incrementAndGet()
                        }
                    }
                }.awaitAll()
            }
        }

        var downloadedAssets = 0
        var virtualizedAssets = 0
        val assetIndexInfo = metadata.optJSONObject("assetIndex")
        if (assetIndexInfo != null) {
            onProgress("Загружаем индекс ресурсов…")
            val assetIndexId = assetIndexInfo.optString("id").ifBlank {
                metadata.optString("assets", version.id)
            }
            val assetIndexUrl = assetIndexInfo.optString("url")
            require(assetIndexUrl.startsWith("https://")) { "Invalid asset index URL" }
            require(assetIndexId.matches(Regex("[A-Za-z0-9._-]{1,120}"))) { "Invalid asset index id" }
            val indexFile = safeChild(File(gameDirectory, "assets/indexes"), "$assetIndexId.json")
            downloadTo(assetIndexUrl, indexFile, assetIndexInfo.optString("sha1").takeIf { it.isNotBlank() })

            val assetIndexMetadata = JSONObject(indexFile.readText(Charsets.UTF_8))
            val objects = assetIndexMetadata.optJSONObject("objects")
            if (objects != null) {
                val objectKeysByHash = LinkedHashMap<String, MutableList<String>>()
                val keys = objects.keys()
                while (keys.hasNext()) {
                    val objectKey = keys.next()
                    val hash = objects.getJSONObject(objectKey).optString("hash").lowercase()
                    if (hash.matches(Regex("[a-f0-9]{40}"))) {
                        objectKeysByHash.getOrPut(hash) { mutableListOf() }.add(objectKey)
                    }
                }
                val hashes = objectKeysByHash.keys.toList()
                val virtualAssets = assetIndexMetadata.optBoolean("virtual", false)
                val mappedResources = assetIndexMetadata.optBoolean("map_to_resources", false)
                val counter = AtomicInteger(0)
                val virtualCounter = AtomicInteger(0)
                onProgress("Загружаем ресурсы: ${hashes.size} файлов…")
                hashes.chunked(4).forEach { batch ->
                    coroutineScope {
                        batch.map { hash ->
                            async(Dispatchers.IO) {
                                semaphore.withPermit {
                                    val prefix = hash.substring(0, 2)
                                    val target = safeChild(File(gameDirectory, "assets/objects"), "$prefix/$hash")
                                    val address = "https://resources.download.minecraft.net/$prefix/$hash"
                                    downloadTo(address, target, hash)
                                    objectKeysByHash[hash].orEmpty().forEach { objectKey ->
                                        if (virtualAssets) {
                                            val alias = safeChild(
                                                File(gameDirectory, "assets/virtual/$assetIndexId"),
                                                objectKey
                                            )
                                            if (linkOrCopy(target, alias)) virtualCounter.incrementAndGet()
                                        }
                                        if (mappedResources) {
                                            val alias = safeChild(
                                                File(gameDirectory, "resources"),
                                                objectKey
                                            )
                                            if (linkOrCopy(target, alias)) virtualCounter.incrementAndGet()
                                        }
                                    }
                                    val done = counter.incrementAndGet()
                                    if (done == hashes.size || done % 50 == 0) {
                                        onProgress("Ресурсы: $done / ${hashes.size}")
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }
                downloadedAssets = hashes.size
                virtualizedAssets = virtualCounter.get()
            }
        }

        onProgress("Файлы версии ${version.id} загружены и проверены.")
        InstallResult(
            versionId = version.id,
            versionDirectory = versionDirectory,
            installedClient = clientJar,
            downloadedAssets = downloadedAssets,
            downloadedLibraries = libraryCounter.get(),
            requiredJavaMajor = requiredJavaMajor,
            downloadedLoggingConfig = downloadedLoggingConfig,
            virtualizedAssets = virtualizedAssets
        )
    }

    private fun isAllowedOnLinuxArm64(rules: JSONArray?): Boolean {
        if (rules == null) return true

        val osVersion = System.getProperty("os.version").orEmpty()
        val featureContext = mapOf(
            "is_demo_user" to false,
            "has_custom_resolution" to false
        )
        var allowed = false

        for (index in 0 until rules.length()) {
            val rule = rules.optJSONObject(index) ?: continue
            val os = rule.optJSONObject("os")
            val osName = os?.optString("name")?.takeIf { it.isNotBlank() }
            val archPattern = os?.optString("arch")?.takeIf { it.isNotBlank() }
            val versionPattern = os?.optString("version")?.takeIf { it.isNotBlank() }

            val osMatches = osName == null || osName == "linux"
            val archMatches = archPattern == null || runCatching {
                Regex(archPattern).matches("aarch64") || Regex(archPattern).matches("arm64")
            }.getOrDefault(false)
            val versionMatches = versionPattern == null || runCatching {
                Regex(versionPattern).matches(osVersion)
            }.getOrDefault(false)

            var featuresMatch = true
            val features = rule.optJSONObject("features")
            if (features != null) {
                val featureKeys = features.keys()
                while (featureKeys.hasNext()) {
                    val key = featureKeys.next()
                    val expected = features.optBoolean(key, false)
                    val actual = featureContext[key] ?: false
                    if (expected != actual) {
                        featuresMatch = false
                        break
                    }
                }
            }

            if (osMatches && archMatches && versionMatches && featuresMatch) {
                when (rule.optString("action")) {
                    "allow" -> allowed = true
                    "disallow" -> allowed = false
                }
            }
        }
        return allowed
    }

    private fun legacyArtifact(library: JSONObject): LibraryArtifact? {
        val parts = library.optString("name").split(':')
        if (parts.size < 3) return null
        val groupPath = parts[0].replace('.', '/')
        val artifact = parts[1]
        val version = parts[2]
        val classifierValue = parts.getOrNull(3)
        if (classifierValue?.startsWith("natives") == true) return null
        val classifier = classifierValue?.let { "-$it" } ?: ""
        val fileName = "$artifact-$version$classifier.jar"
        val relativePath = "$groupPath/$artifact/$version/$fileName"
        val base = library.optString("url", "https://libraries.minecraft.net/")
        val address = base.trimEnd('/') + "/" + relativePath
        if (!address.startsWith("https://")) return null
        return LibraryArtifact(address, relativePath, null)
    }

    private fun safeChild(parent: File, relativePath: String): File {
        val root = parent.canonicalFile
        val target = File(root, relativePath).canonicalFile
        require(target.path.startsWith(root.path + File.separator)) { "Unsafe path in version metadata" }
        return target
    }

    private fun downloadTo(address: String, destination: File, expectedSha1: String?) {
        require(address.startsWith("https://")) { "Only HTTPS downloads are allowed" }
        destination.parentFile?.let {
            check(it.mkdirs() || it.isDirectory) { "Cannot create download directory" }
        }
        if (destination.isFile && (expectedSha1 == null || sha1(destination) == expectedSha1.lowercase())) return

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
                    "SHA-1 verification failed: ${destination.name}"
                }
            }
            if (destination.exists()) check(destination.delete()) { "Cannot replace existing file" }
            check(temporary.renameTo(destination)) { "Cannot finish download: ${destination.name}" }
        } finally {
            connection.disconnect()
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun linkOrCopy(source: File, destination: File): Boolean {
        destination.parentFile?.let {
            check(it.mkdirs() || it.isDirectory) { "Cannot create asset alias directory" }
        }
        if (destination.exists()) return false
        return try {
            java.nio.file.Files.createLink(destination.toPath(), source.toPath())
            true
        } catch (_: Exception) {
            source.copyTo(destination, overwrite = false)
            true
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
