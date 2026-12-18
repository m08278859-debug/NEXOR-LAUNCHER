package com.nexor.launcher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val Background = Color(0xFF07100D)
private val Panel = Color(0xFF101D17)
private val PanelAlt = Color(0xFF17271F)
private val Accent = Color(0xFF69E59A)
private val Muted = Color(0xFF9AACA1)
private val TextPrimary = Color(0xFFF2F7F3)
private val Warning = Color(0xFFF4C66A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent,
                    onPrimary = Background,
                    secondary = Color(0xFF9BDCB4),
                    background = Background,
                    surface = Panel,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                NexorLauncherApp()
            }
        }
    }
}

private enum class LauncherTab(val title: String) {
    HOME("Главная"), VERSIONS("Версии"), MODS("Моды"), SETTINGS("Настройки")
}

@Composable
private fun NexorLauncherApp() {
    var activeTab by remember { mutableStateOf(LauncherTab.HOME) }
    var versions by remember { mutableStateOf(emptyList<MinecraftVersion>()) }
    var selectedVersion by remember { mutableStateOf<String?>(null) }
    var latestRelease by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    val refreshManifest: () -> Unit = {
        scope.launch {
            loading = true
            errorMessage = null
            try {
                val manifest = MinecraftVersionRepository.fetchManifest()
                versions = manifest.versions
                latestRelease = manifest.latestRelease
                if (selectedVersion == null) selectedVersion = manifest.latestRelease
            } catch (error: Exception) {
                errorMessage = error.message ?: "Не удалось загрузить версии"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { refreshManifest() }

    Surface(modifier = Modifier.fillMaxSize(), color = Background) {
        Column(modifier = Modifier.fillMaxSize().background(Background).padding(horizontal = 18.dp, vertical = 14.dp)) {
            Header()
            Spacer(Modifier.height(18.dp))
            TabBar(activeTab = activeTab, onSelect = { activeTab = it })
            Spacer(Modifier.height(16.dp))
            when (activeTab) {
                LauncherTab.HOME -> HomeScreen(
                    selectedVersion, latestRelease, versions.size, loading, errorMessage,
                    onChooseVersion = { activeTab = LauncherTab.VERSIONS },
                    onRefresh = refreshManifest
                )
                LauncherTab.VERSIONS -> VersionsScreen(
                    versions, selectedVersion, searchQuery, loading, errorMessage,
                    onSearchChange = { searchQuery = it },
                    onSelectVersion = { selectedVersion = it; activeTab = LauncherTab.HOME },
                    onRefresh = refreshManifest
                )
                LauncherTab.MODS -> ModsScreen()
                LauncherTab.SETTINGS -> SettingsScreen()
            }
        }
    }
}

@Composable
private fun Header() {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(modifier = Modifier.size(42.dp), shape = RoundedCornerShape(13.dp), color = Accent) {
                androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                    Text("N", color = Background, fontSize = 25.sp, fontWeight = FontWeight.Black)
                }
            }
            Column(modifier = Modifier.padding(start = 11.dp)) {
                Text("NEXOR", fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("MINECRAFT LAUNCHER", fontSize = 9.sp, color = Muted, letterSpacing = 1.4.sp)
            }
        }
        Surface(shape = CircleShape, color = PanelAlt, modifier = Modifier.border(1.dp, Accent.copy(alpha = 0.35f), CircleShape)) {
            Text("EARLY ACCESS", modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp), color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
    }
}

@Composable
private fun TabBar(activeTab: LauncherTab, onSelect: (LauncherTab) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        LauncherTab.entries.forEach { tab ->
            val selected = tab == activeTab
            Surface(modifier = Modifier.weight(1f).clickable { onSelect(tab) }, shape = RoundedCornerShape(12.dp), color = if (selected) Accent else Color.Transparent) {
                Text(tab.title, modifier = Modifier.padding(vertical = 11.dp), textAlign = TextAlign.Center, color = if (selected) Background else Muted, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun HomeScreen(
    selectedVersion: String?,
    latestRelease: String?,
    versionCount: Int,
    loading: Boolean,
    errorMessage: String?,
    onChooseVersion: () -> Unit,
    onRefresh: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(3.dp))
        Text("ТВОЯ ИГРА. ТВОИ ПРАВИЛА.", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Text("Minecraft начинается здесь.", fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
        Text("Собственный лаунчер NEXOR для Minecraft Java Edition.", color = Muted, fontSize = 13.sp)

        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text("ВЫБРАННАЯ ВЕРСИЯ", color = Muted, fontSize = 10.sp, letterSpacing = 1.2.sp)
                Spacer(Modifier.height(8.dp))
                Text(selectedVersion ?: "Загрузка списка...", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Accent)
                Text(if (latestRelease != null) "Последний релиз: " + latestRelease else "Получаем официальный список версий", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onChooseVersion, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background), shape = RoundedCornerShape(13.dp)) {
                    Text("ВЫБРАТЬ ВЕРСИЮ", fontWeight = FontWeight.Bold)
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = PanelAlt), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("●", color = if (errorMessage == null && !loading) Accent else Warning, fontSize = 12.sp)
                    Text(if (loading) " Подключаемся к Mojang..." else if (errorMessage == null) " Список версий доступен" else " Не удалось подключиться", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text(errorMessage ?: if (loading) "Загружаем официальный манифест." else "Получено версий: " + versionCount, color = Muted, fontSize = 11.sp)
                if (errorMessage != null) {
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = onRefresh) { Text("Повторить") }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("СЛЕДУЮЩИЕ ЭТАПЫ", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.height(9.dp))
                RoadmapRow("01", "Установка игровых файлов", "Подготовка файлов выбранной версии")
                Divider(color = Color.White.copy(alpha = 0.07f), modifier = Modifier.padding(vertical = 10.dp))
                RoadmapRow("02", "Игровой движок Android", "Java Runtime и графическая совместимость")
                Divider(color = Color.White.copy(alpha = 0.07f), modifier = Modifier.padding(vertical = 10.dp))
                RoadmapRow("03", "Моды и сборки", "Forge, Fabric, NeoForge и моды NEXTER")
            }
        }
        Text("Сейчас доступен каталог версий. Запуск игры ещё не подключён.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
    }
}

@Composable
private fun RoadmapRow(number: String, title: String, description: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(number, color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Column(modifier = Modifier.padding(start = 11.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(description, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun VersionsScreen(
    versions: List<MinecraftVersion>,
    selectedVersion: String?,
    searchQuery: String,
    loading: Boolean,
    errorMessage: String?,
    onSearchChange: (String) -> Unit,
    onSelectVersion: (String) -> Unit,
    onRefresh: () -> Unit
) {
    val filteredVersions = remember(versions, searchQuery) {
        versions.filter { version ->
            version.id.contains(searchQuery.trim(), ignoreCase = true) ||
                version.type.contains(searchQuery.trim(), ignoreCase = true)
        }.take(250)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Версии Minecraft", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(versions.size.toString() + " записей в официальном манифесте", color = Muted, fontSize = 11.sp)
            }
            Text("↻", modifier = Modifier.background(PanelAlt, CircleShape).clickable { onRefresh() }.padding(horizontal = 13.dp, vertical = 7.dp), color = Accent, fontSize = 22.sp)
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Поиск версии или типа") },
            placeholder = { Text("Например, 1.20.1 или snapshot") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
            shape = RoundedCornerShape(14.dp)
        )
        Spacer(Modifier.height(8.dp))
        when {
            loading && versions.isEmpty() -> {
                Column(modifier = Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(color = Accent)
                    Spacer(Modifier.height(10.dp))
                    Text("Загружаем версии...", color = Muted, fontSize = 12.sp)
                }
            }
            errorMessage != null && versions.isEmpty() -> {
                Column(modifier = Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(errorMessage, color = Warning, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = onRefresh) { Text("Повторить") }
                }
            }
            filteredVersions.isEmpty() -> Text("Ничего не найдено.", color = Muted, modifier = Modifier.padding(16.dp))
            else -> {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filteredVersions, key = { it.id }) { version ->
                        VersionRow(version, version.id == selectedVersion) { onSelectVersion(version.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionRow(version: MinecraftVersion, selected: Boolean, onClick: () -> Unit) {
    val typeLabel = when (version.type) {
        "release" -> "РЕЛИЗ"
        "snapshot" -> "СНИМОК"
        "old_beta" -> "СТАРАЯ БЕТА"
        "old_alpha" -> "СТАРАЯ АЛЬФА"
        else -> version.type.uppercase()
    }
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        color = if (selected) Color(0xFF173B27) else Panel,
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Accent.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.04f))
    ) {
        Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(version.id, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(typeLabel + "  •  " + version.releaseTime.take(10), color = Muted, fontSize = 9.sp)
            }
            if (selected) Text("ВЫБРАНО", color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            else Text("›", color = Muted, fontSize = 22.sp)
        }
    }
}

@Composable
private fun ModsScreen() {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text("Моды и сборки", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Каталог будет встроен непосредственно в NEXOR Launcher.", color = Muted, fontSize = 12.sp)
        FeatureCard("Популярные моды", "Подборка появится после проверки совместимости и условий распространения каждого мода.", "ГОТОВИТСЯ")
        FeatureCard("NEXTER STUDIO", "Здесь разместим моды и сборки, которые ты позже передашь для интеграции.", "АВТОРСКИЕ ПРОЕКТЫ")
        FeatureCard("Менеджер сборок", "Раздельные профили Minecraft, выбранные версии и наборы дополнений.", "В ПЛАНЕ")
    }
}

@Composable
private fun FeatureCard(title: String, description: String, tag: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(tag, color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Spacer(Modifier.height(7.dp))
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Text(description, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SettingsScreen() {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Настройки", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        FeatureCard("Android-приложение", "Минимальная версия Android: 8.0. Приложение пока не запрашивает доступ к файлам или хранилищу.", "ИНФОРМАЦИЯ")
        FeatureCard("Игровой движок", "Java Runtime, графический слой и управление будут добавлены после проверки базового приложения.", "НЕ ПОДКЛЮЧЁН")
        FeatureCard("Состояние проекта", "Ранний этап разработки. Сейчас работает загрузка официального списка версий Minecraft Java Edition.", "0.1.0 PREVIEW")
    }
}
