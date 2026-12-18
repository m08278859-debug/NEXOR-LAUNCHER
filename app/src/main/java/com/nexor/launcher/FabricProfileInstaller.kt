package com.nexor.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

data class FabricInstallResult(
    val minecraftVersion: String,
    val loaderVersion: String,
    val profileId: String,
    val downloadedLibraries: Int,
    val instanceDirectory: File
)

/**
 * Installs a Fabric client profile using the official Fabric Meta profile JSON.
 * This prepares metadata, libraries and an isolated game directory; it does not
 * itself execute Minecraft or provide Android LWJGL/GLFW compatibility.
 */
object FabricProfileInstaller {
    private const val META = "https://meta.fabricmc.net/v2"
    private const val MAX_PROFILE_BYTES = 8 * 1024 * 1024
    private const val MAX_LIBRARY_BYTES = 256L * 1024L * 1024L

    suspend fun install(
        minecraftVersion: String,
        gameDirectory: File,
        onProgress: suspend (String) -> Unit = {}
    ): FabricInstallResult = withContext(Dispatchers.IO) {
        require(minecraftVersion.matches(Regex("[A-Za-z0-9._-]{1,80}"))) {
            "Недопустимая версия Minecraft"
        }
        val root = gameDirectory.canonicalFile
        val baseVersionDirectory = safeChild(File(root, "versions"), minecraftVersion)
        val baseMetadataFile = safeChild(baseVersionDirectory, "$minecraftVersion.effective.json")
        val baseClientJar = safeChild(baseVersionDirectory, "$minecraftVersion.jar")
        check(baseMetadataFile.isFile && baseClientJar.isFile) {
            "Сначала установи Minecraft $minecraftVersion на вкладке «Версии»."
        }
        val baseMetadata = JSONObject(baseMetadataFile.readText(Charsets.UTF_8))

        onProgress("Получаем совместимые версии Fabric для Minecraft $minecraftVersion…")
        val loaderVersions = JSONArray(
            fetchText("$META/versions/loader/${encode(minecraftVersion)}")
        )
        val selectedLoader = (0 until loaderVersions.length())
            .mapNotNull { loaderVersions.optJSONObject(it) }
            .firstOrNull { it.optJSONObject("loader")?.optBoolean("stable", false) == true }
            ?: (0 until loaderVersions.length())
                .mapNotNull { loaderVersions.optJSONObject(it) }
                .firstOrNull()
            ?: throw IllegalStateException("Fabric не поддерживает Minecraft $minecraftVersion")

        val loaderInfo = selectedLoader.getJSONObject("loader")
        val loaderVersion = loaderInfo.getString("version")
        require(loaderVersion.matches(Regex("[A-Za-z0-9.+_-]{1,80}"))) {
            "Fabric вернул некорректный номер версии"
        }
        val profileUrl = "$META/versions/loader/${encode(minecraftVersion)}/${encode(loaderVersion)}/profile/json"
        onProgress("Загружаем профиль Fabric $loaderVersion…")
        val profile = JSONObject(fetchText(profileUrl))
        require(profile.optString("inheritsFrom") == minecraftVersion) {
            "Профиль Fabric относится к другой версии Minecraft"
        }
        require(profile.optString("mainClass").startsWith("net.fabricmc.loader.")) {
            "В профиле Fabric отсутствует ожидаемый клиентский main class"
        }

        val profileId = "fabric-loader-${loaderVersion.replace('+', '_')}-$minecraftVersion"
        require(profileId.matches(Regex("[A-Za-z0-9._-]{1,120}"))) {
            "Не удалось сформировать ID профиля Fabric"
        }
        val profileDirectory = safeChild(File(root, "versions"), profileId)
        check(profileDirectory.mkdirs() || profileDirectory.isDirectory) {
            "Не удалось создать каталог профиля Fabric"
        }

        val merged = VersionMetadataResolver.mergeLauncherProfile(baseMetadata, profile)
        merged.put("id", profileId)
        merged.put("inheritsFrom", minecraftVersion)
        val requiredJava = merged.optJSONObject("javaVersion")?.optInt("majorVersion") ?: 8
        require(requiredJava in 8..99) { "В профиле Fabric указана некорректная версия Java" }

        val profileLibraries = profile.optJSONArray("libraries") ?: JSONArray()
        var downloaded = 0
        for (index in 0 until profileLibraries.length()) {
            val library = profileLibraries.optJSONObject(index) ?: continue
            if (!MojangRuleEvaluator.isAllowed(library.optJSONArray("rules"))) continue
            val artifact = libraryArtifact(library) ?: continue
            val destination = safeChild(File(root, "libraries"), artifact.path)
            if (!matchesIntegrity(destination, artifact)) {
                onProgress("Устанавливаем библиотеку Fabric ${index + 1}/${profileLibraries.length()}…")
                downloadTo(artifact, destination)
                downloaded++
            }
        }

        val installedClient = safeChild(profileDirectory, "$profileId.jar")
        if (!installedClient.isFile || installedClient.length() != baseClientJar.length()) {
            baseClientJar.copyTo(installedClient, overwrite = true)
        }
        val rawProfile = JSONObject(profile.toString()).put("id", profileId)
        File(profileDirectory, "$profileId.json").writeText(rawProfile.toString(2), Charsets.UTF_8)
        File(profileDirectory, "$profileId.effective.json").writeText(merged.toString(2), Charsets.UTF_8)

        val instanceDirectory = safeChild(
            File(root, "profiles"),
            "$minecraftVersion/fabric"
        )
        check(instanceDirectory.mkdirs() || instanceDirectory.isDirectory) {
            "Не удалось создать папку игрового профиля"
        }
        onProgress("Профиль Fabric $loaderVersion готов. Загружено библиотек: $downloaded.")
        FabricInstallResult(
            minecraftVersion = minecraftVersion,
            loaderVersion = loaderVersion,
            profileId = profileId,
            downloadedLibraries = downloaded,
            instanceDirectory = instanceDirectory
        )
    }

    fun findInstalledProfile(minecraftVersion: String, gameDirectory: File): String? {
        if (!minecraftVersion.matches(Regex("[A-Za-z0-9._-]{1,80}"))) return null
        val versionsDirectory = File(gameDirectory, "versions")
        return versionsDirectory.listFiles()
            .orEmpty()
            .filter { it.isDirectory && it.name.startsWith("fabric-loader-") && it.name.endsWith("-$minecraftVersion") }
            .sortedByDescending { it.name }
            .firstOrNull { directory ->
                val metadataFile = File(directory, "${directory.name}.effective.json")
                metadataFile.isFile && runCatching {
                    JSONObject(metadataFile.readText(Charsets.UTF_8)).optString("inheritsFrom") == minecraftVersion
                }.getOrDefault(false)
            }?.name
    }

    private data class Artifact(
        val url: String,
        val path: String,
        val sha1: String?,
        val sha256: String?,
        val sha512: String?,
        val size: Long?
    )

    private val allowedMavenHosts = setOf(
        "maven.fabricmc.net",
        "repo.maven.apache.org",
        "repo1.maven.org",
        "libraries.minecraft.net"
    )

    private fun libraryArtifact(library: JSONObject): Artifact? {
        val download = library.optJSONObject("downloads")?.optJSONObject("artifact")
        if (download != null) {
            val address = download.optString("url")
            val path = download.optString("path")
            if (address.startsWith("https://") && path.isNotBlank()) {
                return Artifact(
                    url = address,
                    path = path,
                    sha1 = optionalHash(download, "sha1", 40),
                    sha256 = optionalHash(download, "sha256", 64),
                    sha512 = optionalHash(download, "sha512", 128),
                    size = download.optLong("size", -1L).takeIf { it > 0 }
                )
            }
        }

        val coordinate = library.optString("name")
        val coordinateAndExtension = coordinate.split('@', limit = 2)
        val parts = coordinateAndExtension[0].split(':')
        if (parts.size !in 3..4) return null
        val group = parts[0]
        val name = parts[1]
        val version = parts[2]
        val classifier = parts.getOrNull(3).orEmpty()
        if (listOf(group, name, version).any {
                it.isBlank() || it.contains("..") || it.contains('/') || it.contains('\\')
            }
        ) return null
        val extension = coordinateAndExtension.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "jar"
        if (!extension.matches(Regex("[A-Za-z0-9]{1,10}"))) return null
        val classifierSuffix = if (classifier.isBlank()) "" else "-$classifier"
        val fileName = "$name-$version$classifierSuffix.$extension"
        val relativePath = "${group.replace('.', '/')}/$name/$version/$fileName"
        val base = library.optString("url").ifBlank {
            if (group.startsWith("net.fabricmc.")) "https://maven.fabricmc.net/"
            else "https://repo.maven.apache.org/maven2/"
        }
        if (!base.startsWith("https://")) return null
        return Artifact(
            url = base.trimEnd('/') + "/" + relativePath,
            path = relativePath,
            sha1 = optionalHash(library, "sha1", 40),
            sha256 = optionalHash(library, "sha256", 64),
            sha512 = optionalHash(library, "sha512", 128),
            size = library.optLong("size", -1L).takeIf { it > 0 }
        )
    }

    private fun optionalHash(json: JSONObject, field: String, expectedLength: Int): String? {
        val value = json.optString(field).takeIf { it.isNotBlank() } ?: return null
        require(value.matches(Regex("[a-fA-F0-9]{$expectedLength}"))) {
            "Некорректная контрольная сумма $field в метаданных Fabric"
        }
        return value.lowercase()
    }

    private fun matchesIntegrity(file: File, artifact: Artifact): Boolean {
        if (!file.isFile) return false
        if (artifact.size != null && file.length() != artifact.size) return false
        if (artifact.sha1 != null && hash(file, "SHA-1") != artifact.sha1) return false
        if (artifact.sha256 != null && hash(file, "SHA-256") != artifact.sha256) return false
        if (artifact.sha512 != null && hash(file, "SHA-512") != artifact.sha512) return false
        return true
    }

    private fun downloadTo(artifact: Artifact, destination: File) {
        val uri = URL(artifact.url)
        require(uri.protocol == "https" && uri.host in allowedMavenHosts) {
            "Хост библиотеки Fabric не входит в список доверенных Maven-репозиториев"
        }
        destination.parentFile?.let {
            check(it.mkdirs() || it.isDirectory) { "Не удалось создать папку библиотеки" }
        }
        if (matchesIntegrity(destination, artifact)) return

        val temporary = File(destination.parentFile, destination.name + ".part")
        val connection = (uri.openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.7.0 (Android)")
        }
        try {
            val status = connection.responseCode
            check(status in 200..299) { "Не удалось скачать библиотеку: HTTP $status" }
            val finalUrl = connection.url
            check(finalUrl.protocol == "https" && finalUrl.host in allowedMavenHosts) {
                "Сервер библиотеки перенаправил загрузку на неизвестный хост"
            }
            val declared = connection.contentLengthLong
            require(declared <= MAX_LIBRARY_BYTES) { "Библиотека слишком большая" }
            if (artifact.size != null && declared >= 0) {
                require(declared == artifact.size) { "Размер библиотеки не совпадает с метаданными" }
            }
            val digest1 = artifact.sha1?.let { MessageDigest.getInstance("SHA-1") }
            val digest256 = artifact.sha256?.let { MessageDigest.getInstance("SHA-256") }
            val digest512 = artifact.sha512?.let { MessageDigest.getInstance("SHA-512") }
            var total = 0L
            connection.inputStream.use { input ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_LIBRARY_BYTES) { "Библиотека превышает лимит размера" }
                        digest1?.update(buffer, 0, count)
                        digest256?.update(buffer, 0, count)
                        digest512?.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (artifact.size != null) {
                check(total == artifact.size) { "Размер библиотеки не совпадает с метаданными" }
            }
            fun hex(digest: MessageDigest?): String? =
                digest?.digest()?.joinToString("") { "%02x".format(it) }
            check(artifact.sha1 == null || hex(digest1) == artifact.sha1) {
                "Проверка SHA-1 библиотеки Fabric не пройдена"
            }
            check(artifact.sha256 == null || hex(digest256) == artifact.sha256) {
                "Проверка SHA-256 библиотеки Fabric не пройдена"
            }
            check(artifact.sha512 == null || hex(digest512) == artifact.sha512) {
                "Проверка SHA-512 библиотеки Fabric не пройдена"
            }
            if (destination.exists()) check(destination.delete()) { "Не удалось заменить старую библиотеку" }
            check(temporary.renameTo(destination)) { "Не удалось сохранить библиотеку" }
        } finally {
            connection.disconnect()
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun hash(file: File, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm)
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

    private fun fetchText(address: String): String {
        require(address.startsWith("$META/")) { "Недопустимый адрес Fabric Meta" }
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.7.0 (Android)")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            check(status in 200..299) { "Fabric Meta вернул HTTP $status" }
            check(connection.url.protocol == "https" && connection.url.host == "meta.fabricmc.net") {
                "Неожиданный адрес ответа Fabric Meta"
            }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_PROFILE_BYTES) { "Ответ Fabric Meta слишком большой" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun safeChild(parent: File, relative: String): File {
        val canonicalRoot = parent.canonicalFile
        val child = File(canonicalRoot, relative).canonicalFile
        require(child.path.startsWith(canonicalRoot.path + File.separator)) {
            "Путь профиля выходит за пределы папки Minecraft"
        }
        return child
    }


    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
