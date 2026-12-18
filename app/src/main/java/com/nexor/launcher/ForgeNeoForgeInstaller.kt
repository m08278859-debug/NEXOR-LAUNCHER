package com.nexor.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import java.util.jar.JarFile
import kotlin.coroutines.coroutineContext

enum class ExternalModLoader(val id: String, val label: String) {
    FORGE("forge", "Forge"),
    NEOFORGE("neoforge", "NeoForge")
}

data class ExternalLoaderInstallResult(
    val minecraftVersion: String,
    val loader: ExternalModLoader,
    val loaderVersion: String,
    val profileId: String,
    val instanceDirectory: File,
    val installerLog: File
)

/**
 * Runs the official Forge / NeoForge client installer in a child Java process.
 * A child process is intentional: installer entry points call System.exit(),
 * and must never be invoked in the Android app's own process or embedded JVM.
 */
object ForgeNeoForgeInstaller {
    private const val FORGE_REPOSITORY = "https://maven.minecraftforge.net/"
    private const val NEOFORGE_REPOSITORY = "https://maven.neoforged.net/releases/"
    private const val FORGE_METADATA = "https://maven.minecraftforge.net/net/minecraftforge/forge/maven-metadata.xml"
    private const val NEOFORGE_METADATA = "https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml"
    private const val NEOFORGE_LEGACY_METADATA = "https://maven.neoforged.net/releases/net/neoforged/forge/maven-metadata.xml"
    private const val MAX_METADATA_BYTES = 4 * 1024 * 1024
    private const val MAX_INSTALLER_BYTES = 256L * 1024L * 1024L
    private const val INSTALL_TIMEOUT_MINUTES = 20L
    private val allowedHosts = setOf("maven.minecraftforge.net", "maven.neoforged.net")

    internal data class InstallerCoordinate(
        val repository: String,
        val groupPath: String,
        val artifact: String,
        val version: String
    ) {
        val relativePath: String
            get() = "$groupPath/$artifact/$version/$artifact-$version-installer.jar"

        val url: String
            get() = repository.trimEnd('/') + "/" + relativePath
    }

    /**
     * Resolve the exact installer coordinate from official Maven metadata.
     * Forge versions carry "<minecraft>-<loader>". NeoForge's 1.20.1 line
     * is published under net.neoforged:forge; newer versions use neoforge
     * and omit the leading "1." from the Minecraft version.
     */
    internal fun forgeCoordinate(minecraftVersion: String, metadataXml: String): InstallerCoordinate {
        requireSafeMinecraftVersion(minecraftVersion)
        val version = selectLatestVersion(metadataXml, "$minecraftVersion-")
            ?: throw IllegalStateException("На Forge Maven нет установщика для Minecraft $minecraftVersion")
        return InstallerCoordinate(
            repository = FORGE_REPOSITORY,
            groupPath = "net/minecraftforge/forge",
            artifact = "forge",
            version = version
        )
    }

    internal fun neoForgeCoordinate(
        minecraftVersion: String,
        modernMetadataXml: String,
        legacyMetadataXml: String
    ): InstallerCoordinate {
        requireSafeMinecraftVersion(minecraftVersion)
        if (minecraftVersion == "1.20.1") {
            val legacyVersion = selectLatestVersion(legacyMetadataXml, "$minecraftVersion-")
                ?: throw IllegalStateException("На NeoForge Maven нет совместимой линии для Minecraft $minecraftVersion")
            return InstallerCoordinate(
                repository = NEOFORGE_REPOSITORY,
                groupPath = "net/neoforged/forge",
                artifact = "forge",
                version = legacyVersion
            )
        }
        val prefix = neoForgeVersionPrefix(minecraftVersion)
        val version = selectLatestVersion(modernMetadataXml, prefix)
            ?: throw IllegalStateException("На NeoForge Maven нет совместимой версии для Minecraft $minecraftVersion")
        return InstallerCoordinate(
            repository = NEOFORGE_REPOSITORY,
            groupPath = "net/neoforged/neoforge",
            artifact = "neoforge",
            version = version
        )
    }

    internal fun neoForgeVersionPrefix(minecraftVersion: String): String {
        requireSafeMinecraftVersion(minecraftVersion)
        return if (minecraftVersion.startsWith("1.")) {
            minecraftVersion.removePrefix("1.") + "."
        } else {
            "$minecraftVersion."
        }
    }

    internal fun selectLatestVersion(metadataXml: String, requiredPrefix: String): String? {
        require(metadataXml.length <= MAX_METADATA_BYTES) { "Maven metadata слишком большое" }
        require(requiredPrefix.matches(Regex("[A-Za-z0-9._-]{1,80}"))) {
            "Недопустимый фильтр версии загрузчика"
        }
        val candidates = Regex("<version>\\s*([^<]+?)\\s*</version>")
            .findAll(metadataXml)
            .map { it.groupValues[1].trim() }
            .filter { it.startsWith(requiredPrefix) }
            .filter { it.matches(Regex("[A-Za-z0-9.+_-]{1,120}")) }
            .filterNot { it.contains("alpha", true) || it.contains("beta", true) || it.contains("snapshot", true) }
            .distinct()
            .toList()
        return candidates.maxWithOrNull { left, right -> compareNumericVersions(left, right) }
    }

    private fun compareNumericVersions(left: String, right: String): Int {
        val leftParts = Regex("\\d+").findAll(left).mapNotNull { it.value.toBigIntegerOrNull() }.toList()
        val rightParts = Regex("\\d+").findAll(right).mapNotNull { it.value.toBigIntegerOrNull() }.toList()
        val count = maxOf(leftParts.size, rightParts.size)
        for (index in 0 until count) {
            val a = leftParts.getOrNull(index) ?: BigInteger.ZERO
            val b = rightParts.getOrNull(index) ?: BigInteger.ZERO
            val compared = a.compareTo(b)
            if (compared != 0) return compared
        }
        return left.compareTo(right)
    }

    suspend fun install(
        loader: ExternalModLoader,
        minecraftVersion: String,
        gameDirectory: File,
        runtimeHome: File,
        onProgress: suspend (String) -> Unit = {}
    ): ExternalLoaderInstallResult = withContext(Dispatchers.IO) {
        requireSafeMinecraftVersion(minecraftVersion)
        val root = gameDirectory.canonicalFile
        val baseVersionDirectory = safeChild(File(root, "versions"), minecraftVersion)
        val baseMetadataFile = safeChild(baseVersionDirectory, "$minecraftVersion.effective.json")
        val baseClientJar = safeChild(baseVersionDirectory, "$minecraftVersion.jar")
        check(baseMetadataFile.isFile && baseClientJar.isFile) {
            "Сначала установи Minecraft $minecraftVersion на вкладке «Версии»."
        }

        val javaExecutable = File(runtimeHome.canonicalFile, "bin/java")
        check(javaExecutable.isFile && javaExecutable.canExecute()) {
            "В выбранной Java отсутствует исполняемый bin/java. Для установки Forge / NeoForge нужен Android Java runtime с поддержкой дочерних процессов."
        }

        onProgress("Получаем официальный список версий ${loader.label}…")
        val coordinate = when (loader) {
            ExternalModLoader.FORGE -> {
                val xml = fetchText(FORGE_METADATA)
                forgeCoordinate(minecraftVersion, xml)
            }
            ExternalModLoader.NEOFORGE -> {
                val modernXml = fetchText(NEOFORGE_METADATA)
                val legacyXml = if (minecraftVersion == "1.20.1") fetchText(NEOFORGE_LEGACY_METADATA) else ""
                neoForgeCoordinate(minecraftVersion, modernXml, legacyXml)
            }
        }

        val installerRoot = File(root, "installers").canonicalFile
        check(installerRoot.mkdirs() || installerRoot.isDirectory) {
            "Не удалось создать каталог установщиков"
        }
        val installerFile = safeChild(installerRoot, "${loader.id}-${coordinate.version}-installer.jar")
        val installerSha1 = fetchText(coordinate.url + ".sha1")
            .trim()
            .substringBefore(' ')
            .lowercase()
        require(installerSha1.matches(Regex("[a-f0-9]{40}"))) {
            "Официальный Maven не вернул корректный SHA-1 установщика"
        }
        if (!installerFile.isFile || sha1(installerFile) != installerSha1) {
            onProgress("Скачиваем официальный установщик ${loader.label} ${coordinate.version}…")
            downloadInstaller(coordinate.url, installerFile, installerSha1)
        }
        validateInstallerJar(installerFile)

        val instanceDirectory = safeChild(File(root, "profiles"), "$minecraftVersion/${loader.id}")
        check(instanceDirectory.mkdirs() || instanceDirectory.isDirectory) {
            "Не удалось создать отдельную папку профиля ${loader.label}"
        }
        val logFile = File(instanceDirectory, "installer.log")
        logFile.delete()

        onProgress("Запускаем официальный headless-установщик ${loader.label}…")
        val command = listOf(
            javaExecutable.absolutePath,
            "-Djava.awt.headless=true",
            "-Duser.home=${root.absolutePath}",
            "-Xms64M",
            "-Xmx1024M",
            "-jar",
            installerFile.absolutePath,
            "--installClient",
            root.absolutePath
        )
        val builder = ProcessBuilder(command)
            .directory(root)
            .redirectErrorStream(true)
            .redirectOutput(logFile)
        builder.environment()["JAVA_HOME"] = runtimeHome.canonicalPath
        val runtimeLibraryPath = listOf(
            File(runtimeHome, "lib").absolutePath,
            File(runtimeHome, "lib/server").absolutePath,
            JavaRuntimeManager.dependencyDirectory(root, 17).absolutePath
        ).joinToString(File.pathSeparator)
        val inheritedLibraryPath = builder.environment()["LD_LIBRARY_PATH"].orEmpty()
        builder.environment()["LD_LIBRARY_PATH"] = listOf(runtimeLibraryPath, inheritedLibraryPath)
            .filter { it.isNotBlank() }
            .joinToString(File.pathSeparator)
        val process = builder.start()
        try {
            val startedAt = System.nanoTime()
            while (!process.waitFor(1, TimeUnit.SECONDS)) {
                coroutineContext.ensureActive()
                val elapsed = TimeUnit.NANOSECONDS.toMinutes(System.nanoTime() - startedAt)
                if (elapsed >= INSTALL_TIMEOUT_MINUTES) {
                    process.destroyForcibly()
                    throw IllegalStateException("Официальный установщик ${loader.label} превысил лимит времени. Журнал: ${logFile.name}")
                }
                if (elapsed > 0) onProgress("Установщик ${loader.label} работает: ${elapsed} мин.")
            }
            val exitCode = process.exitValue()
            if (exitCode != 0) {
                throw IllegalStateException(
                    "Установщик ${loader.label} завершился с кодом $exitCode. ${readLogTail(logFile)}"
                )
            }
        } catch (error: Exception) {
            if (process.isAlive) process.destroyForcibly()
            throw error
        }

        onProgress("Проверяем созданный профиль ${loader.label}…")
        val baseMetadata = JSONObject(baseMetadataFile.readText(Charsets.UTF_8))
        val profile = findInstalledProfile(root, minecraftVersion, loader)
            ?: throw IllegalStateException(
                "Установщик завершился успешно, но профиль ${loader.label} не найден. ${readLogTail(logFile)}"
            )
        val rawProfile = JSONObject(profile.second.toString())
        val profileId = profile.first
        val profileDirectory = File(File(root, "versions"), profileId)
        val profileJar = File(profileDirectory, "$profileId.jar")
        if (!profileJar.isFile) {
            baseClientJar.copyTo(profileJar, overwrite = true)
        }
        val effective = VersionMetadataResolver.mergeLauncherProfile(baseMetadata, rawProfile)
        effective.put("id", profileId)
        effective.put("inheritsFrom", minecraftVersion)
        File(profileDirectory, "$profileId.effective.json")
            .writeText(effective.toString(2), Charsets.UTF_8)

        onProgress("${loader.label} ${coordinate.version} готов. Профиль проверен.")
        ExternalLoaderInstallResult(
            minecraftVersion = minecraftVersion,
            loader = loader,
            loaderVersion = coordinate.version,
            profileId = profileId,
            instanceDirectory = instanceDirectory,
            installerLog = logFile
        )
    }

    internal fun findInstalledProfileId(
        gameDirectory: File,
        minecraftVersion: String,
        loader: ExternalModLoader
    ): String? = findInstalledProfile(gameDirectory, minecraftVersion, loader)?.first

    private fun findInstalledProfile(
        gameDirectory: File,
        minecraftVersion: String,
        loader: ExternalModLoader
    ): Pair<String, JSONObject>? {
        val versionsDirectory = File(gameDirectory, "versions")
        val candidateFiles = versionsDirectory.listFiles()
            .orEmpty()
            .filter { it.isDirectory }
            .map { directory ->
                val json = File(directory, "${directory.name}.json")
                directory.name to json
            }
        for ((id, file) in candidateFiles) {
            if (!file.isFile || id == minecraftVersion) continue
            val profile = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull() ?: continue
            if (profile.optString("inheritsFrom") != minecraftVersion) continue
            val libraries = profile.optJSONArray("libraries") ?: JSONArray()
            val libraryCoordinates = (0 until libraries.length())
                .mapNotNull { libraries.optJSONObject(it)?.optString("name") }
            val marker = when (loader) {
                ExternalModLoader.FORGE -> libraryCoordinates.any {
                    it.startsWith("net.minecraftforge:forge:") ||
                        it.startsWith("net.minecraftforge:fmlcore:") ||
                        it.startsWith("net.minecraftforge:fmlloader:")
                }
                ExternalModLoader.NEOFORGE -> libraryCoordinates.any {
                    it.startsWith("net.neoforged:neoforge:") ||
                        it.startsWith("net.neoforged:forge:")
                }
            }
            val mainClass = profile.optString("mainClass")
            if (marker && mainClass.isNotBlank()) return id to profile
        }
        return null
    }

    private fun validateInstallerJar(file: File) {
        require(file.isFile && file.length() in 1L..MAX_INSTALLER_BYTES) {
            "Некорректный размер официального установщика"
        }
        JarFile(file).use { jar ->
            val manifest = jar.manifest
                ?: throw IllegalStateException("Установщик не содержит JAR manifest")
            val mainClass = manifest.mainAttributes.getValue("Main-Class").orEmpty()
            require(mainClass.matches(Regex("[A-Za-z0-9_.$]+"))) {
                "Установщик не объявляет допустимый Main-Class"
            }
            check(jar.entries().hasMoreElements()) { "Установщик пуст" }
        }
    }

    private fun downloadInstaller(address: String, destination: File, expectedSha1: String) {
        val uri = URL(address)
        require(uri.protocol == "https" && uri.host in allowedHosts) {
            "Установщик можно скачивать только с официальных Maven-хостов"
        }
        val connection = (uri.openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 90_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.9.4 (Android; official mod-loader installer)")
        }
        val temporary = File(destination.parentFile, destination.name + ".part")
        try {
            val status = connection.responseCode
            check(status in 200..299) { "Maven вернул HTTP $status при загрузке установщика" }
            check(connection.url.protocol == "https" && connection.url.host in allowedHosts) {
                "Maven перенаправил установщик на неизвестный хост"
            }
            val length = connection.contentLengthLong
            require(length <= MAX_INSTALLER_BYTES) { "Установщик превышает лимит 256 МБ" }
            var total = 0L
            connection.inputStream.use { input ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_INSTALLER_BYTES) { "Установщик превышает лимит 256 МБ" }
                        output.write(buffer, 0, count)
                    }
                }
            }
            check(total > 0L) { "Скачан пустой установщик" }
            check(sha1(temporary) == expectedSha1) { "Проверка SHA-1 официального установщика не пройдена" }
            if (destination.exists()) check(destination.delete()) { "Не удалось заменить предыдущий установщик" }
            check(temporary.renameTo(destination)) { "Не удалось сохранить установщик" }
        } finally {
            connection.disconnect()
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun fetchText(address: String): String {
        val uri = URL(address)
        require(uri.protocol == "https" && uri.host in allowedHosts) {
            "Запрос к неизвестному Maven-хосту"
        }
        val connection = (uri.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.9.4 (Android)")
        }
        try {
            val status = connection.responseCode
            check(status in 200..299) { "Официальный Maven вернул HTTP $status" }
            check(connection.url.protocol == "https" && connection.url.host in allowedHosts) {
                "Maven перенаправил запрос на неизвестный хост"
            }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_METADATA_BYTES) { "Ответ Maven слишком большой" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun sha1(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-1")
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

    private fun readLogTail(file: File): String {
        if (!file.isFile) return "Журнал установщика не создан."
        return runCatching {
            file.readLines(Charsets.UTF_8).takeLast(40).joinToString("\n").takeLast(5000)
        }.getOrDefault("Не удалось прочитать журнал установщика.")
    }

    private fun safeChild(parent: File, relative: String): File {
        val canonicalRoot = parent.canonicalFile
        val child = File(canonicalRoot, relative).canonicalFile
        require(child.path.startsWith(canonicalRoot.path + File.separator)) {
            "Путь установщика выходит за пределы папки Minecraft"
        }
        return child
    }

    private fun requireSafeMinecraftVersion(version: String) {
        require(version.matches(Regex("[A-Za-z0-9._-]{1,80}"))) {
            "Недопустимая версия Minecraft"
        }
    }
}
