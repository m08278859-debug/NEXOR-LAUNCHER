package com.nexor.launcher

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private val GameSurfacePanel = Color(0xFF151F1C)
private val GameSurfaceMuted = Color(0xFF9BAAA3)
private val GameSurfaceGreen = Color(0xFF55E39A)
private val GameSurfaceRed = Color(0xFFFF7777)

private data class ActiveGameSession(
    val session: AndroidGameProcessSession,
    val framebuffer: SharedGameFrameBuffer
)

/**
 * Experimental Minecraft session host.
 *
 * The Android SurfaceView displays frames from a standalone HotSpot process.
 * GLFW renders into a MobileGlues EGL pbuffer; a shared-memory ring transports
 * pixels and a local socket forwards input. Device verification is still needed.
 */
@Composable
fun GameSurfacePage(
    version: String,
    playerName: String,
    modpack: ModpackProfile? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var surfaceInfo by remember { mutableStateOf("Ожидаем Android Surface…") }
    var providerInfo by remember { mutableStateOf("Проверяем MobileGlues…") }
    var surfaceReady by remember { mutableStateOf(false) }
    var providerReady by remember { mutableStateOf(false) }
    var launchStatus by remember { mutableStateOf("Ожидаем готовности Android-графики…") }
    var preparing by remember { mutableStateOf(false) }
    var gameStarted by remember { mutableStateOf(false) }
    var activeGame by remember { mutableStateOf<ActiveGameSession?>(null) }

    val gameInput = remember(context) {
        AndroidGameInputAdapter(
            keySink = { keyCode, action ->
                activeGame?.session?.sendInput("KEY|$keyCode|$action")
            },
            touchSink = { _, _, _, _ -> },
            mouseMoveSink = { dx, dy, x, y ->
                activeGame?.session?.sendInput("MOVE|$dx|$dy|$x|$y")
            },
            mouseButtonSink = { button, action, x, y ->
                activeGame?.session?.sendInput("MOUSE|$button|$action|$x|$y")
            },
            scrollSink = { horizontal, vertical ->
                activeGame?.session?.sendInput("SCROLL|$horizontal|$vertical")
            },
            characterSink = { codePoint ->
                activeGame?.session?.sendInput("CHAR|$codePoint")
            }
        )
    }

    val gameSurface = remember(context, gameInput) {
        AndroidGameSurfaceView(
            context,
            gameInput,
            onStatus = { message ->
                surfaceInfo = message
                surfaceReady = message.startsWith("OK:")
            }
        )
    }

    val gameFrame = remember(context, gameInput, gameSurface) {
        val controls = AndroidVirtualGamepadView(context, gameInput)
        FrameLayout(context).apply {
            addView(
                gameSurface,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                controls,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
    }

    LaunchedEffect(Unit) {
        providerReady = false
        providerInfo = withContext(Dispatchers.IO) {
            val nativeDirectory = File(context.applicationInfo.nativeLibraryDir)
            val library = File(nativeDirectory, "libmobileglues.so")
            val host = File(nativeDirectory, "libnexor_gamehost.so")
            when {
                !library.isFile ->
                    "ERROR: MobileGlues не извлечён из APK в nativeLibraryDir."
                !host.isFile ->
                    "ERROR: В APK отсутствует нативный JVM host. Нужна версия 0.9.9+."
                !host.canExecute() ->
                    "ERROR: Android не разрешил запуск APK-бинарника JVM host."
                else ->
                    "OK: MobileGlues и APK-host найдены; HotSpot будет создан в отдельном процессе."
            }
        }
        providerReady = providerInfo.startsWith("OK:")
    }

    DisposableEffect(activeGame) {
        val active = activeGame
        onDispose {
            gameSurface.stopFrameStreaming()
            active?.session?.stop()
            active?.framebuffer?.close()
        }
    }

    fun launchMinecraft() {
        if (preparing || gameStarted || !surfaceReady || !providerReady) return
        scope.launch {
            preparing = true
            launchStatus = if (modpack == null) "Готовим Minecraft $version и Android LWJGL 3.3.1…" else "Готовим сборку ${modpack.name} и её загрузчик…"
            try {
                val gameDirectory = File(context.filesDir, "minecraft")
                val targetGameVersion = modpack?.minecraftVersion ?: version
                val launchProfileId = if (modpack == null) {
                    targetGameVersion
                } else {
                    check(withContext(Dispatchers.IO) {
                        ModpackStore.list(gameDirectory).any { it.id == modpack.id && it == modpack }
                    }) { "Сборка не найдена или её профиль был изменён." }
                    val baseMetadataFile = File(
                        File(gameDirectory, "versions/$targetGameVersion"),
                        "$targetGameVersion.effective.json"
                    )
                    val baseMetadata = withContext(Dispatchers.IO) {
                        check(baseMetadataFile.isFile) {
                            "Сначала установи Minecraft $targetGameVersion на вкладке «Версии»."
                        }
                        JSONObject(baseMetadataFile.readText(Charsets.UTF_8))
                    }
                    val baseJava = baseMetadata.optJSONObject("javaVersion")?.optInt("majorVersion") ?: 8
                    val installerRuntimeMajor = JavaRuntimeManager.runtimeMajorFor(baseJava)
                        ?: throw IllegalStateException("Для Minecraft нужна Java $baseJava; Android runtime не найден.")
                    check(JavaRuntimeManager.isInstalled(context.filesDir, installerRuntimeMajor)) {
                        "Сначала установи Android OpenJDK $installerRuntimeMajor на главной странице."
                    }
                    val installerRuntime = JavaRuntimeManager.runtimeHome(context.filesDir, installerRuntimeMajor)
                    val progress: suspend (String) -> Unit = { message ->
                        withContext(Dispatchers.Main.immediate) { launchStatus = message }
                    }
                    val installedProfile = when (modpack.loader) {
                        "fabric" -> withContext(Dispatchers.IO) {
                            FabricProfileInstaller.findInstalledProfile(targetGameVersion, gameDirectory)
                        }?.takeIf { File(gameDirectory, "versions/$it/$it.effective.json").isFile }
                            ?: FabricProfileInstaller.install(targetGameVersion, gameDirectory, progress).profileId
                        "quilt" -> withContext(Dispatchers.IO) {
                            QuiltProfileInstaller.findInstalledProfile(targetGameVersion, gameDirectory)
                        }?.takeIf { File(gameDirectory, "versions/$it/$it.effective.json").isFile }
                            ?: QuiltProfileInstaller.install(targetGameVersion, gameDirectory, progress).profileId
                        "forge" -> withContext(Dispatchers.IO) {
                            ForgeNeoForgeInstaller.findInstalledProfileId(
                                gameDirectory, targetGameVersion, ExternalModLoader.FORGE
                            )
                        }?.takeIf { File(gameDirectory, "versions/$it/$it.effective.json").isFile }
                            ?: ForgeNeoForgeInstaller.install(
                                ExternalModLoader.FORGE,
                                targetGameVersion,
                                gameDirectory,
                                installerRuntime,
                                progress
                            ).profileId
                        "neoforge" -> withContext(Dispatchers.IO) {
                            ForgeNeoForgeInstaller.findInstalledProfileId(
                                gameDirectory, targetGameVersion, ExternalModLoader.NEOFORGE
                            )
                        }?.takeIf { File(gameDirectory, "versions/$it/$it.effective.json").isFile }
                            ?: ForgeNeoForgeInstaller.install(
                                ExternalModLoader.NEOFORGE,
                                targetGameVersion,
                                gameDirectory,
                                installerRuntime,
                                progress
                            ).profileId
                        else -> throw IllegalStateException("Неизвестный загрузчик сборки: ${modpack.loader}")
                    }
                    val modsDirectory = withContext(Dispatchers.IO) {
                        ModpackStore.modsDirectory(gameDirectory, modpack.id)
                    }
                    check(modsDirectory.isDirectory && modsDirectory.parentFile?.isDirectory == true) {
                        "Папка модов сборки не создана."
                    }
                    installedProfile
                }
                val metadataFile = File(
                    File(gameDirectory, "versions/$launchProfileId"),
                    "$launchProfileId.effective.json"
                )
                val metadata = withContext(Dispatchers.IO) {
                    check(metadataFile.isFile) {
                        "Эффективный JSON профиля $launchProfileId не найден."
                    }
                    JSONObject(metadataFile.readText(Charsets.UTF_8))
                }
                val requestedJava = metadata.optJSONObject("javaVersion")?.optInt("majorVersion") ?: 8
                val runtimeMajor = JavaRuntimeManager.runtimeMajorFor(requestedJava)
                    ?: throw IllegalStateException(
                        "Для этого профиля нужна Java $requestedJava; совместимый Android runtime не найден."
                    )
                check(JavaRuntimeManager.isInstalled(context.filesDir, runtimeMajor)) {
                    "Сначала установи Android OpenJDK $runtimeMajor на главной странице."
                }

                launchStatus = "Проверяем библиотеки сборки и собираем параметры JVM…"
                val nativeDirectory = File(gameDirectory, "native/android-arm64")
                val selectedInstanceDirectory = if (modpack == null) {
                    gameDirectory
                } else {
                    ModpackStore.instanceDirectory(gameDirectory, modpack.id)
                }
                val plan = withContext(Dispatchers.IO) {
                    MinecraftLaunchPlanBuilder.build(
                        versionId = launchProfileId,
                        metadata = metadata,
                        gameDirectory = gameDirectory,
                        runtimeHome = JavaRuntimeManager.runtimeHome(context.filesDir, runtimeMajor),
                        playerName = playerName,
                        width = gameFrame.width.takeIf { it > 0 },
                        height = gameFrame.height.takeIf { it > 0 },
                        instanceDirectory = selectedInstanceDirectory
                    )
                }
                check(plan.windowingBackend == MinecraftWindowingBackend.GLFW) {
                    "Для этой версии выбран backend ${plan.windowingBackend.displayName}; сейчас подключён только LWJGL 3 / GLFW."
                }
                val configuration = MinecraftLaunchBackend.prepare(
                    plan = plan,
                    runtimeHome = JavaRuntimeManager.runtimeHome(context.filesDir, runtimeMajor),
                    gameRoot = gameDirectory,
                    nativeLibraryDirectory = nativeDirectory,
                    dependencyDirectory = JavaRuntimeManager.dependencyDirectory(
                        context.filesDir,
                        runtimeMajor
                    ),
                    launcherNativeLibraryDirectory = File(context.applicationInfo.nativeLibraryDir)
                )
                launchStatus = "Запускаем APK-host, поднимаем HotSpot и канал вывода кадров…"
                val (session, framebuffer) = withContext(Dispatchers.IO) {
                    AndroidGameProcessSession.start(
                        configuration,
                        JavaRuntimeManager.dependencyDirectory(context.filesDir, runtimeMajor),
                        context.filesDir,
                        File(context.applicationInfo.nativeLibraryDir)
                    )
                }
                gameSurface.startFrameStreaming(framebuffer)
                activeGame = ActiveGameSession(session, framebuffer)
                session.startMonitoring(
                    scope = scope,
                    onMessage = { message ->
                        scope.launch { launchStatus = message.take(500) }
                    },
                    onExit = { exitCode ->
                        scope.launch {
                            gameStarted = false
                            preparing = false
                            launchStatus = if (exitCode == 0) {
                                "Игровой процесс завершился."
                            } else {
                                "Игровой процесс завершился с кодом $exitCode. Смотри журнал выше."
                            }
                            activeGame = null
                        }
                    }
                )
                gameStarted = true
                preparing = false
                launchStatus = "Отдельная HotSpot JVM запущена; ждём окно GLFW и первые кадры…"
            } catch (error: Exception) {
                launchStatus = "Не удалось запустить Minecraft: ${error.message ?: error.javaClass.simpleName}"
                gameStarted = false
            } finally {
                preparing = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onBack,
                enabled = !preparing && !gameStarted,
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.ArrowBack, contentDescription = null)
                Spacer(Modifier.height(2.dp))
                Text("Назад")
            }
            Spacer(Modifier.weight(1f))
            Text(
                if (modpack == null) "MINECRAFT $version" else "СБОРКА · ${modpack.name}",
                color = GameSurfaceGreen,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            AndroidView(
                factory = { gameFrame },
                modifier = Modifier.fillMaxSize()
            )
        }

        Surface(
            color = GameSurfacePanel,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    if (surfaceReady) "ANDROID WINDOW: READY" else "ANDROID WINDOW: WAITING",
                    color = if (surfaceReady) GameSurfaceGreen else GameSurfaceMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(surfaceInfo, color = Color.White, fontSize = 11.sp)
                Text(
                    providerInfo,
                    color = if (providerReady) GameSurfaceGreen else GameSurfaceMuted,
                    fontSize = 10.sp
                )
                Text(
                    launchStatus,
                    color = if (launchStatus.startsWith("Не удалось") || launchStatus.startsWith("Запуск HotSpot")) GameSurfaceRed else Color.White,
                    fontSize = 11.sp
                )
            }
        }

        Button(
            onClick = { launchMinecraft() },
            enabled = surfaceReady && providerReady && !preparing && !gameStarted &&
                AndroidMinecraftBackendRegistry.separateGameProcessSupported,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = GameSurfaceGreen,
                contentColor = Color(0xFF0B1110)
            ),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null)
            Spacer(Modifier.height(2.dp))
            Text(
                when {
                    preparing -> "ПОДГОТОВКА…"
                    gameStarted -> "СЕАНС ЗАПУЩЕН"
                    !AndroidMinecraftBackendRegistry.separateGameProcessSupported -> "ИГРОВОЙ ПРОЦЕСС НЕДОСТУПЕН"
                    else -> "ЗАПУСТИТЬ MINECRAFT"
                },
                fontWeight = FontWeight.Bold
            )
        }

        Text(
            "Minecraft работает в отдельной HotSpot JVM. Кадры выводятся через общий EGL framebuffer, управление передаётся по локальному IPC. На отдельных устройствах возможны ограничения MobileGlues или запуска bin/java.",
            color = GameSurfaceMuted,
            fontSize = 10.sp
        )
    }
}
