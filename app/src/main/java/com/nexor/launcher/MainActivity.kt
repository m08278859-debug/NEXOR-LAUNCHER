package com.nexor.launcher

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private val Night = Color(0xFF0B1110)
private val Panel = Color(0xFF151F1C)
private val Green = Color(0xFF55E39A)
private val Muted = Color(0xFF9BAAA3)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NexorApp() }
    }
}

private enum class Page(val label: String) {
    HOME("Главная"), VERSIONS("Версии"), MODS("Моды"), SETTINGS("Настройки"), GRAPHICS_TEST("Тест графики")
}

@Composable
private fun NexorApp() {
    var page by remember { mutableStateOf(Page.HOME) }
    var selectedVersion by remember { mutableStateOf("1.20.1") }
    var versions by remember { mutableStateOf(emptyList<MinecraftVersion>()) }
    var catalogLoading by remember { mutableStateOf(true) }
    var installing by remember { mutableStateOf(false) }
    var installStatus by remember { mutableStateOf("Подключаемся к каталогу Mojang…") }
    var runtimeMajor by remember { mutableIntStateOf(17) }
    var runtimeStatus by remember { mutableStateOf("Java 17 ещё не установлена") }
    var runtimeInstalling by remember { mutableStateOf(false) }
    var planChecking by remember { mutableStateOf(false) }
    var planStatus by remember { mutableStateOf("План запуска ещё не проверялся") }

    val context = LocalContext.current
    var playerName by remember {
        mutableStateOf(
            context.getSharedPreferences("nexor_launcher", 0)
                .getString("player_name", OfflinePlayerProfile.DEFAULT_NAME)
                ?: OfflinePlayerProfile.DEFAULT_NAME
        )
    }
    var accountSession by remember { mutableStateOf<MinecraftAccountSession?>(null) }
    var microsoftClientId by remember {
        mutableStateOf(
            context.getSharedPreferences("nexor_launcher", 0)
                .getString("microsoft_client_id", "") ?: ""
        )
    }
    var authBusy by remember { mutableStateOf(false) }
    var authStatus by remember { mutableStateOf("Учётная запись Minecraft не подключена.") }
    var deviceCodePrompt by remember { mutableStateOf<MicrosoftDeviceCodePrompt?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val auth = MicrosoftMinecraftAuth(context)
        accountSession = if (microsoftClientId.isNotBlank()) {
            auth.restoreSession(microsoftClientId)
        } else {
            auth.currentSession()
        }
        accountSession?.let { session ->
            playerName = session.playerName
            context.getSharedPreferences("nexor_launcher", 0)
                .edit().putString("player_name", session.playerName).apply()
            authStatus = if (session.expiresAtEpochSeconds > System.currentTimeMillis() / 1000L) {
                "Вход выполнен: ${session.playerName}"
            } else {
                "Сессия истекла. Подключи Client ID и войди снова."
            }
        }
    }

    LaunchedEffect(runtimeMajor) {
        runtimeStatus = if (JavaRuntimeManager.isInstalled(context.filesDir, runtimeMajor)) {
            "Установлена: Java $runtimeMajor. Нажми кнопку для проверки JVM."
        } else {
            "Java $runtimeMajor ещё не установлена"
        }
    }

    LaunchedEffect(Unit) {
        catalogLoading = true
        try {
            val loaded = MojangVersionCatalog.load()
            versions = loaded
            if (loaded.none { it.id == selectedVersion }) {
                selectedVersion = loaded.firstOrNull { it.type == "release" }?.id
                    ?: loaded.firstOrNull()?.id.orEmpty()
            }
            installStatus = "В каталоге Mojang найдено версий: ${loaded.size}"
        } catch (error: Exception) {
            installStatus = "Каталог не загрузился: ${error.message ?: "ошибка сети"}"
        } finally {
            catalogLoading = false
        }
    }

    fun installSelectedVersion() {
        val selected = versions.firstOrNull { it.id == selectedVersion }
        if (selected == null || installing) return
        scope.launch {
            installing = true
            try {
                val gameDirectory = File(context.filesDir, "minecraft")
                val result = MinecraftInstaller().install(selected, gameDirectory) { message ->
                    withContext(Dispatchers.Main.immediate) { installStatus = message }
                }
                val recommendedRuntime = JavaRuntimeManager.runtimeMajorFor(result.requiredJavaMajor)
                if (recommendedRuntime != null) {
                    runtimeMajor = recommendedRuntime
                    runtimeStatus = "Для Minecraft Java ${result.requiredJavaMajor} подходит Android OpenJDK $recommendedRuntime."
                } else {
                    runtimeStatus = "Для этой версии нужна Java ${result.requiredJavaMajor}; Android-runtime пока не подключён."
                }
                installStatus = "Файлы ${result.versionId} готовы: клиент, ${result.downloadedLibraries} библиотек, ${result.downloadedAssets} ресурсов, виртуальных ссылок: ${result.virtualizedAssets}, конфиг логирования: ${if (result.downloadedLoggingConfig) "да" else "нет"}. Требуется Java ${result.requiredJavaMajor}. Запуск игры ещё не подключён."
            } catch (error: Exception) {
                installStatus = "Ошибка установки: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                installing = false
            }
        }
    }

    fun installOrCheckJava(majorVersion: Int) {
        if (runtimeInstalling) return
        scope.launch {
            runtimeInstalling = true
            try {
                val runtimeHome = if (JavaRuntimeManager.isInstalled(context.filesDir, majorVersion)) {
                    JavaRuntimeManager.runtimeHome(context.filesDir, majorVersion)
                } else {
                    JavaRuntimeManager.install(context.filesDir, majorVersion) { message ->
                        withContext(Dispatchers.Main.immediate) { runtimeStatus = message }
                    }
                }
                runtimeStatus = "Проверяем нативную библиотеку HotSpot $majorVersion…"
                val dependencyDirectory = JavaRuntimeManager.dependencyDirectory(context.filesDir, majorVersion)
                val result = withContext(Dispatchers.IO) {
                    JavaRuntimeBridge.validateRuntime(
                        runtimeHome.absolutePath,
                        dependencyDirectory.absolutePath
                    )
                }
                check(result.startsWith("OK: native HotSpot library validated")) { result }
                runtimeStatus = "OK: OpenJDK $majorVersion · нативная библиотека проверена. JVM пока не запущена."
            } catch (error: Exception) {
                runtimeStatus = "Ошибка Java: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                runtimeInstalling = false
            }
        }
    }

    fun beginMicrosoftSignIn() {
        if (authBusy) return
        scope.launch {
            authBusy = true
            authStatus = "Запрашиваем одноразовый код Microsoft…"
            deviceCodePrompt = null
            try {
                val session = MicrosoftMinecraftAuth(context).signIn(microsoftClientId) { prompt ->
                    deviceCodePrompt = prompt
                    authStatus = "Открой страницу Microsoft, введи показанный код и подтверди вход."
                }
                accountSession = session
                playerName = session.playerName
                context.getSharedPreferences("nexor_launcher", 0)
                    .edit().putString("player_name", session.playerName).apply()
                authStatus = "Аккаунт подключён: ${session.playerName}. Право доступа к Minecraft Java подтверждено."
                deviceCodePrompt = null
            } catch (error: Exception) {
                authStatus = "Вход не завершён: ${error.message ?: error.javaClass.simpleName}"
                deviceCodePrompt = null
            } finally {
                authBusy = false
            }
        }
    }

    fun openMicrosoftDeviceLogin() {
        val prompt = deviceCodePrompt ?: return
        val uri = Uri.parse(prompt.verificationUri)
        val trustedHost = uri.host?.lowercase() in setOf("microsoft.com", "www.microsoft.com", "login.microsoftonline.com")
        if (uri.scheme != "https" || !trustedHost) {
            authStatus = "Microsoft вернул неподдерживаемый адрес страницы входа."
            return
        }
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { authStatus = "Не удалось открыть страницу Microsoft: ${it.message ?: "ошибка"}" }
    }

    fun signOutOfMinecraft() {
        MicrosoftMinecraftAuth(context).signOut()
        accountSession = null
        deviceCodePrompt = null
        authStatus = "Аккаунт отключён. Локальный ник не является онлайн-сессией."
    }

    fun inspectLaunchPlan() {
        if (planChecking) return
        scope.launch {
            planChecking = true
            planStatus = "Проверяем установленные файлы и аргументы…"
            try {
                val gameDirectory = File(context.filesDir, "minecraft")
                val versionDirectory = File(File(gameDirectory, "versions"), selectedVersion)
                val effectiveMetadataFile = File(versionDirectory, "$selectedVersion.effective.json")
                check(effectiveMetadataFile.isFile) {
                    "Сначала установи Minecraft $selectedVersion на вкладке «Версии»."
                }
                val metadata = withContext(Dispatchers.IO) {
                    JSONObject(effectiveMetadataFile.readText(Charsets.UTF_8))
                }
                val requiredJava = metadata.optJSONObject("javaVersion")?.optInt("majorVersion") ?: 8
                val runtimeMajorForGame = JavaRuntimeManager.runtimeMajorFor(requiredJava)
                    ?: throw IllegalStateException("Для Minecraft нужна Java $requiredJava; подходящий Android-runtime пока не подключён.")
                check(JavaRuntimeManager.isInstalled(context.filesDir, runtimeMajorForGame)) {
                    "Сначала установи Android OpenJDK $runtimeMajorForGame на главной странице."
                }
                val plan = withContext(Dispatchers.IO) {
                    MinecraftLaunchPlanBuilder.build(
                        versionId = selectedVersion,
                        metadata = metadata,
                        gameDirectory = gameDirectory,
                        runtimeHome = JavaRuntimeManager.runtimeHome(context.filesDir, runtimeMajorForGame),
                        playerName = playerName,
                        session = accountSession?.takeIf {
                            it.expiresAtEpochSeconds > System.currentTimeMillis() / 1000L
                        }
                    )
                }
                val launchConfigurationCheck = withContext(Dispatchers.IO) {
                    runCatching {
                        MinecraftLaunchConfigurationBuilder.build(
                            plan = plan,
                            runtimeHome = JavaRuntimeManager.runtimeHome(context.filesDir, runtimeMajorForGame),
                            gameRoot = gameDirectory,
                            nativeLibraryDirectory = File(gameDirectory, "native/android-arm64")
                        )
                    }
                }
                val missing = plan.unresolvedPlaceholders.take(6).joinToString(", ")
                val absentLibraries = plan.missingLibraries.take(4).joinToString(", ")
                val absentFiles = plan.missingFiles.take(4).joinToString(", ")
                planStatus = buildString {
                    append("План собран: Java ${plan.javaMajor}, движок ${plan.windowingBackend.displayName}, главный класс ${plan.mainClass}, ")
                    append("classpath-файлов: ${plan.classpath.size}, отсутствует библиотек: ${plan.missingLibraries.size}, ")
                    append("недостающих файлов: ${plan.missingFiles.size}, ресурсов: ${plan.missingAssetObjects}, ")
                    append("отфильтровано библиотек: ${plan.skippedLibraries}. ")
                    if (plan.missingLibraries.isNotEmpty()) {
                        append("Библиотеки: ")
                        append(absentLibraries)
                        if (plan.missingLibraries.size > 4) append(" и другие")
                        append(". ")
                    }
                    if (plan.missingFiles.isNotEmpty()) {
                        append("Файлы: ")
                        append(absentFiles)
                        if (plan.missingFiles.size > 4) append(" и другие")
                        append(". ")
                    }
                    if (plan.unresolvedPlaceholders.isEmpty()) {
                        append("Незаполненных подстановок нет.")
                    } else {
                        append("Не заполнены параметры: ")
                        append(missing)
                        if (plan.unresolvedPlaceholders.size > 6) append(" и другие")
                        append(".")
                    }
                    if (launchConfigurationCheck.isSuccess) {
                        append(" Конфигурация JVM прошла проверку, но сам игровой движок ещё не подключён.")
                    } else {
                        append(" Запуск заблокирован: ")
                        append(launchConfigurationCheck.exceptionOrNull()?.message ?: "Android backend не готов")
                        append(".")
                    }
                    append(" Это проверка подготовки, не запуск игры.")
                }
            } catch (error: Exception) {
                planStatus = "Проверка не пройдена: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                planChecking = false
            }
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Green,
            background = Night,
            surface = Panel,
            onBackground = Color.White,
            onSurface = Color.White
        )
    ) {
        Scaffold(
            containerColor = Night,
            bottomBar = {
                NavigationBar(containerColor = Panel) {
                    Page.entries.filter { it != Page.GRAPHICS_TEST }.forEach { item ->
                        NavigationBarItem(
                            selected = page == item,
                            onClick = { page = item },
                            icon = {
                                Icon(
                                    when (item) {
                                        Page.HOME -> Icons.Default.Home
                                        Page.VERSIONS -> Icons.Default.ViewList
                                        Page.MODS -> Icons.Default.Extension
                                        Page.SETTINGS -> Icons.Default.Settings
                                        Page.GRAPHICS_TEST -> Icons.Default.Memory
                                    },
                                    contentDescription = item.label
                                )
                            },
                            label = { Text(item.label, fontSize = 10.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Green,
                                selectedTextColor = Green,
                                indicatorColor = Green.copy(alpha = .13f),
                                unselectedIconColor = Muted,
                                unselectedTextColor = Muted
                            )
                        )
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(42.dp).background(Green.copy(alpha = .14f), RoundedCornerShape(13.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("N", color = Green, fontWeight = FontWeight.Black, fontSize = 25.sp)
                    }
                    Spacer(Modifier.width(11.dp))
                    Column {
                        Text("NEXOR", color = Color.White, fontWeight = FontWeight.Black, fontSize = 19.sp, letterSpacing = 2.sp)
                        Text("MINECRAFT LAUNCHER", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    Surface(color = Green.copy(alpha = .12f), shape = RoundedCornerShape(20.dp)) {
                        Text("ALPHA 0.9.1", color = Green, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(24.dp))
                when (page) {
                    Page.HOME -> HomePage(
                        version = selectedVersion,
                        playerName = playerName,
                        status = installStatus,
                        runtimeStatus = runtimeStatus,
                        runtimeInstalling = runtimeInstalling,
                        runtimeMajor = runtimeMajor,
                        onRuntimeMajorChange = { runtimeMajor = it },
                        onInstallRuntime = { installOrCheckJava(runtimeMajor) },
                        planStatus = planStatus,
                        planChecking = planChecking,
                        onInspectLaunchPlan = { inspectLaunchPlan() },
                        onVersions = { page = Page.VERSIONS }
                    )
                    Page.VERSIONS -> VersionsPage(
                        versions = versions,
                        selected = selectedVersion,
                        catalogLoading = catalogLoading,
                        installing = installing,
                        status = installStatus,
                        onSelect = { selectedVersion = it },
                        onInstall = { installSelectedVersion() },
                        onRefresh = {
                            scope.launch {
                                catalogLoading = true
                                try {
                                    versions = MojangVersionCatalog.load()
                                    installStatus = "Каталог обновлён: ${versions.size} версий"
                                } catch (error: Exception) {
                                    installStatus = "Ошибка каталога: ${error.message ?: "сеть недоступна"}"
                                } finally {
                                    catalogLoading = false
                                }
                            }
                        }
                    )
                    Page.MODS -> ModsPage(
                        version = selectedVersion,
                        gameDirectory = File(context.filesDir, "minecraft"),
                        playerName = playerName,
                        accountSession = accountSession?.takeIf {
                            it.expiresAtEpochSeconds > System.currentTimeMillis() / 1000L
                        }
                    )
                    Page.SETTINGS -> SettingsPage(
                        playerName = playerName,
                        accountSession = accountSession,
                        microsoftClientId = microsoftClientId,
                        authBusy = authBusy,
                        authStatus = authStatus,
                        deviceCodePrompt = deviceCodePrompt,
                        onMicrosoftClientIdChange = { value ->
                            microsoftClientId = value
                            context.getSharedPreferences("nexor_launcher", 0)
                                .edit().putString("microsoft_client_id", value.trim()).apply()
                        },
                        onSignIn = { beginMicrosoftSignIn() },
                        onOpenDeviceLogin = { openMicrosoftDeviceLogin() },
                        onSignOut = { signOutOfMinecraft() },
                        onSavePlayerName = { savedName ->
                            playerName = savedName
                            context.getSharedPreferences("nexor_launcher", 0)
                                .edit().putString("player_name", savedName).apply()
                        },
                        onOpenGraphics = { page = Page.GRAPHICS_TEST }
                    )
                    Page.GRAPHICS_TEST -> GraphicsTestPage()
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun HomePage(
    version: String,
    playerName: String,
    status: String,
    runtimeStatus: String,
    runtimeInstalling: Boolean,
    runtimeMajor: Int,
    onRuntimeMajorChange: (Int) -> Unit,
    onInstallRuntime: () -> Unit,
    planStatus: String,
    planChecking: Boolean,
    onInspectLaunchPlan: () -> Unit,
    onVersions: () -> Unit
) {
    Text("ТВОЯ ИГРА. ТВОИ ПРАВИЛА.", color = Muted, fontSize = 11.sp, letterSpacing = 1.4.sp)
    Spacer(Modifier.height(14.dp))
    Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text("Добро пожаловать", fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text("Собирай свою Minecraft-среду в одном месте.", color = Muted, fontSize = 13.sp)
            Text("Офлайн-профиль: $playerName", color = Green, fontSize = 12.sp)
            Spacer(Modifier.height(22.dp))
            Text("ВЫБРАННАЯ ВЕРСИЯ", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(version, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Green)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onVersions) { Text("Выбрать") }
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onVersions,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("ВЕРСИИ И УСТАНОВКА", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            Text(status, color = Muted, fontSize = 11.sp)
            Spacer(Modifier.height(14.dp))
            Text("ANDROID JAVA RUNTIME", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(8, 17, 21, 25).chunked(2).forEach { rowMajors ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowMajors.forEach { major ->
                            OutlinedButton(
                                onClick = { onRuntimeMajorChange(major) },
                                enabled = !runtimeInstalling,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (runtimeMajor == major) Green.copy(alpha = .16f) else Color.Transparent,
                                    contentColor = if (runtimeMajor == major) Green else Muted
                                ),
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (runtimeMajor == major) Green else Muted.copy(alpha = .35f)
                                )
                            ) { Text("Java $major") }
                        }
                    }
                }
            }
            Text(
                when (runtimeMajor) {
                    8 -> "ARM64 · старые версии до 1.16.5"
                    17 -> "ARM64 · Minecraft 1.17–1.20.4"
                    21 -> "ARM64 · Minecraft 1.20.5–1.21.x"
                    25 -> "ARM64 · Minecraft 26.1+"
                    else -> "ARM64 · версия Java"
                },
                color = Color.White,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(runtimeStatus, color = if (runtimeStatus.startsWith("OK:")) Green else Muted, fontSize = 11.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onInstallRuntime,
                enabled = !runtimeInstalling,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Green),
                border = androidx.compose.foundation.BorderStroke(1.dp, Green.copy(alpha = .7f))
            ) {
                if (runtimeInstalling) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Green, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("ПОДКЛЮЧАЕМ JAVA…")
                } else {
                    Icon(Icons.Default.Memory, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (runtimeStatus.startsWith("OK:")) "ПРОВЕРИТЬ JAVA $runtimeMajor" else "УСТАНОВИТЬ / ПРОВЕРИТЬ JAVA $runtimeMajor")
                }
            }
            Text("Проверка библиотеки HotSpot не запускает JVM и не означает, что графический движок Minecraft уже готов.", color = Muted, fontSize = 10.sp)
            Spacer(Modifier.height(14.dp))
            OutlinedButton(
                onClick = onInspectLaunchPlan,
                enabled = !planChecking,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Green),
                border = androidx.compose.foundation.BorderStroke(1.dp, Green.copy(alpha = .7f))
            ) {
                if (planChecking) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Green, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("ПРОВЕРЯЕМ ПЛАН…")
                } else {
                    Icon(Icons.Default.CheckCircle, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("ПРОВЕРИТЬ ПОДГОТОВКУ К ЗАПУСКУ")
                }
            }
            Text(planStatus, color = Muted, fontSize = 11.sp)
            Text("Это только проверка файлов. Для реального запуска нужны действительный сеанс Minecraft и Android-графический адаптер.", color = Muted, fontSize = 10.sp)
        }
    }
    Spacer(Modifier.height(18.dp))
    Text("СЛЕДУЮЩИЕ СИСТЕМЫ", color = Muted, fontSize = 11.sp, letterSpacing = 1.2.sp)
    Spacer(Modifier.height(10.dp))
    FeatureCard(Icons.Default.PlayArrow, "Android Java Runtime", "Поддерживаются ARM64 OpenJDK 8, 17, 21 и 25 с проверкой SHA-256 и проверкой нативной библиотеки HotSpot через JNI.")
    FeatureCard(Icons.Default.Extension, "Forge / Fabric / NeoForge", "Модифицированные профили подключим после базового запуска.")
    FeatureCard(Icons.Default.Security, "Проверка файлов", "Загружаемые файлы проверяются по SHA-1 из метаданных Mojang.")
}

@Composable
private fun FeatureCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String) {
    Surface(color = Panel, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 9.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = Green, modifier = Modifier.size(25.dp))
            Spacer(Modifier.width(13.dp))
            Column {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun VersionsPage(
    versions: List<MinecraftVersion>,
    selected: String,
    catalogLoading: Boolean,
    installing: Boolean,
    status: String,
    onSelect: (String) -> Unit,
    onInstall: () -> Unit,
    onRefresh: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf("all") }
    var oldestFirst by remember { mutableStateOf(false) }
    val typeFilters = listOf(
        "all" to "Все",
        "pre_classic" to "Pre-Classic",
        "classic" to "Classic",
        "indev" to "Indev",
        "infdev" to "Infdev",
        "alpha" to "Alpha",
        "old_beta" to "Beta",
        "release" to "Релизы",
        "snapshot" to "Снимки"
    )
    val filtered = remember(versions, search, selectedType, oldestFirst) {
        MojangVersionCatalog.filterVersions(versions, search, selectedType, oldestFirst)
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ВЕРСИИ MINECRAFT", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("${versions.size} записей из официального каталога", color = Muted, fontSize = 11.sp)
            }
            IconButton(onClick = onRefresh, enabled = !catalogLoading && !installing) {
                Icon(Icons.Default.Refresh, contentDescription = "Обновить каталог", tint = Green)
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Найти версию…") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Green,
                unfocusedBorderColor = Muted.copy(alpha = .4f),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = Green
            )
        )
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            typeFilters.forEach { (type, label) ->
                FilterChip(
                    selected = selectedType == type,
                    onClick = { selectedType = type },
                    label = { Text(label, fontSize = 11.sp) }
                )
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { oldestFirst = !oldestFirst }) {
                Icon(
                    if (oldestFirst) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                    contentDescription = null
                )
                Spacer(Modifier.width(5.dp))
                Text(if (oldestFirst) "Сначала старые" else "Сначала новые")
            }
            Spacer(Modifier.weight(1f))
            Text("${filtered.size} версий", color = Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(4.dp))
        Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(status, color = Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onInstall,
                    enabled = !catalogLoading && !installing && versions.any { it.id == selected },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (installing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Night, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("ЗАГРУЗКА…")
                    } else {
                        Icon(Icons.Default.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("ЗАГРУЗИТЬ $selected")
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (catalogLoading && versions.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Green)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { version ->
                    Surface(
                        color = if (version.id == selected) Green.copy(alpha = .12f) else Panel,
                        shape = RoundedCornerShape(13.dp),
                        modifier = Modifier.fillMaxWidth().clickable { onSelect(version.id) }
                    ) {
                        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (version.type == "release") Icons.Default.CheckCircle else Icons.Default.Science,
                                contentDescription = null,
                                tint = if (version.id == selected) Green else Muted
                            )
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                Text(version.id, fontWeight = FontWeight.SemiBold)
                                Text(MojangVersionCatalog.eraLabel(version), color = Muted, fontSize = 10.sp)
                            }
                            if (version.id == selected) Icon(Icons.Default.Done, contentDescription = "Выбрано", tint = Green)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModsPage(
    version: String,
    gameDirectory: File,
    playerName: String,
    accountSession: MinecraftAccountSession?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val loaders = listOf(
        "fabric" to "Fabric",
        "forge" to "Forge",
        "neoforge" to "NeoForge",
        "quilt" to "Quilt"
    )
    var loader by remember { mutableStateOf("fabric") }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<ModrinthProject>()) }
    var installed by remember(version, loader) {
        mutableStateOf(ModsStore.list(gameDirectory, version, loader))
    }
    var busyAction by remember { mutableStateOf("") }
    var status by remember {
        mutableStateOf("Поиск по Modrinth и импорт JAR-файлов с устройства.")
    }
    var pendingRemoval by remember { mutableStateOf<InstalledMod?>(null) }
    var fabricProfileId by remember(version) {
        mutableStateOf(FabricProfileInstaller.findInstalledProfile(version, gameDirectory))
    }

    fun refreshInstalled() {
        installed = ModsStore.list(gameDirectory, version, loader)
    }

    fun installFabricProfile() {
        if (busyAction.isNotEmpty()) return
        scope.launch {
            busyAction = "fabric-install"
            status = "Подготавливаем Fabric…"
            try {
                val result = FabricProfileInstaller.install(version, gameDirectory) { message ->
                    withContext(Dispatchers.Main.immediate) { status = message }
                }
                fabricProfileId = result.profileId
                status = "Fabric ${result.loaderVersion} установлен. Библиотек: ${result.downloadedLibraries}. Моды хранятся отдельно в профиле."
            } catch (error: Exception) {
                status = "Установка Fabric не выполнена: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                busyAction = ""
            }
        }
    }

    fun inspectFabricProfile() {
        val profileId = fabricProfileId ?: return
        if (busyAction.isNotEmpty()) return
        scope.launch {
            busyAction = "fabric-check"
            status = "Проверяем профиль Fabric и файлы…"
            try {
                val metadataFile = File(File(gameDirectory, "versions/$profileId"), "$profileId.effective.json")
                val metadata = withContext(Dispatchers.IO) {
                    check(metadataFile.isFile) { "Файл профиля Fabric не найден" }
                    JSONObject(metadataFile.readText(Charsets.UTF_8))
                }
                val javaMajor = metadata.optJSONObject("javaVersion")?.optInt("majorVersion") ?: 8
                val runtimeMajorForProfile = JavaRuntimeManager.runtimeMajorFor(javaMajor)
                    ?: throw IllegalStateException("Профилю нужна Java $javaMajor; подходящий Android-runtime пока не подключён.")
                check(JavaRuntimeManager.isInstalled(context.filesDir, runtimeMajorForProfile)) {
                    "Сначала установи Android OpenJDK $runtimeMajorForProfile на главной странице."
                }
                val plan = withContext(Dispatchers.IO) {
                    MinecraftLaunchPlanBuilder.build(
                        versionId = profileId,
                        metadata = metadata,
                        gameDirectory = gameDirectory,
                        runtimeHome = JavaRuntimeManager.runtimeHome(context.filesDir, runtimeMajorForProfile),
                        playerName = playerName,
                        session = accountSession?.takeIf {
                            it.expiresAtEpochSeconds > System.currentTimeMillis() / 1000L
                        },
                        instanceDirectory = File(gameDirectory, "profiles/$version/fabric")
                    )
                }
                val launchConfigurationCheck = withContext(Dispatchers.IO) {
                    runCatching {
                        MinecraftLaunchConfigurationBuilder.build(
                            plan = plan,
                            runtimeHome = JavaRuntimeManager.runtimeHome(context.filesDir, runtimeMajorForProfile),
                            gameRoot = gameDirectory,
                            nativeLibraryDirectory = File(gameDirectory, "native/android-arm64")
                        )
                    }
                }
                status = buildString {
                    append("Профиль готов: ${plan.mainClass}; Java ${plan.javaMajor}; движок: ${plan.windowingBackend.displayName}; библиотек в classpath: ${plan.classpath.size}. ")
                    append("Не хватает библиотек: ${plan.missingLibraries.size}; файлов: ${plan.missingFiles.size}; ресурсов: ${plan.missingAssetObjects}. ")
                    if (plan.unresolvedPlaceholders.isNotEmpty()) {
                        append("Незаполненные параметры: ${plan.unresolvedPlaceholders.joinToString(", ")}. ")
                    }
                    if (launchConfigurationCheck.isSuccess) {
                        append("JVM-конфигурация проверена. Для запуска также нужен действительный сеанс Minecraft и Android-графический адаптер.")
                    } else {
                        append("Запуск пока заблокирован: ")
                        append(launchConfigurationCheck.exceptionOrNull()?.message ?: "Android backend не готов")
                        append(".")
                    }
                    append(" Это проверка, не запуск Minecraft.")
                }
            } catch (error: Exception) {
                status = "Профиль не готов: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                busyAction = ""
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                busyAction = "import"
                status = "Импортируем JAR-файл…"
                try {
                    val displayName = withContext(Dispatchers.IO) {
                        context.contentResolver.query(
                            uri,
                            arrayOf(OpenableColumns.DISPLAY_NAME),
                            null,
                            null,
                            null
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        } ?: "imported.jar"
                    }
                    val imported = withContext(Dispatchers.IO) {
                        val input = context.contentResolver.openInputStream(uri)
                            ?: throw IllegalStateException("Не удалось открыть выбранный файл")
                        input.use {
                            ModsStore.importJar(it, gameDirectory, version, loader, displayName)
                        }
                    }
                    status = "Добавлен ${imported.file.name}. JAR-архив проверен."
                    refreshInstalled()
                } catch (error: Exception) {
                    status = "Импорт не выполнен: ${error.message ?: error.javaClass.simpleName}"
                } finally {
                    busyAction = ""
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text("МОДЫ", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Minecraft $version · отдельная папка для каждого загрузчика", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            loaders.forEach { (id, label) ->
                val selected = loader == id
                OutlinedButton(
                    onClick = {
                        loader = id
                        status = "Выбран $label. Папка модов обновлена."
                    },
                    enabled = busyAction.isEmpty(),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 5.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selected) Green.copy(alpha = .14f) else Color.Transparent,
                        contentColor = if (selected) Green else Muted
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (selected) Green else Muted.copy(alpha = .3f)
                    )
                ) {
                    Text(label, fontSize = 11.sp)
                }
            }
        }
        if (loader == "fabric") {
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { installFabricProfile() },
                enabled = busyAction.isEmpty(),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night)
            ) {
                if (busyAction == "fabric-install") {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Night, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Default.Extension, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (fabricProfileId == null) "УСТАНОВИТЬ FABRIC" else "ОБНОВИТЬ FABRIC ПРОФИЛЬ")
            }
            if (fabricProfileId != null) {
                Text("Fabric профиль: $fabricProfileId", color = Green, fontSize = 10.sp)
                OutlinedButton(
                    onClick = { inspectFabricProfile() },
                    enabled = busyAction.isEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Green)
                ) {
                    if (busyAction == "fabric-check") {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Green, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("ПРОВЕРИТЬ MODDED-ПРОФИЛЬ")
                }
            }
        } else {
            Text(
                "Установка загрузчика $loader ещё не подключена. Эти файлы можно подготовить, но запуск профиля недоступен.",
                color = Muted,
                fontSize = 10.sp
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                filePicker.launch(arrayOf("application/java-archive", "application/octet-stream", "*/*"))
            },
            enabled = busyAction.isEmpty(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Green),
            border = androidx.compose.foundation.BorderStroke(1.dp, Green.copy(alpha = .7f))
        ) {
            Icon(Icons.Default.FolderOpen, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("ДОБАВИТЬ .JAR С ТЕЛЕФОНА")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(80) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Название мода на Modrinth") },
            placeholder = { Text("Например, Sodium") },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Green,
                unfocusedBorderColor = Muted.copy(alpha = .4f),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = Green
            )
        )
        Spacer(Modifier.height(6.dp))
        Button(
            onClick = {
                scope.launch {
                    busyAction = "search"
                    status = "Ищем совместимые моды на Modrinth…"
                    try {
                        results = withContext(Dispatchers.IO) {
                            ModrinthApi.search(query, version, loader)
                        }
                        status = "Найдено совместимых проектов: ${results.size}"
                    } catch (error: Exception) {
                        status = "Поиск не выполнен: ${error.message ?: error.javaClass.simpleName}"
                    } finally {
                        busyAction = ""
                    }
                }
            },
            enabled = busyAction.isEmpty(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night)
        ) {
            if (busyAction == "search") {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Night, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            } else {
                Icon(Icons.Default.Search, contentDescription = null)
                Spacer(Modifier.width(8.dp))
            }
            Text("НАЙТИ МОДЫ")
        }
        Text(status, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 7.dp))
        Text("Путь: profiles/$version/$loader/mods", color = Muted, fontSize = 10.sp)
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text("УСТАНОВЛЕНО (${installed.size})", color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            if (installed.isEmpty()) {
                item {
                    Text("В этой папке пока нет JAR-файлов.", color = Muted, fontSize = 12.sp)
                }
            }
            items(installed, key = { "installed:${it.file.name}" }) { mod ->
                Surface(color = Panel, shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(mod.file.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${formatModSize(mod.sizeBytes)} · ${if (mod.enabled) "включён" else "отключён"}",
                                color = Muted,
                                fontSize = 10.sp
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    busyAction = "file"
                                    try {
                                        withContext(Dispatchers.IO) {
                                            ModsStore.setEnabled(mod, !mod.enabled)
                                        }
                                        refreshInstalled()
                                        status = if (mod.enabled) "Мод отключён." else "Мод включён."
                                    } catch (error: Exception) {
                                        status = "Не удалось изменить мод: ${error.message}"
                                    } finally {
                                        busyAction = ""
                                    }
                                }
                            },
                            enabled = busyAction.isEmpty()
                        ) {
                            Icon(
                                if (mod.enabled) Icons.Default.ToggleOn else Icons.Default.ToggleOff,
                                contentDescription = if (mod.enabled) "Отключить" else "Включить",
                                tint = if (mod.enabled) Green else Muted
                            )
                        }
                        IconButton(
                            onClick = { pendingRemoval = mod },
                            enabled = busyAction.isEmpty()
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = Muted)
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(4.dp))
                Text("MODRINTH", color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            if (results.isEmpty()) {
                item {
                    Text("Выполни поиск, чтобы увидеть моды для выбранной версии и загрузчика.", color = Muted, fontSize = 12.sp)
                }
            }
            items(results, key = { "project:${it.projectId}" }) { project ->
                Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(project.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("Автор: ${project.author} · загрузок: ${project.downloads}", color = Muted, fontSize = 10.sp)
                        if (project.description.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(project.description, color = Muted, fontSize = 11.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                scope.launch {
                                    busyAction = project.projectId
                                    status = "Загружаем ${project.title}…"
                                    try {
                                        val result = withContext(Dispatchers.IO) {
                                            ModrinthApi.downloadAndInstall(project, gameDirectory, version, loader)
                                        }
                                        refreshInstalled()
                                        status = "Установлен ${result.rootMod.file.name}; SHA-512 проверен. Вместе с обязательными зависимостями установлено файлов: ${result.installedMods.size}."
                                    } catch (error: Exception) {
                                        status = "Не удалось скачать мод: ${error.message ?: error.javaClass.simpleName}"
                                    } finally {
                                        busyAction = ""
                                    }
                                }
                            },
                            enabled = busyAction.isEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (busyAction == project.projectId) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Night, strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                            } else {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("СКАЧАТЬ .JAR")
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Важно: менеджер сохраняет и проверяет JAR, но Fabric-профиль теперь можно установить и проверить. Для запуска игры нужны действительный сеанс Minecraft и Android-графический адаптер.",
                    color = Muted,
                    fontSize = 10.sp
                )
            }
        }
    }

    if (pendingRemoval != null) {
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("Удалить мод?") },
            text = { Text("Файл ${pendingRemoval?.file?.name} будет удалён из папки этого профиля.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = pendingRemoval
                        pendingRemoval = null
                        if (target != null) {
                            scope.launch {
                                busyAction = "remove"
                                try {
                                    withContext(Dispatchers.IO) { ModsStore.remove(target) }
                                    refreshInstalled()
                                    status = "Мод удалён."
                                } catch (error: Exception) {
                                    status = "Не удалось удалить мод: ${error.message}"
                                } finally {
                                    busyAction = ""
                                }
                            }
                        }
                    }
                ) { Text("Удалить", color = Green) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) { Text("Отмена") }
            }
        )
    }
}

private fun formatModSize(sizeBytes: Long): String {
    return if (sizeBytes >= 1024L * 1024L) {
        String.format(java.util.Locale.ROOT, "%.1f МБ", sizeBytes / (1024.0 * 1024.0))
    } else {
        String.format(java.util.Locale.ROOT, "%.0f КБ", sizeBytes / 1024.0)
    }
}

@Composable
private fun ColumnScope.SettingsPage(
    playerName: String,
    accountSession: MinecraftAccountSession?,
    microsoftClientId: String,
    authBusy: Boolean,
    authStatus: String,
    deviceCodePrompt: MicrosoftDeviceCodePrompt?,
    onMicrosoftClientIdChange: (String) -> Unit,
    onSignIn: () -> Unit,
    onOpenDeviceLogin: () -> Unit,
    onSignOut: () -> Unit,
    onSavePlayerName: (String) -> Unit,
    onOpenGraphics: () -> Unit
) {
    var draftPlayerName by remember(playerName) { mutableStateOf(playerName) }
    var draftClientId by remember(microsoftClientId) { mutableStateOf(microsoftClientId) }
    Column(
        Modifier.fillMaxWidth()
            .weight(1f)
            .verticalScroll(rememberScrollState())
    ) {
    Text("НАСТРОЙКИ", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(14.dp))
    Text("АККАУНТ MINECRAFT", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
    Text(
        if (accountSession == null) "Не авторизован"
        else "Подключён: ${accountSession.playerName}",
        color = if (accountSession == null) Muted else Green,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp
    )
    OutlinedTextField(
        value = draftClientId,
        onValueChange = {
            if (it.length <= 64) {
                draftClientId = it
                onMicrosoftClientIdChange(it)
            }
        },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text("Microsoft Application (client) ID") },
        supportingText = { Text("Нужен собственный публичный Client ID для Device Code Flow. Пароль вводится только на сайте Microsoft.") },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Green, focusedLabelColor = Green, cursorColor = Green
        )
    )
    Spacer(Modifier.height(8.dp))
    Button(
        onClick = onSignIn,
        enabled = !authBusy && draftClientId.trim().matches(
            Regex("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        ),
        modifier = Modifier.fillMaxWidth().height(48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night),
        shape = RoundedCornerShape(12.dp)
    ) {
        Text(if (authBusy) "ОЖИДАНИЕ ПОДТВЕРЖДЕНИЯ…" else "ВОЙТИ ЧЕРЕЗ MICROSOFT", fontWeight = FontWeight.Bold)
    }
    if (deviceCodePrompt != null) {
        Surface(
            color = Panel,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("КОД ДЛЯ ВХОДА", color = Muted, fontSize = 10.sp)
                Text(
                    deviceCodePrompt.userCode,
                    color = Green,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp
                )
                Text("Открой страницу Microsoft и введи этот код. NEXOR ждёт подтверждения.", color = Color.White, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onOpenDeviceLogin) {
                    Text("ОТКРЫТЬ СТРАНИЦУ MICROSOFT", color = Green)
                }
            }
        }
    }
    Text(authStatus, color = Muted, fontSize = 11.sp)
    if (accountSession != null) {
        OutlinedButton(
            onClick = onSignOut,
            modifier = Modifier.fillMaxWidth()
        ) { Text("ВЫЙТИ И УДАЛИТЬ СОХРАНЁННУЮ СЕССИЮ") }
    }
    Text(
        "Токены сохраняются в зашифрованном виде через Android Keystore. NEXOR не запрашивает пароль Microsoft. Если Minecraft Services отклонит регистрацию приложения, потребуется разрешение доступа к Minecraft API.",
        color = Muted,
        fontSize = 11.sp
    )
    Spacer(Modifier.height(18.dp))
    Text("ОФЛАЙН-ПРОФИЛЬ", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
    OutlinedTextField(
        value = draftPlayerName,
        onValueChange = { candidate ->
            if (candidate.length <= 16 && candidate.all {
                it == '_' || (it.code < 128 && it.isLetterOrDigit())
            }) draftPlayerName = candidate
        },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text("Ник Minecraft") },
        supportingText = { Text("3–16 символов: латинские буквы, цифры и _.") },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Green, focusedLabelColor = Green, cursorColor = Green
        )
    )
    Spacer(Modifier.height(8.dp))
    Button(
        onClick = { onSavePlayerName(draftPlayerName) },
        enabled = OfflinePlayerProfile.isValidName(draftPlayerName) && draftPlayerName != playerName,
        modifier = Modifier.fillMaxWidth().height(48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night),
        shape = RoundedCornerShape(12.dp)
    ) { Text("СОХРАНИТЬ НИК", fontWeight = FontWeight.Bold) }
    Text(
        "Ник хранится локально и подходит только для офлайн-профиля или серверов, разрешающих офлайн-вход. Для официального онлайн-клиента нужна подтверждённая учётная запись Minecraft.",
        color = Muted, fontSize = 11.sp
    )
    Spacer(Modifier.height(18.dp))
    FeatureCard(Icons.Default.Memory, "Память", "Настройка лимита памяти после интеграции JVM.")
    FeatureCard(Icons.Default.Tune, "Графика", "Графический адаптер Android и профили совместимости.")
    FeatureCard(Icons.Default.Folder, "Игровые файлы", "Файлы хранятся во внутреннем каталоге приложения.")
    Button(
        onClick = onOpenGraphics,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night),
        shape = RoundedCornerShape(12.dp)
    ) {
        Icon(Icons.Default.Memory, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("ПРОВЕРИТЬ OPENGL ES", fontWeight = FontWeight.Bold)
    }
    FeatureCard(Icons.Default.Info, "О приложении", "NEXOR LAUNCHER · Alpha 0.9.1")
    }
}
