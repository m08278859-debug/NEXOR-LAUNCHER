package com.nexor.launcher

import android.os.Bundle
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
import coil.compose.AsyncImage as CoilAsyncImage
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
        // One-time migration: remove credentials saved by the previous optional
        // Microsoft sign-in implementation. The launcher now uses local profiles.
        getSharedPreferences("nexor_launcher", MODE_PRIVATE)
            .edit().remove("microsoft_client_id").apply()
        getSharedPreferences("nexor_secure_account", MODE_PRIVATE)
            .edit().remove("encrypted_account_session").apply()
        runCatching {
            java.security.KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                deleteEntry("nexor.minecraft.account.aes.v1")
            }
        }
        setContent { NexorApp() }
    }
}

private enum class Page(val label: String) {
    HOME("Главная"), VERSIONS("Версии"), MODS("Моды"), SETTINGS("Настройки"),
    GRAPHICS_TEST("Тест графики"), GAME_SURFACE("GLFW окно")
}

private enum class ModsSection(val label: String) {
    CATALOG("Каталог"), INSTALLED("Мои моды"), LOADER("Загрузчик")
}

@Composable
private fun NexorApp() {
    var page by remember { mutableStateOf(Page.HOME) }
    var selectedVersion by remember { mutableStateOf("1.20.1") }
    var selectedModpackForLaunch by remember { mutableStateOf<ModpackProfile?>(null) }
    var versions by remember { mutableStateOf(emptyList<MinecraftVersion>()) }
    var installedVersions by remember { mutableStateOf(emptyList<String>()) }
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
    val scope = rememberCoroutineScope()

    LaunchedEffect(runtimeMajor) {
        runtimeStatus = if (JavaRuntimeManager.isInstalled(context.filesDir, runtimeMajor)) {
            "Установлена: Java $runtimeMajor. Нажми кнопку для проверки JVM."
        } else {
            "Java $runtimeMajor ещё не установлена"
        }
    }

    LaunchedEffect(Unit) {
        installedVersions = withContext(Dispatchers.IO) {
            InstalledMinecraftVersions.list(File(context.filesDir, "minecraft"))
        }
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
                installedVersions = withContext(Dispatchers.IO) {
                    InstalledMinecraftVersions.list(gameDirectory)
                }
                installStatus = "Minecraft ${result.versionId} установлен. На устройстве версий: ${installedVersions.size}. Требуется Java ${result.requiredJavaMajor}. Открой главную страницу и нажми «Играть» у нужной версии."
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
                    )
                }
                val launchConfigurationCheck = withContext(Dispatchers.IO) {
                    runCatching {
                        MinecraftLaunchConfigurationBuilder.build(
                            plan = plan,
                            runtimeHome = JavaRuntimeManager.runtimeHome(context.filesDir, runtimeMajorForGame),
                            gameRoot = gameDirectory,
                            nativeLibraryDirectory = File(gameDirectory, "native/android-arm64"),
                            launcherNativeLibraryDirectory = File(context.applicationInfo.nativeLibraryDir)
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
                    Page.entries.filter { it != Page.GRAPHICS_TEST && it != Page.GAME_SURFACE }.forEach { item ->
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
                                        Page.GAME_SURFACE -> Icons.Default.Gamepad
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
                        Text("ALPHA 0.9.6", color = Green, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(24.dp))
                when (page) {
                    Page.HOME -> HomePage(
                        version = selectedVersion,
                        installedVersions = installedVersions,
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
                        onLaunch = { selectedModpackForLaunch = null; page = Page.GAME_SURFACE },
                        onPlayVersion = { id ->
                            selectedModpackForLaunch = null
                            selectedVersion = id
                            page = Page.GAME_SURFACE
                        },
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
                        defaultVersion = selectedVersion,
                        versions = versions,
                        gameDirectory = File(context.filesDir, "minecraft"),
                        playerName = playerName,
                        onPlayPack = { pack ->
                            selectedModpackForLaunch = pack
                            selectedVersion = pack.minecraftVersion
                            page = Page.GAME_SURFACE
                        }
                    )
                    Page.SETTINGS -> SettingsPage(
                        playerName = playerName,
                        onSavePlayerName = { savedName ->
                            playerName = savedName
                            context.getSharedPreferences("nexor_launcher", 0)
                                .edit().putString("player_name", savedName).apply()
                        },
                        onOpenGraphics = { page = Page.GRAPHICS_TEST },
                        onOpenGameSurface = { page = Page.GAME_SURFACE }
                    )
                    Page.GRAPHICS_TEST -> GraphicsTestPage()
                    Page.GAME_SURFACE -> GameSurfacePage(
                        version = selectedVersion,
                        playerName = playerName,
                        modpack = selectedModpackForLaunch,
                        onBack = {
                            page = if (selectedModpackForLaunch != null) Page.MODS else Page.HOME
                            selectedModpackForLaunch = null
                        }
                    )
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun HomePage(
    version: String,
    installedVersions: List<String>,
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
    onLaunch: () -> Unit,
    onPlayVersion: (String) -> Unit,
    onVersions: () -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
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
            Text("УСТАНОВЛЕННЫЕ ВЕРСИИ", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
            if (installedVersions.isEmpty()) {
                Text("Пока нет установленных версий. Открой «Версии» и нажми «Загрузить».", color = Muted, fontSize = 11.sp)
            } else {
                installedVersions.forEach { installedId ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Green, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(9.dp))
                        Text(installedId, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Button(
                            onClick = { onPlayVersion(installedId) },
                            colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Text("Играть")
                        }
                    }
                }
            }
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
            Button(
                onClick = onLaunch,
                enabled = version in installedVersions,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (version in installedVersions) "ИГРАТЬ В MINECRAFT $version" else "СНАЧАЛА УСТАНОВИ $version", fontWeight = FontWeight.Bold)
            }
            Text("Запуск использует локальный офлайн-профиль. Совместимость графики и драйвера проверяется экспериментально на устройстве.", color = Muted, fontSize = 10.sp)
        }
    }
    Spacer(Modifier.height(18.dp))
    Text("СЛЕДУЮЩИЕ СИСТЕМЫ", color = Muted, fontSize = 11.sp, letterSpacing = 1.2.sp)
    Spacer(Modifier.height(10.dp))
    FeatureCard(Icons.Default.PlayArrow, "Android Java Runtime", "Поддерживаются ARM64 OpenJDK 8, 17, 21 и 25 с проверкой SHA-256 и проверкой нативной библиотеки HotSpot через JNI.")
    FeatureCard(Icons.Default.Extension, "Сборки и моды", "Создавай отдельные сборки, выбирай загрузчик, добавляй свои JAR-файлы и находи популярные моды.")
    FeatureCard(Icons.Default.Security, "Проверка файлов", "Загружаемые файлы проверяются по SHA-1 из метаданных Mojang.")
    }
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
    defaultVersion: String,
    versions: List<MinecraftVersion>,
    gameDirectory: File,
    playerName: String,
    onPlayPack: (ModpackProfile) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var packs by remember { mutableStateOf(ModpackStore.list(gameDirectory)) }
    var activePack by remember { mutableStateOf<ModpackProfile?>(null) }
    var createPackDialog by remember { mutableStateOf(false) }
    var createPackName by remember(defaultVersion) { mutableStateOf("Сборка $defaultVersion") }
    var createPackVersion by remember(defaultVersion) { mutableStateOf(defaultVersion) }
    var createPackLoader by remember { mutableStateOf("fabric") }
    var packVersionMenu by remember { mutableStateOf(false) }
    val currentVersion = activePack?.minecraftVersion ?: defaultVersion
    val currentPackId = activePack?.id
    val loaders = listOf(
        "fabric" to "Fabric",
        "forge" to "Forge",
        "neoforge" to "NeoForge",
        "quilt" to "Quilt"
    )
    var loader by remember(activePack?.id) { mutableStateOf(activePack?.loader ?: "fabric") }
    var section by remember { mutableStateOf(ModsSection.CATALOG) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<ModrinthProject>()) }
    var installed by remember(currentVersion, loader, currentPackId) {
        mutableStateOf(ModsStore.list(gameDirectory, currentVersion, loader, currentPackId))
    }
    var busyAction by remember { mutableStateOf("") }
    var searchHasMore by remember { mutableStateOf(false) }
    var status by remember {
        mutableStateOf("Каталог Modrinth: совместимые моды для выбранной версии и загрузчика.")
    }
    var pendingRemoval by remember { mutableStateOf<InstalledMod?>(null) }
    var fabricProfileId by remember(currentVersion) {
        mutableStateOf(FabricProfileInstaller.findInstalledProfile(currentVersion, gameDirectory))
    }
    var quiltProfileId by remember(currentVersion) {
        mutableStateOf(QuiltProfileInstaller.findInstalledProfile(currentVersion, gameDirectory))
    }
    var forgeProfileId by remember(currentVersion) {
        mutableStateOf(ForgeNeoForgeInstaller.findInstalledProfileId(gameDirectory, currentVersion, ExternalModLoader.FORGE))
    }
    var neoForgeProfileId by remember(currentVersion) {
        mutableStateOf(ForgeNeoForgeInstaller.findInstalledProfileId(gameDirectory, currentVersion, ExternalModLoader.NEOFORGE))
    }

    fun refreshInstalled() {
        installed = ModsStore.list(gameDirectory, currentVersion, loader, currentPackId)
    }

    fun installFabricProfile() {
        if (busyAction.isNotEmpty()) return
        scope.launch {
            busyAction = "fabric-install"
            status = "Подготавливаем Fabric…"
            try {
                val result = FabricProfileInstaller.install(currentVersion, gameDirectory) { message ->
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

    fun installQuiltProfile() {
        if (busyAction.isNotEmpty()) return
        scope.launch {
            busyAction = "quilt-install"
            status = "Подготавливаем Quilt…"
            try {
                val result = QuiltProfileInstaller.install(currentVersion, gameDirectory) { message ->
                    withContext(Dispatchers.Main.immediate) { status = message }
                }
                quiltProfileId = result.profileId
                status = "Quilt ${result.loaderVersion} установлен. Библиотек: ${result.downloadedLibraries}. Профиль подготовлен отдельно."
            } catch (error: Exception) {
                status = "Установка Quilt не выполнена: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                busyAction = ""
            }
        }
    }

    fun installExternalLoader(loaderToInstall: ExternalModLoader) {
        if (busyAction.isNotEmpty()) return
        scope.launch {
            busyAction = "${loaderToInstall.id}-install"
            status = "Подготавливаем официальный установщик ${loaderToInstall.label}…"
            try {
                val vanillaMetadataFile = File(
                    File(gameDirectory, "versions/$currentVersion"),
                    "$currentVersion.effective.json"
                )
                val requiredJava = withContext(Dispatchers.IO) {
                    check(vanillaMetadataFile.isFile) {
                        "Сначала установи Minecraft $currentVersion на вкладке «Версии»."
                    }
                    JSONObject(vanillaMetadataFile.readText(Charsets.UTF_8))
                        .optJSONObject("javaVersion")?.optInt("majorVersion") ?: 17
                }
                val runtimeMajorForInstaller = JavaRuntimeManager.runtimeMajorFor(requiredJava)
                    ?: throw IllegalStateException("Для этого профиля нужна Java $requiredJava; Android-runtime не подключён.")
                check(JavaRuntimeManager.isInstalled(context.filesDir, runtimeMajorForInstaller)) {
                    "Сначала установи Android OpenJDK $runtimeMajorForInstaller на главной странице."
                }
                val result = ForgeNeoForgeInstaller.install(
                    loader = loaderToInstall,
                    minecraftVersion = currentVersion,
                    gameDirectory = gameDirectory,
                    runtimeHome = JavaRuntimeManager.runtimeHome(context.filesDir, runtimeMajorForInstaller),
                    onProgress = { message ->
                        withContext(Dispatchers.Main.immediate) { status = message }
                    }
                )
                when (loaderToInstall) {
                    ExternalModLoader.FORGE -> forgeProfileId = result.profileId
                    ExternalModLoader.NEOFORGE -> neoForgeProfileId = result.profileId
                }
                status = "${loaderToInstall.label} ${result.loaderVersion} установлен официальным установщиком. Профиль: ${result.profileId}. Журнал: ${result.installerLog.name}."
            } catch (error: Exception) {
                status = "Установка ${loaderToInstall.label} не выполнена: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                busyAction = ""
            }
        }
    }

    fun inspectExternalLoader(loaderToInspect: ExternalModLoader, profileId: String?) {
        val installedProfile = profileId ?: return
        if (busyAction.isNotEmpty()) return
        scope.launch {
            busyAction = "${loaderToInspect.id}-check"
            status = "Проверяем профиль ${loaderToInspect.label}…"
            try {
                val metadataFile = File(
                    File(gameDirectory, "versions/$installedProfile"),
                    "$installedProfile.effective.json"
                )
                val metadata = withContext(Dispatchers.IO) {
                    check(metadataFile.isFile) { "Эффективный JSON профиля не найден" }
                    JSONObject(metadataFile.readText(Charsets.UTF_8))
                }
                val javaMajor = metadata.optJSONObject("javaVersion")?.optInt("majorVersion") ?: 8
                val runtimeMajorForProfile = JavaRuntimeManager.runtimeMajorFor(javaMajor)
                    ?: throw IllegalStateException("Профилю нужна Java $javaMajor; подходящий Android-runtime не подключён.")
                check(JavaRuntimeManager.isInstalled(context.filesDir, runtimeMajorForProfile)) {
                    "Сначала установи Android OpenJDK $runtimeMajorForProfile на главной странице."
                }
                val instanceDirectory = File(gameDirectory, "profiles/$currentVersion/${loaderToInspect.id}")
                val plan = withContext(Dispatchers.IO) {
                    MinecraftLaunchPlanBuilder.build(
                        versionId = installedProfile,
                        metadata = metadata,
                        gameDirectory = gameDirectory,
                        runtimeHome = JavaRuntimeManager.runtimeHome(context.filesDir, runtimeMajorForProfile),
                        playerName = playerName,
                        instanceDirectory = instanceDirectory
                    )
                }
                val configurationCheck = withContext(Dispatchers.IO) {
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
                    append("Профиль ${loaderToInspect.label}: ${plan.mainClass}; Java ${plan.javaMajor}; backend: ${plan.windowingBackend.displayName}; библиотек classpath: ${plan.classpath.size}. ")
                    append("Недостающих библиотек: ${plan.missingLibraries.size}; файлов: ${plan.missingFiles.size}; ресурсов: ${plan.missingAssetObjects}. ")
                    if (configurationCheck.isSuccess) {
                        append("Подготовка JVM корректна. Запуск Minecraft пока заблокирован Android backend.")
                    } else {
                        append("Запуск пока заблокирован: ")
                        append(configurationCheck.exceptionOrNull()?.message ?: "Android backend не готов")
                        append(".")
                    }
                    append(" Это проверка подготовки, не запуск игры.")
                }
            } catch (error: Exception) {
                status = "Профиль ${loaderToInspect.label} не прошёл проверку: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                busyAction = ""
            }
        }
    }

    fun inspectQuiltProfile() {
        val profileId = quiltProfileId ?: return
        if (busyAction.isNotEmpty()) return
        scope.launch {
            busyAction = "quilt-check"
            status = "Проверяем профиль Quilt и файлы…"
            try {
                val metadataFile = File(File(gameDirectory, "versions/$profileId"), "$profileId.effective.json")
                val metadata = withContext(Dispatchers.IO) {
                    check(metadataFile.isFile) { "Файл профиля Quilt не найден" }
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
                        instanceDirectory = File(gameDirectory, "profiles/$currentVersion/quilt")
                    )
                }
                val configurationCheck = withContext(Dispatchers.IO) {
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
                    append("Профиль Quilt подготовлен: ${plan.mainClass}; Java ${plan.javaMajor}; backend: ${plan.windowingBackend.displayName}; библиотек classpath: ${plan.classpath.size}. ")
                    append("Не хватает библиотек: ${plan.missingLibraries.size}; файлов: ${plan.missingFiles.size}; ресурсов: ${plan.missingAssetObjects}. ")
                    if (configurationCheck.isSuccess) {
                        append("JVM-конфигурация проверена. Запуск Minecraft пока заблокирован Android backend.")
                    } else {
                        append("Запуск пока заблокирован: ")
                        append(configurationCheck.exceptionOrNull()?.message ?: "Android backend не готов")
                        append(".")
                    }
                    append(" Это проверка, не запуск Minecraft.")
                }
            } catch (error: Exception) {
                status = "Профиль Quilt не готов: ${error.message ?: error.javaClass.simpleName}"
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
                        instanceDirectory = File(gameDirectory, "profiles/$currentVersion/fabric")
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
                        append("JVM-конфигурация проверена. План рассчитан на локальный офлайн-профиль; Android-графический адаптер ещё не готов.")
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

    LaunchedEffect(currentVersion, loader, currentPackId) {
        installed = withContext(Dispatchers.IO) { ModsStore.list(gameDirectory, currentVersion, loader, currentPackId) }
        results = emptyList()
        searchHasMore = false
        status = "Выбрано: Minecraft " + currentVersion + " · " + loader + ". Каталог готов к поиску."
    }

    fun searchMods(loadMore: Boolean = false, searchQuery: String = query) {
        if (busyAction.isNotEmpty() || (loadMore && !searchHasMore)) return
        val offset = if (loadMore) results.size else 0
        scope.launch {
            busyAction = if (loadMore) "search-more" else "search"
            status = if (loadMore) "Загружаем следующую страницу Modrinth…" else "Ищем совместимые моды на Modrinth…"
            try {
                val page = withContext(Dispatchers.IO) {
                    ModrinthApi.search(searchQuery, currentVersion, loader, offset)
                }
                results = if (loadMore) (results + page).distinctBy { it.projectId } else page
                searchHasMore = page.size == 20
                status = if (results.isEmpty()) "Совместимых модов не найдено."
                    else "Показано результатов: " + results.size
            } catch (error: Exception) {
                status = "Поиск не выполнен: " + (error.message ?: error.javaClass.simpleName)
            } finally {
                busyAction = ""
            }
        }
    }

    LaunchedEffect(currentPackId, currentVersion, loader) {
        if (currentPackId != null) {
            section = ModsSection.CATALOG
            query = ""
            searchMods(loadMore = false, searchQuery = "")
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
                            ModsStore.importJar(it, gameDirectory, currentVersion, loader, displayName, currentPackId)
                        }
                    }
                    status = "Добавлен ${imported.file.name}. JAR-архив проверен."
                    refreshInstalled()
                    section = ModsSection.INSTALLED
                } catch (error: Exception) {
                    status = "Импорт не выполнен: ${error.message ?: error.javaClass.simpleName}"
                } finally {
                    busyAction = ""
                }
            }
        }
    }

    if (activePack == null) {
        Column(Modifier.fillMaxSize()) {
            Text("МОИ СБОРКИ", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Создай отдельную конфигурацию Minecraft и управляй её модами независимо.", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    createPackName = "Сборка $defaultVersion"
                    createPackVersion = defaultVersion
                    createPackDialog = true
                },
                modifier = Modifier.fillMaxWidth().height(64.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text("СОЗДАТЬ СБОРКУ", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.height(18.dp))
            Text("СОХРАНЁННЫЕ СБОРКИ (${packs.size})", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
            if (packs.isEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("Здесь появятся твои сборки. Каждая получит собственную папку модов.", color = Muted, fontSize = 12.sp)
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(packs, key = { it.id }) { pack ->
                        Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.padding(13.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(pack.name, fontWeight = FontWeight.Bold)
                                    Text("Minecraft ${pack.minecraftVersion} · ${pack.loader.uppercase()}", color = Muted, fontSize = 10.sp)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = { activePack = pack }) { Text("Моды") }
                                    Button(
                                        onClick = { onPlayPack(pack) },
                                        colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                    ) { Text("Играть") }
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(activePack?.name ?: "СБОРКА", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Minecraft $currentVersion · ${loader.uppercase()}", color = Muted, fontSize = 12.sp)
            }
            TextButton(onClick = { activePack = null }) { Text("Все сборки") }
        }
        Text("Независимая папка: modpacks/$currentPackId/mods", color = Muted, fontSize = 10.sp)
        Spacer(Modifier.height(10.dp))
        Text("ЗАГРУЗЧИК: ${loader.uppercase()} · выбран при создании сборки", color = Green, fontSize = 10.sp)
        Button(
            onClick = {
                filePicker.launch(arrayOf("application/java-archive", "application/octet-stream", "*/*"))
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = busyAction.isEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Default.FolderOpen, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("ДОБАВИТЬ СВОЙ МОД", fontWeight = FontWeight.Bold)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { section = ModsSection.INSTALLED },
                modifier = Modifier.weight(1f),
                enabled = busyAction.isEmpty(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Green)
            ) {
                Icon(Icons.Default.Inventory2, contentDescription = null)
                Spacer(Modifier.width(5.dp))
                Text("МОИ МОДЫ", fontSize = 10.sp)
            }
            Button(
                onClick = {
                    section = ModsSection.CATALOG
                    query = ""
                    searchMods(false, searchQuery = "")
                },
                modifier = Modifier.weight(1f),
                enabled = busyAction.isEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night)
            ) {
                Icon(Icons.Default.Star, contentDescription = null)
                Spacer(Modifier.width(5.dp))
                Text("ПОПУЛЯРНЫЕ", fontSize = 10.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        TabRow(selectedTabIndex = section.ordinal, containerColor = Night) {
            ModsSection.entries.forEach { tab ->
                Tab(
                    selected = section == tab,
                    onClick = { section = tab },
                    text = { Text(tab.label, fontSize = 11.sp) },
                    selectedContentColor = Green,
                    unselectedContentColor = Muted
                )
            }
        }
        if (section == ModsSection.LOADER) {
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
        } else if (loader == "quilt") {
            Spacer(Modifier.height(8.dp))
            Text(
                "Quilt устанавливается через официальный Quilt Meta API и использует отдельный профиль Minecraft $currentVersion.",
                color = Muted,
                fontSize = 11.sp
            )
            Button(
                onClick = { installQuiltProfile() },
                enabled = busyAction.isEmpty(),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night)
            ) {
                if (busyAction == "quilt-install") {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Night, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Default.Extension, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (quiltProfileId == null) "УСТАНОВИТЬ QUILT" else "ОБНОВИТЬ QUILT ПРОФИЛЬ")
            }
            if (quiltProfileId != null) {
                Text("Quilt профиль: $quiltProfileId", color = Green, fontSize = 10.sp)
                OutlinedButton(
                    onClick = { inspectQuiltProfile() },
                    enabled = busyAction.isEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Green)
                ) {
                    if (busyAction == "quilt-check") {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Green, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("ПРОВЕРИТЬ QUILT-ПРОФИЛЬ")
                }
            }
        } else if (loader == "forge") {
            Spacer(Modifier.height(8.dp))
            Text(
                "Скачивается официальный Forge installer с Maven, после проверки SHA-1 он запускается отдельно от процесса лаунчера.",
                color = Muted,
                fontSize = 11.sp
            )
            Button(
                onClick = { installExternalLoader(ExternalModLoader.FORGE) },
                enabled = busyAction.isEmpty(),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night)
            ) {
                if (busyAction == "forge-install") {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Night, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (forgeProfileId == null) "УСТАНОВИТЬ FORGE" else "ПЕРЕУСТАНОВИТЬ FORGE")
            }
            if (forgeProfileId != null) {
                Text("Forge профиль: $forgeProfileId", color = Green, fontSize = 10.sp)
                OutlinedButton(
                    onClick = { inspectExternalLoader(ExternalModLoader.FORGE, forgeProfileId) },
                    enabled = busyAction.isEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Green)
                ) {
                    if (busyAction == "forge-check") {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Green, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("ПРОВЕРИТЬ FORGE-ПРОФИЛЬ")
                }
            }
        } else if (loader == "neoforge") {
            Spacer(Modifier.height(8.dp))
            Text(
                "NeoForge installer получает точную совместимую версию из официального Maven. Для Minecraft 1.20.1 используется отдельная legacy-линия NeoForged.",
                color = Muted,
                fontSize = 11.sp
            )
            Button(
                onClick = { installExternalLoader(ExternalModLoader.NEOFORGE) },
                enabled = busyAction.isEmpty(),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night)
            ) {
                if (busyAction == "neoforge-install") {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Night, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (neoForgeProfileId == null) "УСТАНОВИТЬ NEOFORGE" else "ПЕРЕУСТАНОВИТЬ NEOFORGE")
            }
            if (neoForgeProfileId != null) {
                Text("NeoForge профиль: $neoForgeProfileId", color = Green, fontSize = 10.sp)
                OutlinedButton(
                    onClick = { inspectExternalLoader(ExternalModLoader.NEOFORGE, neoForgeProfileId) },
                    enabled = busyAction.isEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Green)
                ) {
                    if (busyAction == "neoforge-check") {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Green, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("ПРОВЕРИТЬ NEOFORGE-ПРОФИЛЬ")
                }
            }
        } else {
            Text(
                "Неизвестный загрузчик.",
                color = Muted,
                fontSize = 10.sp
            )
        }
        }
        if (section == ModsSection.INSTALLED) {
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
        }
        if (section == ModsSection.CATALOG) {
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
            onClick = { searchMods(false) },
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
            Text(if (query.isBlank()) "ПОКАЗАТЬ ПОПУЛЯРНЫЕ МОДЫ" else "НАЙТИ МОДЫ")
        }
        }
        Text(status, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 7.dp))
        Text("Путь: modpacks/${currentPackId}/mods", color = Muted, fontSize = 10.sp)
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (section == ModsSection.INSTALLED) {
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
            }
            if (section == ModsSection.CATALOG) {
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
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        if (project.iconUrl.isNotBlank()) {
                            CoilAsyncImage(
                                model = project.iconUrl,
                                contentDescription = "Иконка ${project.title}",
                                modifier = Modifier.size(58.dp)
                            )
                        } else {
                            Surface(color = Night, shape = RoundedCornerShape(12.dp), modifier = Modifier.size(58.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Extension, contentDescription = null, tint = Green)
                                }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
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
                                                ModrinthApi.downloadAndInstall(
                                                    project,
                                                    gameDirectory,
                                                    currentVersion,
                                                    loader,
                                                    onProgress = { message ->
                                                        scope.launch(Dispatchers.Main.immediate) { status = message }
                                                    },
                                                    packId = currentPackId
                                                )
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
            }
            if (searchHasMore && results.isNotEmpty()) {
                item {
                    OutlinedButton(
                        onClick = { searchMods(true) },
                        enabled = busyAction.isEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Green)
                    ) {
                        if (busyAction == "search-more") {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Green, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("ЗАГРУЗИТЬ ЕЩЁ")
                    }
                }
            }
            item {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Моды — исполняемый код. Загрузка проверяет HTTPS, размер, SHA-512 и структуру JAR, но не гарантирует безопасность кода. Офлайн-профиль NEXOR не требует Microsoft-входа; графический backend Minecraft всё ещё не готов.",
                    color = Muted,
                    fontSize = 10.sp
                )
            }
            }
        }
    }
    }

    if (createPackDialog) {
        AlertDialog(
            onDismissRequest = { createPackDialog = false },
            title = { Text("Новая сборка") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    OutlinedTextField(
                        value = createPackName,
                        onValueChange = { createPackName = it.take(48) },
                        singleLine = true,
                        label = { Text("Название сборки") }
                    )
                    Box {
                        OutlinedButton(
                            onClick = { packVersionMenu = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Minecraft $createPackVersion")
                            Spacer(Modifier.weight(1f))
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = packVersionMenu,
                            onDismissRequest = { packVersionMenu = false },
                            modifier = Modifier.heightIn(max = 320.dp)
                        ) {
                            versions.filter { it.type == "release" }.take(80).forEach { candidate ->
                                DropdownMenuItem(
                                    text = { Text(candidate.id) },
                                    onClick = {
                                        createPackVersion = candidate.id
                                        createPackName = "Сборка ${candidate.id}"
                                        packVersionMenu = false
                                    }
                                )
                            }
                        }
                    }
                    Text("Загрузчик модов", color = Muted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        loaders.forEach { (id, label) ->
                            FilterChip(
                                selected = createPackLoader == id,
                                onClick = { createPackLoader = id },
                                label = { Text(label, fontSize = 10.sp) }
                            )
                        }
                    }
                    Text("OptiFine — не загрузчик. Его можно добавить как собственный JAR-файл, если он совместим с версией и загрузчиком сборки.", color = Muted, fontSize = 10.sp)
                    Text("Сначала установи выбранную версию Minecraft во вкладке «Версии», чтобы затем запускать её.", color = Muted, fontSize = 10.sp)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = createPackName.isNotBlank() && versions.any { it.id == createPackVersion } && busyAction.isEmpty(),
                    onClick = {
                        scope.launch {
                            busyAction = "create-pack"
                            try {
                                val created = withContext(Dispatchers.IO) {
                                    ModpackStore.create(gameDirectory, createPackName, createPackVersion, createPackLoader)
                                }
                                packs = withContext(Dispatchers.IO) { ModpackStore.list(gameDirectory) }
                                activePack = created
                                createPackDialog = false
                                status = "Сборка «${created.name}» создана. Теперь добавляй свои и популярные моды."
                            } catch (error: Exception) {
                                status = "Не удалось создать сборку: ${error.message ?: error.javaClass.simpleName}"
                            } finally {
                                busyAction = ""
                            }
                        }
                    }
                ) { Text("Создать") }
            },
            dismissButton = {
                TextButton(onClick = { createPackDialog = false }) { Text("Отмена") }
            }
        )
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
    onSavePlayerName: (String) -> Unit,
    onOpenGraphics: () -> Unit,
    onOpenGameSurface: () -> Unit
) {
    var draftPlayerName by remember(playerName) { mutableStateOf(playerName) }
    Column(
        Modifier.fillMaxWidth()
            .weight(1f)
            .verticalScroll(rememberScrollState())
    ) {
        Text("НАСТРОЙКИ", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        Text("ЛОКАЛЬНЫЙ РЕЖИМ", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
        Text("Офлайн-профиль активен", color = Green, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            "NEXOR не подключается к Microsoft и не запрашивает учётную запись. Ник и UUID создаются локально; токены доступа не используются.",
            color = Muted,
            fontSize = 11.sp
        )
        Spacer(Modifier.height(18.dp))
        Text("ПРОФИЛЬ ИГРОКА", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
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
            "Офлайн-профиль подходит для одиночной игры и серверов, разрешающих офлайн-вход. Серверы с обязательной проверкой лицензии его не примут.",
            color = Muted,
            fontSize = 11.sp
        )
        Spacer(Modifier.height(18.dp))
        FeatureCard(Icons.Default.Memory, "Память", "Настройка лимита памяти после интеграции JVM.")
        FeatureCard(Icons.Default.Tune, "Графика", "Android EGL / OpenGL ES и проверка совместимости.")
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
        FeatureCard(Icons.Default.Info, "О приложении", "NEXOR LAUNCHER · Alpha 0.9.5")
        val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
        TextButton(
            onClick = {
                uriHandler.openUri("https://github.com/Kumolix/Mobilix-Launcher-for-Minecraft")
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                "Основано на Mobilix Launcher for Minecraft by Kumolix · исходный проект",
                color = Muted,
                fontSize = 10.sp
            )
        }
        TextButton(onClick = onOpenGameSurface, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Gamepad, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("ПРОВЕРИТЬ ANDROID GLFW ОКНО")
        }
    }
}
