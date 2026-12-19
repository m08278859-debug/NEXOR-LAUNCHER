package com.nexor.launcher

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

data class ModrinthProject(
    val projectId: String,
    val title: String,
    val description: String,
    val author: String,
    val downloads: Long,
    val slug: String,
    val iconUrl: String = ""
)

data class InstalledMod(
    val file: File,
    val enabled: Boolean,
    val sizeBytes: Long
)

data class ModInstallResult(
    val rootMod: InstalledMod,
    val installedMods: List<InstalledMod>
)

/**
 * Keeps each Minecraft-version/loader combination in an isolated mods folder.
 * The current launcher does not yet execute Fabric/Forge/Quilt/NeoForge, so these
 * files are staged here and are not loaded by vanilla Minecraft yet.
 */
object ModsStore {
    private val supportedLoaders = setOf("fabric", "forge", "neoforge", "quilt")
    private const val MAX_MOD_BYTES = 150L * 1024L * 1024L

    fun modsDirectory(
        gameDirectory: File,
        gameVersion: String,
        loader: String,
        packId: String? = null
    ): File {
        require(gameVersion.matches(Regex("[A-Za-z0-9._-]{1,80}"))) { "Недопустимая версия Minecraft" }
        require(loader in supportedLoaders) { "Неизвестный загрузчик модов" }
        if (packId != null) return ModpackStore.modsDirectory(gameDirectory, packId)
        val profilesRoot = File(gameDirectory, "profiles").canonicalFile
        val target = File(profilesRoot, "$gameVersion/$loader/mods").canonicalFile
        require(target.path.startsWith(profilesRoot.path + File.separator)) { "Путь к папке модов недопустим" }
        check(target.mkdirs() || target.isDirectory) { "Не удалось создать папку модов" }
        return target
    }

    fun list(
        gameDirectory: File,
        gameVersion: String,
        loader: String,
        packId: String? = null
    ): List<InstalledMod> {
        val directory = modsDirectory(gameDirectory, gameVersion, loader, packId)
        return directory.listFiles()
            .orEmpty()
            .filter { it.isFile && (it.name.endsWith(".jar", true) || it.name.endsWith(".jar.disabled", true)) }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
            .map { file ->
                InstalledMod(
                    file = file,
                    enabled = file.name.endsWith(".jar", true) && !file.name.endsWith(".jar.disabled", true),
                    sizeBytes = file.length()
                )
            }
    }

    fun importJar(
        input: InputStream,
        gameDirectory: File,
        gameVersion: String,
        loader: String,
        originalName: String,
        packId: String? = null
    ): InstalledMod {
        val directory = modsDirectory(gameDirectory, gameVersion, loader, packId)
        val fileName = safeJarName(originalName)
        val destination = uniqueDestination(directory, fileName)
        val temporary = File(directory, ".${destination.name}.part")
        try {
            copyLimited(input, temporary)
            verifyJar(temporary)
            check(temporary.renameTo(destination)) { "Не удалось сохранить мод" }
            return InstalledMod(destination, enabled = true, sizeBytes = destination.length())
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    fun setEnabled(mod: InstalledMod, enabled: Boolean): InstalledMod {
        val parent = mod.file.parentFile?.canonicalFile
            ?: throw IllegalArgumentException("Некорректный файл мода")
        val expectedRoot = parent.canonicalPath
        require(mod.file.canonicalFile.parent == expectedRoot) { "Файл мода находится вне папки профиля" }
        val currentName = mod.file.name
        val targetName = when {
            enabled && currentName.endsWith(".jar.disabled", true) -> currentName.dropLast(".disabled".length)
            !enabled && currentName.endsWith(".jar", true) -> "$currentName.disabled"
            else -> currentName
        }
        if (targetName == currentName) return mod
        val target = File(parent, targetName)
        check(!target.exists()) { "Файл с таким именем уже существует" }
        check(mod.file.renameTo(target)) { "Не удалось изменить состояние мода" }
        return InstalledMod(target, enabled, target.length())
    }

    fun remove(mod: InstalledMod) {
        val file = mod.file.canonicalFile
        val parent = file.parentFile?.canonicalFile
            ?: throw IllegalArgumentException("Некорректный файл мода")
        val isLegacyProfile = parent.name == "mods" &&
            parent.parentFile?.parentFile?.parentFile?.name == "profiles"
        val isNamedModpack = parent.name == "mods" &&
            parent.parentFile?.parentFile?.name == "modpacks"
        require(isLegacyProfile || isNamedModpack) {
            "Можно удалять только файлы из папки сборки mods"
        }
        check(file.isFile && file.delete()) { "Не удалось удалить мод" }
    }

    private fun safeJarName(value: String): String {
        val leaf = value.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._+() -]"), "_")
            .trim()
            .trim('.')
            .take(110)
        require(leaf.lowercase(Locale.ROOT).endsWith(".jar")) { "Можно добавлять только файлы .jar" }
        require(leaf.length > 4 && leaf != ".jar") { "Некорректное имя файла мода" }
        return leaf
    }

    private fun uniqueDestination(directory: File, fileName: String): File {
        val first = File(directory, fileName)
        if (!first.exists()) return first
        val stem = fileName.dropLast(4)
        for (index in 2..999) {
            val candidate = File(directory, "$stem ($index).jar")
            if (!candidate.exists()) return candidate
        }
        throw IllegalStateException("Слишком много файлов с одинаковым именем")
    }

    private fun copyLimited(input: InputStream, target: File): Long {
        var total = 0L
        BufferedInputStream(input).use { source ->
            FileOutputStream(target).buffered().use { output ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_MOD_BYTES) { "Файл превышает лимит 150 МБ" }
                    output.write(buffer, 0, count)
                }
            }
        }
        require(total > 0) { "Файл пуст" }
        return total
    }

    internal fun verifyJar(file: File) {
        require(file.isFile && file.length() in 1L..MAX_MOD_BYTES) { "Некорректный размер JAR-файла" }
        val hasEntries = runCatching {
            ZipFile(file).use { zip -> zip.entries().hasMoreElements() }
        }.getOrDefault(false)
        require(hasEntries) { "Файл повреждён или не является JAR-архивом" }
    }
}

object ModrinthApi {
    private const val API = "https://api.modrinth.com/v2"
    private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
    private const val MAX_MOD_BYTES = 150L * 1024L * 1024L

    fun search(
        query: String,
        gameVersion: String,
        loader: String,
        offset: Int = 0
    ): List<ModrinthProject> {
        val response = JSONObject(getText(buildSearchUrl(query, gameVersion, loader, offset)))
        val hits = response.optJSONArray("hits") ?: JSONArray()
        return buildList {
            for (index in 0 until hits.length()) {
                val hit = hits.optJSONObject(index) ?: continue
                val id = hit.optString("project_id")
                if (id.isBlank()) continue
                add(
                    ModrinthProject(
                        projectId = id,
                        title = hit.optString("title", "Без названия"),
                        description = hit.optString("description"),
                        author = hit.optString("author"),
                        downloads = hit.optLong("downloads"),
                        slug = hit.optString("slug"),
                        iconUrl = hit.optString("icon_url")
                    )
                )
            }
        }
    }

    /**
     * Kept pure and visible to unit tests so the facet/query/offset contract
     * can be checked without making a network request.
     */
    internal fun buildSearchUrl(
        query: String,
        gameVersion: String,
        loader: String,
        offset: Int = 0
    ): String {
        require(gameVersion.matches(Regex("[A-Za-z0-9._-]{1,80}"))) { "Недопустимая версия Minecraft" }
        require(loader in setOf("fabric", "forge", "neoforge", "quilt")) { "Неизвестный загрузчик" }
        require(offset in 0..100_000) { "Недопустимое смещение каталога" }
        val facets = JSONArray()
            .put(JSONArray().put("project_type:mod"))
            .put(JSONArray().put("versions:$gameVersion"))
            .put(JSONArray().put("categories:$loader"))
        val index = if (query.isBlank()) "downloads" else "relevance"
        val queryPart = if (query.isBlank()) "" else "&query=${encode(query.trim().take(80))}"
        return "$API/search?facets=${encode(facets.toString())}&limit=20&index=$index&offset=$offset$queryPart"
    }

    fun downloadAndInstall(
        project: ModrinthProject,
        gameDirectory: File,
        gameVersion: String,
        loader: String,
        onProgress: (String) -> Unit = {},
        packId: String? = null
    ): ModInstallResult {
        require(project.projectId.matches(Regex("[A-Za-z0-9]{4,64}"))) { "Некорректный ID проекта" }
        require(gameVersion.matches(Regex("[A-Za-z0-9._-]{1,80}"))) { "Недопустимая версия Minecraft" }
        require(loader in setOf("fabric", "forge", "neoforge", "quilt")) { "Неизвестный загрузчик" }

        val installed = mutableListOf<InstalledMod>()
        val installedByProject = linkedMapOf<String, InstalledMod>()
        val resolvingProjects = linkedSetOf<String>()
        val newlyCreatedFiles = mutableListOf<File>()

        fun installProject(projectId: String, preferredVersionId: String? = null): InstalledMod? {
            require(projectId.matches(Regex("[A-Za-z0-9]{4,64}"))) { "Некорректный ID зависимости Modrinth" }
            installedByProject[projectId]?.let { return it }
            // Cyclic dependency edges do not trigger duplicate downloads.
            if (!resolvingProjects.add(projectId)) return null
            try {
            val selected = findCompatibleVersion(projectId, gameVersion, loader, preferredVersionId)
            val dependencies = selected.optJSONArray("dependencies") ?: JSONArray()
            for (index in 0 until dependencies.length()) {
                val dependency = dependencies.optJSONObject(index) ?: continue
                if (dependency.optString("dependency_type") != "required") continue
                var dependencyProjectId = dependency.optString("project_id")
                val dependencyVersionId = dependency.optString("version_id").takeIf { it.isNotBlank() }
                if (dependencyProjectId.isBlank() && dependencyVersionId != null) {
                    val exact = JSONObject(getText("$API/version/${encode(dependencyVersionId)}"))
                    dependencyProjectId = exact.optString("project_id")
                }
                check(dependencyProjectId.isNotBlank()) {
                    "Modrinth не указал проект обязательной зависимости"
                }
                installProject(dependencyProjectId, dependencyVersionId)
            }

            val files = selected.optJSONArray("files") ?: JSONArray()
            val fileInfo = (0 until files.length())
                .mapNotNull { files.optJSONObject(it) }
                .filter { it.optString("filename").endsWith(".jar", true) }
                .firstOrNull { it.optBoolean("primary") }
                ?: (0 until files.length())
                    .mapNotNull { files.optJSONObject(it) }
                    .firstOrNull { it.optString("filename").endsWith(".jar", true) }
                ?: throw IllegalStateException("У совместимой версии нет JAR-файла")

            val fileName = fileInfo.optString("filename")
            val address = fileInfo.optString("url")
            val expectedSha512 = fileInfo.optJSONObject("hashes")?.optString("sha512").orEmpty()
            val expectedSize = fileInfo.optLong("size", -1L)
            require(fileName.isNotBlank() && fileName.endsWith(".jar", true)) {
                "Некорректное имя файла на Modrinth"
            }
            require(address.startsWith("https://")) { "Разрешены только HTTPS-ссылки" }
            require(expectedSize in 1L..MAX_MOD_BYTES) {
                "Размер мода превышает лимит 150 МБ или некорректен"
            }
            require(expectedSha512.matches(Regex("[a-fA-F0-9]{128}"))) {
                "Modrinth не предоставил корректный SHA-512"
            }

            val directory = ModsStore.modsDirectory(gameDirectory, gameVersion, loader, packId)
            val safeName = safeJarName(fileName)
            val existing = File(directory, safeName)
            if (existing.isFile && existing.length() == expectedSize && sha512(existing) == expectedSha512.lowercase()) {
                val installedMod = InstalledMod(existing, enabled = true, sizeBytes = existing.length())
                installed.add(installedMod)
                installedByProject[projectId] = installedMod
                return installedMod
            }
            val destination = uniqueDestination(directory, safeName)
            val temporary = File(directory, ".${destination.name}.part")
            try {
                onProgress("Скачиваем $fileName…")
                downloadVerified(address, temporary, expectedSize, expectedSha512) { received, total ->
                    onProgress("Скачиваем $fileName: ${formatProgressBytes(received)} / ${formatProgressBytes(total)}")
                }
                ModsStore.verifyJar(temporary)
                check(temporary.renameTo(destination)) { "Не удалось завершить установку мода" }
                newlyCreatedFiles += destination
                val installedMod = InstalledMod(destination, enabled = true, sizeBytes = destination.length())
                installed.add(installedMod)
                installedByProject[projectId] = installedMod
                return installedMod
            } finally {
                if (temporary.exists()) temporary.delete()
            }
            } finally {
                resolvingProjects.remove(projectId)
            }
        }

        try {
            val root = installProject(project.projectId)
                ?: throw IllegalStateException("Не удалось установить основной мод")
            return ModInstallResult(root, installed.toList())
        } catch (error: Exception) {
            newlyCreatedFiles.asReversed().forEach { runCatching { it.delete() } }
            throw error
        }
    }

    private fun findCompatibleVersion(
        projectId: String,
        gameVersion: String,
        loader: String,
        preferredVersionId: String?
    ): JSONObject {
        val candidate = if (preferredVersionId != null) {
            JSONObject(getText("$API/version/${encode(preferredVersionId)}"))
        } else {
            val versionsUrl = "$API/project/${encode(projectId)}/version" +
                "?game_versions=${encode(JSONArray().put(gameVersion).toString())}" +
                "&loaders=${encode(JSONArray().put(loader).toString())}"
            val versions = JSONArray(getText(versionsUrl))
            (0 until versions.length())
                .mapNotNull { versions.optJSONObject(it) }
                .filter { version -> isCompatible(version, gameVersion, loader) }
                .sortedByDescending { it.optString("version_type") == "release" }
                .firstOrNull()
                ?: throw IllegalStateException("Для Minecraft $gameVersion и $loader совместимой версии мода $projectId нет")
        }
        check(candidate.optString("project_id") == projectId) {
            "Modrinth вернул версию не того проекта"
        }
        check(isCompatible(candidate, gameVersion, loader)) {
            "Обязательная зависимость несовместима с Minecraft $gameVersion / $loader"
        }
        check(candidate.optString("status", "listed") == "listed") {
            "Modrinth пометил версию обязательной зависимости как снятую с публикации"
        }
        return candidate
    }

    private fun isCompatible(version: JSONObject, gameVersion: String, loader: String): Boolean {
        val gameVersions = version.optJSONArray("game_versions") ?: JSONArray()
        val loaders = version.optJSONArray("loaders") ?: JSONArray()
        return (0 until gameVersions.length()).any { gameVersions.optString(it) == gameVersion } &&
            (0 until loaders.length()).any { loaders.optString(it) == loader } &&
            version.optString("status", "listed") == "listed"
    }

    private fun uniqueDestination(directory: File, fileName: String): File {
        val first = File(directory, fileName)
        if (!first.exists()) return first
        val stem = fileName.dropLast(4)
        for (index in 2..999) {
            val candidate = File(directory, "$stem ($index).jar")
            if (!candidate.exists()) return candidate
        }
        throw IllegalStateException("Слишком много файлов с одинаковым именем")
    }

    private fun safeJarName(value: String): String {
        val leaf = value.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._+() -]"), "_")
            .trim().trim('.').take(110)
        require(leaf.lowercase(Locale.ROOT).endsWith(".jar") && leaf.length > 4) {
            "Некорректное имя JAR-файла"
        }
        return leaf
    }

    private fun downloadVerified(
        address: String,
        destination: File,
        expectedSize: Long,
        expectedSha512: String,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ) {
        require(address.startsWith("https://")) { "Разрешены только HTTPS-загрузки" }
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.8.0 (com.nexor.launcher)")
            setRequestProperty("Accept", "application/java-archive, application/octet-stream")
        }
        try {
            val status = connection.responseCode
            check(status in 200..299) { "Modrinth вернул HTTP $status" }
            val finalUrl = connection.url
            check(finalUrl.protocol == "https" &&
                (finalUrl.host == "modrinth.com" || finalUrl.host.endsWith(".modrinth.com"))) {
                "Сервер перенаправил загрузку на неизвестный домен"
            }
            val declaredLength = connection.contentLengthLong
            require(declaredLength <= MAX_MOD_BYTES && (declaredLength < 0 || declaredLength == expectedSize)) {
                "Размер загружаемого файла не совпадает с данными Modrinth"
            }
            val digest = MessageDigest.getInstance("SHA-512")
            var total = 0L
            var lastProgress = 0L
            connection.inputStream.use { input ->
                FileOutputStream(destination).buffered().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_MOD_BYTES && total <= expectedSize) { "Загружаемый файл превышает заявленный размер" }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        if (total - lastProgress >= 1024L * 1024L || total == expectedSize) {
                            onProgress(total, expectedSize)
                            lastProgress = total
                        }
                    }
                }
            }
            check(total == expectedSize) { "Размер скачанного файла не совпал с Modrinth" }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            check(actualHash.equals(expectedSha512, ignoreCase = true)) { "Проверка SHA-512 не пройдена" }
        } finally {
            connection.disconnect()
        }
    }


    private fun formatProgressBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L ->
            String.format(Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.ROOT, "%.0f КБ", bytes / 1024.0)
    }

    private fun sha512(file: File): String {
        val digest = MessageDigest.getInstance("SHA-512")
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

    private fun getText(address: String): String {
        require(address.startsWith("$API/")) { "Недопустимый адрес Modrinth API" }
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 25_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.8.0 (com.nexor.launcher)")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            check(status in 200..299) {
                val errorText = connection.errorStream?.bufferedReader()?.use { it.readText().take(200) }.orEmpty()
                "Modrinth API: HTTP $status $errorText"
            }
            check(connection.url.protocol == "https" && connection.url.host == "api.modrinth.com") {
                "Неожиданный адрес ответа Modrinth"
            }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_RESPONSE_BYTES) { "Ответ Modrinth слишком большой" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
