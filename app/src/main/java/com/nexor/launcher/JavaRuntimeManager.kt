package com.nexor.launcher

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

private enum class RuntimeArchiveFormat { TAR_XZ, TAR_GZ }

private data class RuntimeSpec(
    val major: Int,
    val minAndroidApi: Int,
    val folder: String,
    val archiveUrl: String,
    val archiveSha256: String,
    val archiveFileName: String,
    val format: RuntimeArchiveFormat
)

/** Installs Android ARM64 OpenJDK runtimes on demand. */
object JavaRuntimeManager {
    private val SPECS = mapOf(
        8 to RuntimeSpec(
            major = 8,
            minAndroidApi = 26,
            folder = "java-8-amethyst-arm64",
            archiveUrl = "https://github.com/Project-crafting/openjdk-android-hostcraft/releases/download/openjdk-2026.11.01-0456/jre-8-aarch64.tar.xz",
            archiveSha256 = "2e426aa2e4e6cf245903e8c70719c9f74152affa994ff6c0eac8cbf1136750e7",
            archiveFileName = "jre-8-aarch64.tar.xz",
            format = RuntimeArchiveFormat.TAR_XZ
        ),
        17 to RuntimeSpec(
            major = 17,
            minAndroidApi = 26,
            folder = "java-17-termux-17.0.21-r3",
            archiveUrl = "https://github.com/GRU953/pocketforge-toolchain/releases/download/toolchain-2026.11.01.2/runtime-jdk17-arm64-17.0.21-1-r3.tar.gz",
            archiveSha256 = "6cf7746b95acc8ed486d258edb054d525b6a9926ca55f2be24a2e7f8f544e90f",
            archiveFileName = "runtime-jdk17-arm64-17.0.21-1-r3.tar.gz",
            format = RuntimeArchiveFormat.TAR_GZ
        ),
        21 to RuntimeSpec(
            major = 21,
            minAndroidApi = 29,
            folder = "java-21.0.12.8-nl1",
            archiveUrl = "https://github.com/Unxkki/nlauncher-jre-android/releases/download/jre21-21.0.12.8-nl1/jre21-android-arm64.tar.xz",
            archiveSha256 = "60f96068aa26f8d36241de8ff82b13484ee3a4c2033bda6aa1a0008fef7ff869",
            archiveFileName = "jre21-android-arm64.tar.xz",
            format = RuntimeArchiveFormat.TAR_XZ
        ),
        25 to RuntimeSpec(
            major = 25,
            minAndroidApi = 26,
            folder = "java-25-amethyst-arm64",
            archiveUrl = "https://github.com/Project-crafting/openjdk-android-hostcraft/releases/download/openjdk-2026.11.01-0456/jre-25-aarch64.tar.xz",
            archiveSha256 = "4e423dc5054e4afc7ef3fe4c64dedad78935361fecdebeef647b4ef8bbd88593",
            archiveFileName = "jre-25-aarch64.tar.xz",
            format = RuntimeArchiveFormat.TAR_XZ
        )
    )

    private const val MAX_ARCHIVE_BYTES = 130L * 1024L * 1024L
    private const val MAX_EXTRACTED_BYTES = 1_200L * 1024L * 1024L

    internal fun validateArchiveTransferLength(declaredLength: Long, actualLength: Long) {
        check(declaredLength == -1L || declaredLength in 0..MAX_ARCHIVE_BYTES) {
            "Некорректный размер архива Java: $declaredLength"
        }
        check(actualLength in 1..MAX_ARCHIVE_BYTES) {
            "Архив Java пуст или превышает допустимый размер"
        }
        check(declaredLength < 0L || actualLength == declaredLength) {
            "Загрузка Java завершилась не полностью: получено $actualLength из $declaredLength байт"
        }
    }

    private fun spec(major: Int): RuntimeSpec =
        SPECS[major] ?: throw IllegalArgumentException("Java $major пока не поддерживается")

    internal fun javaMajorFromRelease(releaseText: String): Int? {
        val versionLine = releaseText.lineSequence()
            .firstOrNull { it.startsWith("JAVA_VERSION=") } ?: return null
        val version = versionLine.substringAfter("=").trim().trim('"')
        val normalized = if (version.startsWith("1.")) version.removePrefix("1.") else version
        return Regex("""^(\d+)""").find(normalized)?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun versionMatches(releaseText: String, major: Int): Boolean =
        javaMajorFromRelease(releaseText) == major

    /**
     * Maps Mojang's requested Java major to the recommended Android runtime.
     * Java 17 is a compatible newer runtime for Minecraft releases requiring Java 16.
     * Early releases that predate javaVersion metadata are treated as Java 8.
     */
    fun runtimeMajorFor(requiredJavaMajor: Int): Int? = when (requiredJavaMajor) {
        in 1..8 -> 8
        in 9..17 -> 17
        in 18..21 -> 21
        in 22..25 -> 25
        else -> null
    }

    fun supportedMajors(): List<Int> = SPECS.keys.sorted()

    fun runtimeHome(filesDir: File, javaMajor: Int = 21): File =
        File(File(filesDir, "runtimes"), spec(javaMajor).folder)

    fun dependencyDirectory(filesDir: File, javaMajor: Int): File =
        File(runtimeHome(filesDir, javaMajor), "lib/nexor-deps")

    /** Resolves both modern JDK and legacy Android ARM64 OpenJDK library layouts. */
    internal fun hotspotLibrary(javaHome: File): File? {
        val candidates = listOf(
            "lib/server/libjvm.so",
            "lib/aarch64/server/libjvm.so",
            "lib/arm64/server/libjvm.so",
            "jre/lib/aarch64/server/libjvm.so",
            "jre/lib/arm64/server/libjvm.so"
        )
        return candidates.asSequence()
            .map { File(javaHome, it) }
            .firstOrNull { it.isFile }
    }

    /** Directories that must be searchable by the Android dynamic linker. */
    internal fun nativeLibraryDirectories(javaHome: File): List<File> {
        val candidates = listOf(
            "lib/server",
            "lib/aarch64/server",
            "lib/arm64/server",
            "jre/lib/aarch64/server",
            "jre/lib/arm64/server",
            "lib",
            "jre/lib"
        )
        return candidates.map { File(javaHome, it) }
            .filter { it.isDirectory }
            .distinctBy { it.absolutePath }
    }

    fun isInstalled(filesDir: File, javaMajor: Int = 21): Boolean {
        val home = runtimeHome(filesDir, javaMajor)
        val release = File(home, "release")
        val vm = hotspotLibrary(home) ?: return false
        if (!release.isFile) return false
        val arm64HotSpot = runCatching {
            AndroidElfVerifier.requireArm64SharedLibrary(vm)
        }.isSuccess
        if (!arm64HotSpot) return false
        val version = runCatching { release.readText() }.getOrDefault("")
        return versionMatches(version, javaMajor)
    }

    suspend fun install(
        filesDir: File,
        javaMajor: Int = 21,
        onProgress: suspend (String) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val runtimeSpec = spec(javaMajor)
        check(Build.VERSION.SDK_INT >= runtimeSpec.minAndroidApi) {
            "Для Java $javaMajor нужен Android API ${runtimeSpec.minAndroidApi} или новее"
        }
        check(Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }) {
            "Этот Java-runtime пока собран только для ARM64"
        }

        val runtimeRoot = File(filesDir, "runtimes")
        check(runtimeRoot.mkdirs() || runtimeRoot.isDirectory) {
            "Не удалось создать каталог runtime"
        }
        val destination = runtimeHome(filesDir, javaMajor)
        if (isInstalled(filesDir, javaMajor)) {
            onProgress("Java $javaMajor уже установлена")
            return@withContext destination
        }

        val archive = File(runtimeRoot, runtimeSpec.archiveFileName + ".part")
        val staging = File(runtimeRoot, ".java-" + javaMajor + "-staging")
        deleteTree(staging.toPath())
        check(staging.mkdirs() || staging.isDirectory) {
            "Не удалось подготовить каталог распаковки"
        }

        try {
            onProgress("Скачиваем OpenJDK $javaMajor для Android ARM64…")
            downloadAndVerify(runtimeSpec.archiveUrl, archive, runtimeSpec.archiveSha256)
            onProgress("SHA-256 совпал. Распаковываем Java $javaMajor…")
            extractArchive(archive, staging, runtimeSpec.format)

            val extractedHome = findRuntimeHome(staging, javaMajor)
                ?: throw IllegalStateException(
                    "В архиве Java $javaMajor не найден ARM64 runtime с release и HotSpot libjvm.so"
                )

            if (destination.exists()) deleteTree(destination.toPath())
            check(extractedHome.renameTo(destination)) {
                "Не удалось установить Java в каталог приложения"
            }

            // Some Android runtime bundles carry shared-library dependencies
            // outside the JDK tree. Copy them into app-private storage so JNI can
            // preload those dependencies before opening libjvm.so.
            val dependencyRoot = File(destination, "lib/nexor-deps")
            val externalLibraries = staging.walkTopDown().filter { file ->
                file.isFile && file.name.endsWith(".so") &&
                    !runCatching {
                        file.canonicalPath.startsWith(destination.canonicalPath + File.separator)
                    }.getOrDefault(false)
            }.toList()

            if (externalLibraries.isNotEmpty()) {
                check(dependencyRoot.mkdirs() || dependencyRoot.isDirectory) {
                    "Не удалось подготовить каталог зависимостей Java"
                }
                externalLibraries.forEach { source ->
                    val relative = source.relativeTo(staging).invariantSeparatorsPath
                    val target = safeChild(dependencyRoot, relative)
                    target.parentFile?.let {
                        check(it.mkdirs() || it.isDirectory) {
                            "Не удалось создать каталог библиотеки"
                        }
                    }
                    source.copyTo(target, overwrite = true)
                }
            }

            val release = File(destination, "release")
            check(release.isFile && versionMatches(release.readText(), javaMajor)) {
                "Версия распакованного runtime не совпадает с Java $javaMajor"
            }
            val installedVm = hotspotLibrary(destination)
                ?: throw IllegalStateException("В установленном runtime отсутствует HotSpot libjvm.so")
            AndroidElfVerifier.requireArm64SharedLibrary(installedVm)
            onProgress("Java $javaMajor установлена. Подготавливаем проверку JVM…")
            destination
        } finally {
            archive.delete()
            deleteTree(staging.toPath())
        }
    }

    private fun downloadAndVerify(address: String, destination: File, expectedSha256: String) {
        require(address.startsWith("https://")) { "Разрешены только HTTPS-загрузки" }
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 120_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.4 Android")
            setRequestProperty("Accept-Encoding", "identity")
            useCaches = false
            instanceFollowRedirects = true
        }
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val status = connection.responseCode
            check(status in 200..299) { "Не удалось скачать Java: HTTP $status" }
            val declaredLength = connection.contentLengthLong
            check(declaredLength == -1L || declaredLength in 0..MAX_ARCHIVE_BYTES) {
                "Некорректный размер архива Java: $declaredLength"
            }
            var written = 0L
            connection.inputStream.use { input ->
                FileOutputStream(destination).buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        written += count
                        check(written <= MAX_ARCHIVE_BYTES) {
                            "Архив Java превышает допустимый размер"
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            validateArchiveTransferLength(declaredLength, written)
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            check(actualHash == expectedSha256.lowercase()) {
                "SHA-256 архива Java не совпал с опубликованным значением"
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun extractArchive(archive: File, destination: File, format: RuntimeArchiveFormat) {
        val raw = BufferedInputStream(FileInputStream(archive))
        val decompressed = when (format) {
            RuntimeArchiveFormat.TAR_XZ -> XZCompressorInputStream(raw)
            RuntimeArchiveFormat.TAR_GZ -> GzipCompressorInputStream(raw)
        }
        val root = destination.toPath().toAbsolutePath().normalize()
        var extractedBytes = 0L
        TarArchiveInputStream(decompressed).use { tar ->
            while (true) {
                val entry = tar.nextTarEntry ?: break
                val output = safeArchivePath(root, entry.name)
                if (output == root) continue
                when {
                    entry.isDirectory -> Files.createDirectories(output)
                    entry.isSymbolicLink -> {
                        Files.createDirectories(output.parent)
                        val linkText = entry.linkName
                        val linkPath = java.nio.file.Paths.get(linkText)
                        require(!linkPath.isAbsolute) { "Абсолютная ссылка в архиве Java запрещена" }
                        val resolved = output.parent.resolve(linkPath).normalize()
                        require(resolved.startsWith(root)) { "Ссылка выходит за каталог runtime" }
                        if (!Files.exists(output)) Files.createSymbolicLink(output, linkPath)
                    }
                    entry.isLink -> {
                        Files.createDirectories(output.parent)
                        val source = safeArchivePath(root, entry.linkName)
                        check(Files.exists(source)) { "Повреждённая hard link в архиве Java" }
                        if (!Files.exists(output)) Files.createLink(output, source)
                    }
                    entry.isFile -> {
                        extractedBytes += entry.size
                        check(extractedBytes <= MAX_EXTRACTED_BYTES) {
                            "Распакованный runtime превышает допустимый размер"
                        }
                        Files.createDirectories(output.parent)
                        BufferedOutputStream(FileOutputStream(output.toFile())).use { sink ->
                            tar.copyTo(sink, 64 * 1024)
                        }
                        output.toFile().setReadable(true, true)
                        output.toFile().setExecutable((entry.mode and 73) != 0, true)
                    }
                    else -> throw IllegalStateException("Неподдерживаемый тип файла в архиве Java")
                }
            }
        }
    }

    /**
     * The game is launched by the APK-bundled native host, which loads libjvm.so
     * directly in a separate process. A bin/java wrapper is therefore not
     * required to run Minecraft and must not prevent a valid HotSpot runtime
     * from being installed.
     */
    internal fun findRuntimeHome(staging: File, javaMajor: Int): File? =
        staging.walkTopDown()
            .filter { it.isDirectory }
            .firstOrNull { candidate ->
                val release = File(candidate, "release")
                val vm = hotspotLibrary(candidate)
                release.isFile && vm != null &&
                    runCatching {
                        AndroidElfVerifier.requireArm64SharedLibrary(vm)
                        versionMatches(release.readText(), javaMajor)
                    }.isSuccess
            }

    private fun safeArchivePath(root: Path, entryName: String): Path {
        require(entryName.isNotBlank()) { "Пустой путь в архиве Java" }
        val relative = java.nio.file.Paths.get(entryName.replace('\\', '/')).normalize()
        require(!relative.isAbsolute) { "Абсолютный путь в архиве Java запрещён" }
        require(!relative.any { it.toString() == ".." }) {
            "Попытка выхода из каталога runtime"
        }
        val output = root.resolve(relative).normalize()
        require(output.startsWith(root)) { "Путь в архиве выходит за каталог runtime" }
        return output
    }

    private fun safeChild(parent: File, relativePath: String): File {
        val root = parent.canonicalFile
        val target = File(root, relativePath).canonicalFile
        require(target.path.startsWith(root.path + File.separator)) {
            "Unsafe path in runtime dependencies"
        }
        return target
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path)) return
        Files.walkFileTree(path, object : java.nio.file.SimpleFileVisitor<Path>() {
            override fun visitFile(
                file: Path,
                attrs: java.nio.file.attribute.BasicFileAttributes
            ): java.nio.file.FileVisitResult {
                Files.deleteIfExists(file)
                return java.nio.file.FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(
                dir: Path,
                error: java.io.IOException?
            ): java.nio.file.FileVisitResult {
                if (error != null) throw error
                Files.deleteIfExists(dir)
                return java.nio.file.FileVisitResult.CONTINUE
            }
        })
    }
}
