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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    HOME("Главная"), VERSIONS("Версии"), MODS("Моды"), SETTINGS("Настройки")
}

@Composable
private fun NexorApp() {
    var page by remember { mutableStateOf(Page.HOME) }
    var selectedVersion by remember { mutableStateOf("1.20.1") }
    val versions = listOf("1.21.4", "1.21.1", "1.20.6", "1.20.4", "1.20.1", "1.19.4", "1.18.2", "1.16.5", "1.12.2", "1.8.9")
    MaterialTheme(colorScheme = darkColorScheme(primary = Green, background = Night, surface = Panel, onBackground = Color.White, onSurface = Color.White)) {
        Scaffold(
            containerColor = Night,
            bottomBar = {
                NavigationBar(containerColor = Panel) {
                    Page.entries.forEach { item ->
                        NavigationBarItem(
                            selected = page == item, onClick = { page = item },
                            icon = {
                                Icon(when (item) {
                                    Page.HOME -> Icons.Default.Home
                                    Page.VERSIONS -> Icons.Default.ViewList
                                    Page.MODS -> Icons.Default.Extension
                                    Page.SETTINGS -> Icons.Default.Settings
                                }, contentDescription = item.label)
                            },
                            label = { Text(item.label, fontSize = 10.sp) },
                            colors = NavigationBarItemDefaults.colors(selectedIconColor = Green, selectedTextColor = Green, indicatorColor = Green.copy(alpha = .13f), unselectedIconColor = Muted, unselectedTextColor = Muted)
                        )
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).background(Green.copy(alpha = .14f), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                        Text("N", color = Green, fontWeight = FontWeight.Black, fontSize = 25.sp)
                    }
                    Spacer(Modifier.width(11.dp))
                    Column {
                        Text("NEXOR", color = Color.White, fontWeight = FontWeight.Black, fontSize = 19.sp, letterSpacing = 2.sp)
                        Text("MINECRAFT LAUNCHER", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    Surface(color = Green.copy(alpha = .12f), shape = RoundedCornerShape(20.dp)) {
                        Text("ALPHA 0.1", color = Green, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(24.dp))
                when (page) {
                    Page.HOME -> HomePage(selectedVersion, { page = Page.VERSIONS }) {
                        // The real game engine is intentionally not represented as ready yet.
                    }
                    Page.VERSIONS -> VersionsPage(versions, selectedVersion) { selectedVersion = it }
                    Page.MODS -> ModsPage()
                    Page.SETTINGS -> SettingsPage()
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun HomePage(version: String, onVersions: () -> Unit, onLaunch: () -> Unit) {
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
                TextButton(onClick = onVersions) { Text("Изменить") }
            }
            Spacer(Modifier.height(10.dp))
            Button(onClick = onLaunch, modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Night), shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("ДВИЖОК В РАЗРАБОТКЕ", fontWeight = FontWeight.Bold)
            }
        }
    }
    Spacer(Modifier.height(18.dp))
    Text("РАЗДЕЛЫ ЛАУНЧЕРА", color = Muted, fontSize = 11.sp, letterSpacing = 1.2.sp)
    Spacer(Modifier.height(10.dp))
    FeatureCard(Icons.Default.Extension, "Моды и дополнения", "Управление модами и загрузчиками — следующий этап.")
    FeatureCard(Icons.Default.Inventory2, "Игровые сборки", "Профили с версиями, настройками и модами.")
    FeatureCard(Icons.Default.Security, "Проверка файлов", "Проверка источника и целостности загружаемых файлов.")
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
private fun VersionsPage(versions: List<String>, selected: String, onSelect: (String) -> Unit) {
    Text("ВЕРСИИ ИГРЫ", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text("Выбери версию для своего игрового профиля.", color = Muted, fontSize = 12.sp)
    Spacer(Modifier.height(15.dp))
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(versions) { version ->
            Surface(color = if (version == selected) Green.copy(alpha = .12f) else Panel, shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth().clickable { onSelect(version) }) {
                Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.SportsEsports, contentDescription = null, tint = if (version == selected) Green else Muted)
                    Spacer(Modifier.width(12.dp))
                    Text("Minecraft Java $version", modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                    if (version == selected) Icon(Icons.Default.CheckCircle, contentDescription = "Выбрано", tint = Green)
                }
            }
        }
    }
}

@Composable
private fun ModsPage() {
    Text("БИБЛИОТЕКА МОДОВ", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text("Поддержка пользовательских модов будет добавлена отдельным модулем.", color = Muted, fontSize = 12.sp)
    Spacer(Modifier.height(18.dp))
    Surface(color = Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Extension, contentDescription = null, tint = Green, modifier = Modifier.size(42.dp))
            Spacer(Modifier.height(10.dp))
            Text("Пока нет установленных модов", fontWeight = FontWeight.Bold)
            Text("Позже здесь будут Forge, Fabric, NeoForge и моды Nexter Studio.", color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SettingsPage() {
    Text("НАСТРОЙКИ", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(14.dp))
    FeatureCard(Icons.Default.Memory, "Память", "Настройка лимита памяти для игры — после интеграции движка.")
    FeatureCard(Icons.Default.Tune, "Графика", "Профили качества и совместимости.")
    FeatureCard(Icons.Default.Folder, "Игровые файлы", "Расположение игровых данных и профилей.")
    FeatureCard(Icons.Default.Info, "О приложении", "NEXOR LAUNCHER · Alpha 0.1")
}
