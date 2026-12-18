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
import java.util.Locale

data class QuiltInstallResult(
    val minecraftVersion: String,
    val loaderVersion: String,
    val profileId: String,
    val downloadedLibraries: Int,
    val instanceDirectory: File
)

/**
 * Installs a Quilt client profile using the official Quilt Meta v3 profile.
 * The profile and libraries are prepared in the launcher's private instance.
 */
object QuiltProfileInstaller {
    private const val META = "https://meta.quiltmc.org/v3"
    private const val MAX_METADATA_BYTES = 8 * 1024 * 1024
    private const val MAX_LIBRARY_BYTES = 256L * 1024L * 1024L
    private val allowedMavenHosts = setOf(
        "maven.quiltmc.org",
        "repo.maven.apache.org",
        "repo1.maven.org",
        "libraries.minecraft.net",
        "maven.fabricmc.net"
    )

    suspend fun install(
        minecraftVersion: String,
        gameDirectory: File,
        onProgress: suspend (String) -> Unit = {}
    ): QuiltInstallResult = withContext(Dispatchers.IO) {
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

        onProgress("Получаем версии Quilt для Minecraft $minecraftVersion…")
        val versions = JSONArray(
            fetchText("$META/versions/loader/${encode(minecraftVersion)}")
        )
        val selected = (0 until versions.length())
            .mapNotNull { versions.optJSONObject(it) }
            .firstOrNull { it.optBoolean("stable", false) }
            ?: (0 until versions.length())
                .mapNotNull { versions.optJSONObject(it) }
                .firstOrNull()
            ?: throw IllegalStateException("Quilt не поддерживает Minecraft $minecraftVersion")

        val loaderVersion = selected.optString("version").ifBlank {
            selected.optJSONObject("loader")?.optString("version").orEmpty()
        }
        require(loaderVersion.matches(Regex("[A-Za-z0-9.+_-]{1,80}"))) {
            "Quilt Meta вернул некорректный номер версии"
        }

        onProgress("Загружаем профиль Quilt $loaderVersion…")
        val profileUrl = "$META/versions/loader/${encode(minecraftVersion)}/${encode(loaderVersion)}/profile/json"
        val profile = JSONObject(fetchText(profileUrl))
        require(profile.optString("inheritsFrom") == minecraftVersion) {
            "Профиль Quilt относится к другой версии Minecraft"
        }
        require(profile.optString("mainClass").startsWith("org.quiltmc.")) {
            "В профиле Quilt отсутствует ожидаемый клиентский main class"
        }

        val profileId = profile.optString("id").ifBlank {
            "quilt-loader-$loaderVersion-$minecraftVersion"
        }
        require(profileId.matches(Regex("[A-Za-z0-9._-]{1,120}"))) {
            "Quilt вернул некорректный ID профиля"
        }

        val profileDirectory = safeChild(File(root, "versions"), profileId)
        check(profileDirectory.mkdirs() || profileDirectory.isDirectory) {
            "Не удалось создать каталог профиля Quilt"
        }

        val merged = VersionMetadataResolver.mergeLauncherProfile(baseMetadata, profile)
        merged.put("id", profileId)
        merged.put("inheritsFrom", minecraftVersion)
        val requiredJava = merged.optJSONObject("javaVersion")?.optInt("majorVersion") ?: 8
        require(requiredJava in 8..99) { "В профиле Quilt указана некорректная версия Java" }

        val libraries = profile.optJSONArray("libraries") ?: JSONArray()
        var downloaded = 0
        for (index in 0 until libraries.length()) {
            val library = libraries.optJSONObject(index) ?: continue
            if (!MojangRuleEvaluator.isAllowed(library.optJSONArray("rules"))) continue
            val artifact = artifactFor(library) ?: continue
            val destination = safeChild(File(root, "libraries"), artifact.relativePath)
            if (!matchesIntegrity(destination, artifact)) {
                onProgress("Устанавливаем библиотеку Quilt ${index + 1}/${libraries.length()}…")
                downloadArtifact(artifact, destination)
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

        val instanceDirectory = safeChild(File(root, "profiles"), "$minecraftVersion/quilt")
        check(instanceDirectory.mkdirs() || instanceDirectory.isDirectory) {
            "Не удалось создать папку игрового профиля Quilt"
        }
        onProgress("Профиль Quilt $loaderVersion подготовлен. Загружено библиотек: $downloaded.")
        QuiltInstallResult(
            minecraftVersion = minecraftVersion,
            loaderVersion = loaderVersion,
            profileId = profileId,
            downloadedLibraries = downloaded,
            instanceDirectory = instanceDirectory
        )
    }

    fun findInstalledProfile(minecraftVersion: String, gameDirectory: File): String? {
        if (!minecraftVersion.matches(Regex("[A-Za-z0-9._-]{1,80}"))) return null
        return File(gameDirectory, "versions").listFiles()
            .orEmpty()
            .filter { it.isDirectory && it.name.startsWith("quilt-loader-") && it.name.endsWith("-$minecraftVersion") }
            .sortedByDescending { it.name }
            .firstOrNull { directory ->
                val metadataFile = File(directory, "${directory.name}.effective.json")
                metadataFile.isFile && runCatching {
                    JSONObject(metadataFile.readText(Charsets.UTF_8)).optString("inheritsFrom") == minecraftVersion &&
                        JSONObject(metadataFile.readText(Charsets.UTF_8)).optString("mainClass").startsWith("org.quiltmc.")
                }.getOrDefault(false)
            }?.name
    }

    internal data class MavenArtifact(
        val url: String,
        val relativePath: String,
        val expectedSize: Long?,
        val sha1: String?,
        val sha256: String?,
        val sha512: String?
    )

    internal fun mavenPath(coordinate: String): String? {
        val split = coordinate.split('@', limit = 2)
        val parts = split[0].split(':')
        if (parts.size !in 3..4) return null
        val group = parts[0]
        val artifact = parts[1]
        val version = parts[2]
        val classifier = parts.getOrNull(3).orEmpty()
        if (listOf(group, artifact, version).any {
                it.isBlank() || it.contains("..") || it.contains('/') || it.contains('\\')
            }) return null
        if (classifier.contains("..") || classifier.contains('/') || classifier.contains('\\')) return null
        val extension = split.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "jar"
        if (!extension.matches(Regex("[A-Za-z0-9]{1,10}"))) return null
        val suffix = if (classifier.isBlank()) "" else "-$classifier"
        val filename = "$artifact-$version$suffix.$extension"
        return "${group.replace('.', '/')}/$artifact/$version/$filename"
    }

    private fun artifactFor(library: JSONObject): MavenArtifact? {
        val downloads = library.optJSONObject("downloads")?.optJSONObject("artifact")
        val coordinate = library.optString("name")
        val path = downloads?.optString("path")?.takeIf { it.isNotBlank() }
            ?: mavenPath(coordinate)
            ?: return null
        val safePath = runCatching { safeRelativePath(path) }.getOrNull() ?: return null
        val defaultBase = when {
            coordinate.startsWith("com.mojang:") -> "https://libraries.minecraft.net/"
            coordinate.startsWith("net.fabricmc:") -> "https://maven.fabricmc.net/"
            else -> "https://maven.quiltmc.org/repository/release/"
        }
        val base = library.optString("url").ifBlank { defaultBase }
        val uri = URL(base.trimEnd('/') + "/" + safePath)
        require(uri.protocol == "https" && uri.host in allowedMavenHosts) {
            "Maven-репозиторий Quilt не входит в список разрешённых"
        }
        val size = downloads?.optLong("size", -1L)?.takeIf { it > 0 }
        return MavenArtifact(
            url = uri.toString(),
            relativePath = safePath,
            expectedSize = size,
            sha1 = optionalHash(downloads, "sha1", 40),
            sha256 = optionalHash(downloads, "sha256", 64),
            sha512 = optionalHash(downloads, "sha512", 128)
        )
    }

    internal fun safeRelativePathForTest(value: String): String = safeRelativePath(value)

    private fun safeRelativePath(value: String): String {
        require(value.isNotBlank() && !value.startsWith('/') && !value.startsWith('\\')) {
            "Недопустимый путь Maven-артефакта"
        }
        val segments = value.replace('\\', '/').split('/')
        require(segments.none { it.isBlank() || it == "." || it == ".." }) {
            "Путь Maven-артефакта выходит за каталог библиотек"
        }
        return segments.joinToString("/")
    }

    private fun optionalHash(json: JSONObject?, key: String, length: Int): String? {
        if (json == null) return null
        val value = json.optString(key).takeIf { it.isNotBlank() } ?: return null
        require(value.matches(Regex("[a-fA-F0-9]{$length}"))) {
            "Некорректная контрольная сумма $key в метаданных Quilt"
        }
        return value.lowercase(Locale.ROOT)
    }

    private fun matchesIntegrity(file: File, artifact: MavenArtifact): Boolean {
        if (!file.isFile) return false
        if (artifact.expectedSize != null && file.length() != artifact.expectedSize) return false
        if (artifact.sha1 != null && hash(file, "SHA-1") != artifact.sha1) return false
        if (artifact.sha256 != null && hash(file, "SHA-256") != artifact.sha256) return false
        if (artifact.sha512 != null && hash(file, "SHA-512") != artifact.sha512) return false
        return true
    }

    private fun downloadArtifact(artifact: MavenArtifact, destination: File) {
        destination.parentFile?.let {
            check(it.mkdirs() || it.isDirectory) { "Не удалось создать каталог библиотеки Quilt" }
        }
        if (matchesIntegrity(destination, artifact)) return
        val temporary = File(destination.parentFile, destination.name + ".part")
        val connection = (URL(artifact.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.9.4 (Android; Quilt profile installer)")
        }
        try {
            val status = connection.responseCode
            check(status in 200..299) { "Maven Quilt вернул HTTP $status" }
            val finalUrl = connection.url
            check(finalUrl.protocol == "https" && finalUrl.host in allowedMavenHosts) {
                "Сервер библиотеки перенаправил загрузку на неизвестный хост"
            }
            val length = connection.contentLengthLong
            require(length <= MAX_LIBRARY_BYTES) { "Библиотека Quilt слишком большая" }
            if (artifact.expectedSize != null && length >= 0) {
                require(length == artifact.expectedSize) { "Размер библиотеки Quilt не совпадает с метаданными" }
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
                        require(total <= MAX_LIBRARY_BYTES) { "Библиотека Quilt превышает лимит размера" }
                        digest1?.update(buffer, 0, count)
                        digest256?.update(buffer, 0, count)
                        digest512?.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (artifact.expectedSize != null) {
                check(total == artifact.expectedSize) { "Размер библиотеки Quilt не совпадает с метаданными" }
            }
            fun hex(digest: MessageDigest?): String? =
                digest?.digest()?.joinToString("") { "%02x".format(it) }
            check(artifact.sha1 == null || hex(digest1) == artifact.sha1) {
                "Проверка SHA-1 библиотеки Quilt не пройдена"
            }
            check(artifact.sha256 == null || hex(digest256) == artifact.sha256) {
                "Проверка SHA-256 библиотеки Quilt не пройдена"
            }
            check(artifact.sha512 == null || hex(digest512) == artifact.sha512) {
                "Проверка SHA-512 библиотеки Quilt не пройдена"
            }
            if (destination.exists()) check(destination.delete()) { "Не удалось заменить старую библиотеку Quilt" }
            check(temporary.renameTo(destination)) { "Не удалось сохранить библиотеку Quilt" }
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
        require(address.startsWith("$META/")) { "Недопустимый адрес Quilt Meta" }
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.9.4 (Android)")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            check(status in 200..299) { "Quilt Meta вернул HTTP $status" }
            check(connection.url.protocol == "https" && connection.url.host == "meta.quiltmc.org") {
                "Неожиданный адрес ответа Quilt Meta"
            }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_METADATA_BYTES) { "Ответ Quilt Meta слишком большой" }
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
            "Путь профиля Quilt выходит за пределы папки Minecraft"
        }
        return child
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
