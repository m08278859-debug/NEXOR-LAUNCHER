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

/** Builds a direct argv vector for the external HotSpot executable (never a shell command). */
internal object ExternalJvmCommandBuilder {
    fun build(
        configuration: MinecraftLaunchConfiguration,
        socketName: String,
        framebufferFile: File
    ): List<String> {
        require(socketName.isNotBlank() && socketName.length <= 80) { "Некорректное имя IPC-сокета" }
        require(framebufferFile.isFile) { "Общий framebuffer ещё не создан" }
        val java = File(configuration.javaHome, "bin/java").canonicalFile
        require(java.isFile) { "В Android Java runtime отсутствует bin/java" }
        require(java.canExecute()) { "Android не разрешает выполнить bin/java из каталога приложения" }

        val args = configuration.jvmArguments.toMutableList()
        args.removeAll { it.startsWith("-Dnexor.bridge.socket=") || it.startsWith("-Dnexor.framebuffer.path=") }
        args += "-Dnexor.bridge.socket=$socketName"
        args += "-Dnexor.framebuffer.path=${framebufferFile.absolutePath}"
        return buildList {
            add(java.absolutePath)
            addAll(args)
            add(configuration.mainClass)
            addAll(configuration.gameArguments)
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
            filesDir: File,
            appNativeDirectory: File
        ): Pair<AndroidGameProcessSession, SharedGameFrameBuffer> {
            val frameBuffer = SharedGameFrameBuffer.create(filesDir)
            val socketName = "nexor_${UUID.randomUUID().toString().replace("-", "").take(24)}"
            var server: LocalServerSocket? = null
            try {
                server = LocalServerSocket(socketName)
                val command = ExternalJvmCommandBuilder.build(
                    configuration,
                    socketName,
                    frameBuffer.file
                )
                val gameNativeDirectory = configuration.nativeLibraryDirectory
                val dependencyDirectory = File(configuration.javaHome, "lib/nexor-deps")
                val builder = ProcessBuilder(command)
                    .directory(configuration.workingDirectory)
                    .redirectErrorStream(true)
                val environment = builder.environment()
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
                    "Не удалось запустить отдельную Android JVM: $detail",
                    error
                )
            }
        }
    }
}
