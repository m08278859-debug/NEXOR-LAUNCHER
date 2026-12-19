package com.nexor.launcher

import android.net.LocalServerSocket
import android.net.LocalSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.UUID

/** Builds a direct argv vector for the APK-bundled native host (never a shell command). */
internal object ExternalJvmCommandBuilder {
    fun build(
        configuration: MinecraftLaunchConfiguration,
        socketName: String,
        framebufferFile: File,
        hostExecutable: File,
        dependencyDirectory: File
    ): List<String> {
        require(socketName.isNotBlank() && socketName.length <= 80) {
            "Некорректное имя IPC-сокета"
        }
        require(framebufferFile.isFile) { "Общий framebuffer ещё не создан" }
        val host = hostExecutable.canonicalFile
        require(host.isFile) { "В APK отсутствует нативный JVM host: ${host.name}" }
        require(host.canExecute()) {
            "Android не разрешил запуск встроенного NEXOR JVM host из nativeLibraryDir"
        }
        require(dependencyDirectory.isDirectory) {
            "Папка зависимостей Java runtime не найдена: $dependencyDirectory"
        }

        // EmbeddedJvmInvocationBuilder removes command-line -cp and converts
        // the validated Minecraft classpath into the java.class.path VM option.
        val invocation = EmbeddedJvmInvocationBuilder.build(configuration)
        return buildList {
            add(host.absolutePath)
            add("--java-home")
            add(configuration.javaHome.canonicalPath)
            add("--dependency-directory")
            add(dependencyDirectory.canonicalPath)
            add("--main-class")
            add(invocation.mainClass)
            invocation.vmOptions.forEach { option ->
                add("--vm-option")
                add(option)
            }
            add("--")
            addAll(invocation.gameArguments)
        }
    }

    fun librarySearchPath(
        javaHome: File,
        gameNativeDirectory: File,
        appNativeDirectory: File,
        dependencyDirectory: File
    ): String = listOf(
        gameNativeDirectory.absolutePath,
        appNativeDirectory.absolutePath,
        File(javaHome, "lib").absolutePath,
        File(javaHome, "lib/server").absolutePath,
        File(javaHome, "lib/aarch64/server").absolutePath,
        File(javaHome, "jre/lib").absolutePath,
        dependencyDirectory.absolutePath
    ).distinct().joinToString(File.pathSeparator)
}

/**
 * Owns one standalone HotSpot process. The Android app stays on ART; the
 * Minecraft VM is a child executable with a private Unix-domain input channel.
 */
internal class AndroidGameProcessSession private constructor(
    private val process: Process,
    private val server: LocalServerSocket,
    private val framebuffer: SharedGameFrameBuffer,
    private val onClose: () -> Unit
) {
    @Volatile private var client: LocalSocket? = null
    @Volatile private var output: BufferedWriter? = null
    @Volatile private var closed = false
    private val outputLock = Any()

    fun startMonitoring(
        scope: CoroutineScope,
        onMessage: (String) -> Unit,
        onExit: (Int) -> Unit
    ) {
        scope.launch(Dispatchers.IO) {
            try {
                server.accept().use { accepted ->
                    client = accepted
                    output = BufferedWriter(
                        OutputStreamWriter(accepted.outputStream, StandardCharsets.UTF_8)
                    )
                    onMessage("NEXOR IPC: игровой процесс подключён.")
                    BufferedReader(
                        InputStreamReader(accepted.inputStream, StandardCharsets.UTF_8)
                    ).useLines { lines ->
                        lines.forEach { line -> onMessage("GAME: $line") }
                    }
                }
            } catch (error: Exception) {
                if (!closed && process.isAlive) {
                    onMessage("IPC: ${error.message ?: error.javaClass.simpleName}")
                }
            } finally {
                client = null
                output = null
            }
        }

        scope.launch(Dispatchers.IO) {
            runCatching {
                process.inputStream.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
                    lines.forEach { line -> onMessage(line.take(2000)) }
                }
            }.onFailure { error ->
                if (!closed) onMessage("Вывод JVM: ${error.message ?: error.javaClass.simpleName}")
            }
        }

        scope.launch(Dispatchers.IO) {
            val exitCode = runCatching { process.waitFor() }.getOrDefault(-1)
            if (!closed) {
                closed = true
                runCatching { server.close() }
                onClose()
                onExit(exitCode)
            }
        }
    }

    fun sendInput(message: String) {
        if (closed || message.isBlank() || message.contains('\n') || message.contains('\r')) return
        synchronized(outputLock) {
            runCatching {
                output?.apply {
                    write(message)
                    newLine()
                    flush()
                }
            }
        }
    }

    fun stop() {
        if (closed) return
        closed = true
        runCatching { client?.close() }
        runCatching { server.close() }
        if (process.isAlive) {
            process.destroy()
            if (process.isAlive) process.destroyForcibly()
        }
        framebuffer.close()
        onClose()
    }

    companion object {
        fun start(
            configuration: MinecraftLaunchConfiguration,
            dependencyDirectory: File,
            filesDir: File,
            appNativeDirectory: File
        ): Pair<AndroidGameProcessSession, SharedGameFrameBuffer> {
            val frameBuffer = SharedGameFrameBuffer.create(filesDir)
            val socketName = "nexor_${UUID.randomUUID().toString().replace("-", "").take(24)}"
            var server: LocalServerSocket? = null
            try {
                server = LocalServerSocket(socketName)
                val gameHost = File(appNativeDirectory, "libnexor_gamehost.so")
                val command = ExternalJvmCommandBuilder.build(
                    configuration = configuration,
                    socketName = socketName,
                    framebufferFile = frameBuffer.file,
                    hostExecutable = gameHost,
                    dependencyDirectory = dependencyDirectory
                )
                val gameNativeDirectory = configuration.nativeLibraryDirectory
                val builder = ProcessBuilder(command)
                    .directory(configuration.workingDirectory)
                    .redirectErrorStream(true)
                val environment = builder.environment()
                environment["JAVA_HOME"] = configuration.javaHome.absolutePath
                environment["NEXOR_BRIDGE_SOCKET"] = socketName
                environment["NEXOR_FRAMEBUFFER_PATH"] = frameBuffer.file.absolutePath
                environment["NEXOR_MOBILEGLUES_PATH"] =
                    File(appNativeDirectory, "libmobileglues.so").absolutePath
                environment["LD_LIBRARY_PATH"] = ExternalJvmCommandBuilder.librarySearchPath(
                    configuration.javaHome,
                    gameNativeDirectory,
                    appNativeDirectory,
                    dependencyDirectory
                )
                val tempDirectory = File(filesDir, "game-process/tmp")
                check(tempDirectory.mkdirs() || tempDirectory.isDirectory) {
                    "Не удалось создать временную папку отдельной JVM"
                }
                environment["TMPDIR"] = tempDirectory.absolutePath

                val process = builder.start()
                val session = AndroidGameProcessSession(process, server, frameBuffer) {
                    // The view owns the mapped file; it is closed by the caller.
                }
                return session to frameBuffer
            } catch (error: Exception) {
                runCatching { server?.close() }
                frameBuffer.close()
                val detail = error.message ?: error.javaClass.simpleName
                throw IllegalStateException(
                    "Не удалось запустить встроенный NEXOR JVM host: $detail",
                    error
                )
            }
        }
    }
}
