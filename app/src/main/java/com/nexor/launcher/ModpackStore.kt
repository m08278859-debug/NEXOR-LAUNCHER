package com.nexor.launcher

import org.json.JSONObject
import java.io.File
import java.util.Locale

data class ModpackProfile(
    val id: String,
    val name: String,
    val minecraftVersion: String,
    val loader: String
)

/**
 * Stores named modpacks independently from the launcher's shared vanilla
 * versions. Each modpack owns its own mods directory and metadata file.
 */
object ModpackStore {
    private val supportedLoaders = setOf("fabric", "forge", "neoforge", "quilt")

    fun create(
        gameDirectory: File,
        name: String,
        minecraftVersion: String,
        loader: String
    ): ModpackProfile {
        val cleanName = name.trim().replace(Regex("\\s+"), " ").take(48)
        require(cleanName.isNotBlank()) { "Укажи название сборки" }
        require(cleanName != "." && cleanName != ".." &&
            !cleanName.contains('/') && !cleanName.contains('\\')
        ) { "Название сборки не должно содержать пути к папкам" }
        require(minecraftVersion.matches(Regex("[A-Za-z0-9._-]{1,80}"))) {
            "Недопустимая версия Minecraft"
        }
        require(loader in supportedLoaders) { "Неизвестный загрузчик модов" }

        val base = File(gameDirectory, "modpacks").canonicalFile
        check(base.mkdirs() || base.isDirectory) { "Не удалось создать каталог сборок" }
        val slug = cleanName.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(28)
            .ifBlank { "modpack" }
        var id = "$slug-${minecraftVersion.replace('.', '-')}"
        var suffix = 2
        while (File(base, id).exists()) {
            id = "$slug-${minecraftVersion.replace('.', '-')}-${suffix++}"
        }

        val directory = File(base, id).canonicalFile
        require(directory.path.startsWith(base.path + File.separator)) {
            "Путь сборки выходит за каталог сборок"
        }
        check(directory.mkdirs()) { "Не удалось создать папку сборки" }
        val profile = ModpackProfile(id, cleanName, minecraftVersion, loader)
        try {
            File(directory, "profile.json").writeText(
                JSONObject()
                    .put("id", profile.id)
                    .put("name", profile.name)
                    .put("minecraftVersion", profile.minecraftVersion)
                    .put("loader", profile.loader)
                    .toString(2),
                Charsets.UTF_8
            )
            val mods = File(directory, "mods")
            check(mods.mkdirs() || mods.isDirectory) { "Не удалось создать папку модов сборки" }
        } catch (error: Exception) {
            directory.deleteRecursively()
            throw error
        }
        return profile
    }

    fun list(gameDirectory: File): List<ModpackProfile> {
        val base = File(gameDirectory, "modpacks")
        return base.listFiles()
            .orEmpty()
            .asSequence()
            .filter { it.isDirectory }
            .mapNotNull { directory ->
                runCatching {
                    val file = File(directory, "profile.json")
                    if (!file.isFile) return@runCatching null
                    val json = JSONObject(file.readText(Charsets.UTF_8))
                    val id = json.optString("id")
                    val name = json.optString("name")
                    val version = json.optString("minecraftVersion")
                    val loader = json.optString("loader")
                    if (id != directory.name || name.isBlank() ||
                        !version.matches(Regex("[A-Za-z0-9._-]{1,80}")) ||
                        loader !in supportedLoaders
                    ) null else ModpackProfile(id, name, version, loader)
                }.getOrNull()
            }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
            .toList()
    }

    fun modsDirectory(gameDirectory: File, profileId: String): File {
        require(profileId.matches(Regex("[a-z0-9][a-z0-9-]{0,80}"))) {
            "Недопустимый ID сборки"
        }
        val base = File(gameDirectory, "modpacks").canonicalFile
        val directory = File(File(base, profileId), "mods").canonicalFile
        require(directory.path.startsWith(base.path + File.separator)) {
            "Путь к модам выходит за каталог сборок"
        }
        check(directory.mkdirs() || directory.isDirectory) {
            "Не удалось создать папку модов сборки"
        }
        return directory
    }
}

    /** The game's working directory is the parent of the pack's mods folder. */
    fun instanceDirectory(gameDirectory: File, profileId: String): File {
        val mods = modsDirectory(gameDirectory, profileId)
        val instance = mods.parentFile?.canonicalFile
            ?: throw IllegalStateException("Не удалось определить папку запуска сборки")
        val base = File(gameDirectory, "modpacks").canonicalFile
        require(instance.parentFile == base) {
            "Папка запуска сборки выходит за каталог сборок"
        }
        check(File(instance, "profile.json").isFile) {
            "Метаданные сборки не найдены"
        }
        return instance
    }
}
