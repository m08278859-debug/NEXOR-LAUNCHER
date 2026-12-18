package com.nexor.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
    val scope = rememberCoroutineScope()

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
                if (result.requiredJavaMajor in JavaRuntimeManager.supportedMajors()) {
                    runtimeMajor = result.requiredJavaMajor
                } else {
                    runtimeStatus = "Для этой версии нужна Java ${result.requiredJavaMajor}; такой runtime ещё не подключён."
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
                check(requiredJava in JavaRuntimeManager.supportedMajors()) {
                    "Для Minecraft нужна Java $requiredJava; этот runtime пока не подключён."
                }
                check(JavaRuntimeManager.isInstalled(context.filesDir, requiredJava)) {
                    "Сначала установи Java $requiredJava на главной странице."
                }
                val plan = withContext(Dispatchers.IO) {
                    MinecraftLaunchPlanBuilder.build(
                        versionId = selectedVersion,
                        metadata = metadata,
                        gameDirectory = gameDirectory,
                        runtimeHome = JavaRuntimeManager.runtimeHome(context.filesDir, requiredJava)
                    )
                }
                val missing = plan.unresolvedPlaceholders.take(6).joinToString(", ")
                val absentLibraries = plan.missingLibraries.take(4).joinToString(", ")
                val absentFiles = plan.missingFiles.take(4).joinToString(", ")
                planStatus = buildString {
                    append("План собран: Java ${plan.javaMajor}, главный класс ${plan.mainClass}, ")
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
                    append(" Это диагностика, не запуск игры.")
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
                        Text("ALPHA 0.5.1", color = Green, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(24.dp))
                when (page) {
                    Page.HOME -> HomePage(
                        version = selectedVersion,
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
                    Page.MODS -> ModsPage()
                    Page.SETTINGS -> SettingsPage(onOpenGraphics = { page = Page.GRAPHICS_TEST })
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(17, 21).forEach { major ->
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
            Text(
                if (runtimeMajor == 17) "ARM64 · Minecraft 1.18–1.20.4"
                else "ARM64 · Minecraft 1.20.5+",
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
            Text("Эта проверка не запускает Minecraft: Android-графический адаптер и авторизация ещё не готовы.", color = Muted, fontSize = 10.sp)
        }
    }
    Spacer(Modifier.height(18.dp))
    Text("СЛЕДУЮЩИЕ СИСТЕМЫ", color = Muted, fontSize = 11.sp, letterSpacing = 1.2.sp)
    Spacer(Modifier.height(10.dp))
    FeatureCard(Icons.Default.PlayArrow, "Android Java Runtime", "Добавлены ARM64 runtime Java 17 и 21 с проверкой SHA-256 и проверкой нативной библиотеки HotSpot через JNI.")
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
    val filtered = remember(versions, search) {
        versions.filter { it.id.contains(search, ignoreCase = true) || it.type.contains(search, ignoreCase = true) }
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
        Spacer(Modifier.height(10.dp))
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
                                Text(version.type, color = Muted, fontSize = 10.sp)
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
private fun ModsPage() {
    Text("БИБЛИОТЕКА МОДОВ", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text("Управление модами добавим после проверки базового игрового запуска.", color = Muted, fontSize = 12.sp)
    Spacer(Modifier.height(18.dp))
    Surface(color = Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Extension, contentDescription = null, tint = Green, modifier = Modifier.size(42.dp))
            Spacer(Modifier.height(10.dp))
            Text("Моды пока не установлены", fontWeight = FontWeight.Bold)
            Text("Здесь появятся Forge, Fabric, NeoForge и моды Nexter Studio.", color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SettingsPage(onOpenGraphics: () -> Unit) {
    Text("НАСТРОЙКИ", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(14.dp))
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
    FeatureCard(Icons.Default.Info, "О приложении", "NEXOR LAUNCHER · Alpha 0.5.1")
}
