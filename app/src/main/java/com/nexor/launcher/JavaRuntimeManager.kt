package com.nexor.launcher

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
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

/**
 * Downloads a pinned, source-built OpenJDK 21 Android runtime.
 *
 * The runtime is fetched on demand and is never bundled into the APK.
 * This first runtime target is arm64-v8a / Android 10+.
 */
object JavaRuntimeManager {
    const val RUNTIME_FOLDER = "java-21.0.12.8-nl1"
    private const val ARCHIVE_URL =
        "https://github.com/Unxkki/nlauncher-jre-android/releases/download/jre21-21.0.12.8-nl1/jre21-android-arm64.tar.xz"
    private const val ARCHIVE_SHA256 =
        "60f96068aa26f8d36241de8ff82b13484ee3a4c2033bda6aa1a0008fef7ff869"
    private const val MAX_ARCHIVE_BYTES = 60L * 1024L * 1024L
    private const val MAX_EXTRACTED_BYTES = 600L * 1024L * 1024L

    fun runtimeHome(filesDir: File): File =
        File(File(filesDir, "runtimes"), RUNTIME_FOLDER)

    fun isInstalled(filesDir: File): Boolean {
        val home = runtimeHome(filesDir)
        val release = File(home, "release")
        val vm = File(home, "lib/server/libjvm.so")
        if (!release.isFile || !vm.isFile) return false
        val version = runCatching {
            release.readLines().firstOrNull { it.startsWith("JAVA_VERSION=") }.orEmpty()
        }.getOrDefault("")
        return version.contains("21.")
    }

    suspend fun install(
        filesDir: File,
        onProgress: suspend (String) -> Unit
    ): File = withContext(Dispatchers.IO) {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "Для этого Java-runtime нужен Android 10 или новее"
        }
        check(Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }) {
            "Этот Java-runtime пока собран только для ARM64"
        }

        val runtimeRoot = File(filesDir, "runtimes")
        check(runtimeRoot.mkdirs() || runtimeRoot.isDirectory) {
            "Не удалось создать каталог runtime"
        }
        val destination = runtimeHome(filesDir)
        if (isInstalled(filesDir)) {
            onProgress("Java 21 уже установлена")
            return@withContext destination
        }

        val archive = File(runtimeRoot, "jre21-android-arm64.tar.xz.part")
        val staging = File(runtimeRoot, ".jre21-staging")
        deleteTree(staging.toPath())
        check(staging.mkdirs() || staging.isDirectory) {
            "Не удалось подготовить каталог распаковки"
        }

        try {
            onProgress("Скачиваем OpenJDK 21 для Android ARM64…")
            downloadAndVerify(ARCHIVE_URL, archive)
            onProgress("Проверка SHA-256 пройдена. Распаковываем Java…")
            extractTarXz(archive, staging)

            val extractedHome = File(staging, "jre-21")
            check(File(extractedHome, "bin/java").isFile) {
                "В архиве отсутствует Java launcher"
            }
            check(File(extractedHome, "lib/server/libjvm.so").isFile) {
                "В архиве отсутствует HotSpot VM"
            }
            val release = File(extractedHome, "release")
            check(release.isFile && release.readText().contains("21.")) {
                "Версия распакованного runtime не совпадает с Java 21"
            }

            if (destination.exists()) deleteTree(destination.toPath())
            check(extractedHome.renameTo(destination)) {
                "Не удалось установить Java в каталог приложения"
            }
            onProgress("Java 21 установлена. Подготавливаем проверку JVM…")
            destination
        } finally {
            archive.delete()
            deleteTree(staging.toPath())
        }
    }

    private fun downloadAndVerify(address: String, destination: File) {
        require(address.startsWith("https://")) { "Разрешены только HTTPS-загрузки" }
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 90_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.3 Android")
            instanceFollowRedirects = true
        }
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val status = connection.responseCode
            check(status in 200..299) { "Не удалось скачать Java: HTTP $status" }
            val declaredLength = connection.contentLengthLong
            check(declaredLength in 1..MAX_ARCHIVE_BYTES) {
                "Некорректный размер архива Java"
            }
            connection.inputStream.use { input ->
                FileOutputStream(destination).buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var written = 0L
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
                    check(written == declaredLength) { "Загрузка Java завершилась не полностью" }
                }
            }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            check(actualHash == ARCHIVE_SHA256) {
                "SHA-256 архива Java не совпал с опубликованным значением"
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun extractTarXz(archive: File, destination: File) {
        val root = destination.toPath().toAbsolutePath().normalize()
        var extractedBytes = 0L
        TarArchiveInputStream(
            XZCompressorInputStream(BufferedInputStream(FileInputStream(archive)))
        ).use { tar ->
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

    private fun safeArchivePath(root: Path, entryName: String): Path {
        require(entryName.isNotBlank()) { "Пустой путь в архиве Java" }
        val relative = java.nio.file.Paths.get(entryName.replace('\\', '/')).normalize()
        require(!relative.isAbsolute) { "Абсолютный путь в архиве Java запрещён" }
        require(relative.none { it.toString() == ".." }) {
            "Попытка выхода из каталога runtime"
        }
        val output = root.resolve(relative).normalize()
        require(output.startsWith(root)) { "Путь в архиве выходит за каталог runtime" }
        return output
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path)) return
        Files.walkFileTree(path, object : java.nio.file.SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: java.nio.file.attribute.BasicFileAttributes)
                : java.nio.file.FileVisitResult {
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
