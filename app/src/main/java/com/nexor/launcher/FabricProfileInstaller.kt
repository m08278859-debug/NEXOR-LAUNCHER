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
            if (!destination.isFile ||
                (artifact.sha1 != null && sha1(destination) != artifact.sha1.lowercase())
            ) {
                onProgress("Устанавливаем библиотеку Fabric ${index + 1}/${profileLibraries.length()}…")
                downloadTo(artifact.url, destination, artifact.sha1)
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

    private data class Artifact(val url: String, val path: String, val sha1: String?)

    private fun libraryArtifact(library: JSONObject): Artifact? {
        val download = library.optJSONObject("downloads")?.optJSONObject("artifact")
        if (download != null) {
            val address = download.optString("url")
            val path = download.optString("path")
            if (address.startsWith("https://") && path.isNotBlank()) {
                return Artifact(
                    address,
                    path,
                    download.optString("sha1").takeIf { it.matches(Regex("[a-fA-F0-9]{40}")) }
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
        return Artifact(base.trimEnd('/') + "/" + relativePath, relativePath, null)
    }

    private fun downloadTo(address: String, destination: File, expectedSha1: String?) {
        require(address.startsWith("https://")) { "Разрешены только HTTPS-загрузки" }
        destination.parentFile?.let {
            check(it.mkdirs() || it.isDirectory) { "Не удалось создать папку библиотеки" }
        }
        if (destination.isFile &&
            (expectedSha1 == null || sha1(destination).equals(expectedSha1, ignoreCase = true))
        ) return

        val temporary = File(destination.parentFile, destination.name + ".part")
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.7.0 (Android)")
        }
        try {
            val status = connection.responseCode
            check(status in 200..299) { "Не удалось скачать библиотеку: HTTP $status" }
            check(connection.url.protocol == "https") { "Загрузка библиотеки перенаправлена на HTTP" }
            val declared = connection.contentLengthLong
            require(declared <= MAX_LIBRARY_BYTES) { "Библиотека слишком большая" }
            connection.inputStream.use { input ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_LIBRARY_BYTES) { "Библиотека превышает лимит размера" }
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (expectedSha1 != null) {
                check(sha1(temporary).equals(expectedSha1, ignoreCase = true)) {
                    "Проверка SHA-1 библиотеки Fabric не пройдена"
                }
            }
            if (destination.exists()) check(destination.delete()) { "Не удалось заменить старую библиотеку" }
            check(temporary.renameTo(destination)) { "Не удалось сохранить библиотеку" }
        } finally {
            connection.disconnect()
            if (temporary.exists()) temporary.delete()
        }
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

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
