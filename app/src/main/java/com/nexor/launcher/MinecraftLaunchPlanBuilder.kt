package com.nexor.launcher

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Builds a diagnostic launch plan from resolved Mojang metadata.
 *
 * This deliberately does not start the game: Android-compatible LWJGL,
 * authentication and the final native launch bridge are separate milestones.
 */
internal data class MinecraftLaunchPlan(
    val versionId: String,
    val javaMajor: Int,
    val mainClass: String,
    val windowingBackend: MinecraftWindowingBackend,
    val instanceDirectory: File,
    val nativesDirectory: File,
    val classpath: List<File>,
    val jvmArguments: List<String>,
    val gameArguments: List<String>,
    val unresolvedPlaceholders: Set<String>,
    val missingLibraries: List<String>,
    val missingFiles: List<String>,
    val missingAssetObjects: Int,
    val skippedLibraries: Int
) {
    val isMetadataComplete: Boolean
        get() = unresolvedPlaceholders.isEmpty() &&
            missingLibraries.isEmpty() &&
            missingFiles.isEmpty() &&
            missingAssetObjects == 0
}

internal object MinecraftLaunchPlanBuilder {
    private val placeholderPattern = Regex("\\$\\{([A-Za-z0-9_]+)}")
    private val safeVersionId = Regex("[A-Za-z0-9._-]{1,80}")

    fun build(
        versionId: String,
        metadata: JSONObject,
        gameDirectory: File,
        runtimeHome: File,
        playerName: String = OfflinePlayerProfile.DEFAULT_NAME,
        session: MinecraftAccountSession? = null,
        width: Int? = null,
        height: Int? = null,
        instanceDirectory: File = gameDirectory
    ): MinecraftLaunchPlan {
        require(safeVersionId.matches(versionId)) { "Invalid version identifier" }
        val root = gameDirectory.canonicalFile
        val instanceRoot = instanceDirectory.canonicalFile
        require(instanceRoot == root || instanceRoot.path.startsWith(root.path + File.separator)) {
            "Instance directory escapes game directory"
        }
        check(instanceRoot.mkdirs() || instanceRoot.isDirectory) {
            "Cannot create selected instance directory"
        }
        val versionDirectory = File(File(root, "versions"), versionId).canonicalFile
        require(versionDirectory.path.startsWith(root.path + File.separator)) {
            "Version directory escapes game directory"
        }

        val javaMajor = metadata.optJSONObject("javaVersion")?.optInt("majorVersion") ?: 8
        require(javaMajor in 8..99) { "Invalid Java major version" }
        val mainClass = metadata.optString("mainClass").trim()
        require(mainClass.matches(Regex("[A-Za-z0-9_.$]+"))) { "Invalid or missing Minecraft main class" }

        val assetIndex = metadata.optJSONObject("assetIndex")?.optString("id")
            ?.takeIf { it.isNotBlank() }
            ?: metadata.optString("assets").takeIf { it.isNotBlank() }
            ?: versionId
        val nativesDirectory = File(versionDirectory, "natives")
        val values = linkedMapOf(
            "version_name" to versionId,
            "game_directory" to instanceRoot.absolutePath,
            "assets_root" to File(root, "assets").absolutePath,
            "assets_index_name" to assetIndex,
            // Pre-1.6 clients use --assetsDir ${game_assets}, which always
            // points at the launcher's shared legacy virtual directory.
            "game_assets" to MinecraftAssetLayout.legacyVirtualDirectory(root).absolutePath,
            "natives_directory" to nativesDirectory.absolutePath,
            "library_directory" to File(root, "libraries").absolutePath,
            "launcher_name" to "NEXOR",
            "launcher_version" to "0.8.0",
            "version_type" to metadata.optString("type").ifBlank { "release" },
            "classpath_separator" to File.pathSeparator,
            "classpath" to ""
        )
        val effectivePlayerName = session?.playerName ?: OfflinePlayerProfile.requireValidName(playerName)
        val effectiveUuid = session?.uuid?.replace("-", "")?.lowercase()
            ?: OfflinePlayerProfile.uuidWithoutDashes(effectivePlayerName)
        values["auth_player_name"] = effectivePlayerName
        values["auth_uuid"] = effectiveUuid
        if (session != null) {
            require(session.accessToken.isNotBlank()) { "Minecraft account session has no access token" }
            require(effectiveUuid.matches(Regex("[a-f0-9]{32}"))) { "Minecraft account session has an invalid UUID" }
            require(session.clientId.matches(Regex("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))) {
                "Minecraft account session has an invalid client ID"
            }
            values["clientid"] = session.clientId
            values["auth_access_token"] = session.accessToken
            values["auth_session"] = "token:${session.accessToken}:$effectiveUuid"
            values["auth_xuid"] = session.xuid
            values["user_type"] = "msa"
            values["user_properties"] = "{}"
        }
        // Without an authenticated account, token/session placeholders remain
        // unresolved. Local nicknames never fabricate game credentials.
        val loggingFile = metadata.optJSONObject("logging")?.optJSONObject("client")
            ?.optJSONObject("file")
        val loggingId = loggingFile?.optString("id")?.takeIf { it.isNotBlank() }
        val missingFiles = mutableListOf<String>()
        if (loggingId != null) {
            require(loggingId.matches(Regex("[A-Za-z0-9._-]{1,120}"))) {
                "Invalid logging configuration id"
            }
            val loggingPath = safeChild(File(root, "assets/log_configs"), loggingId)
            values["path"] = loggingPath.absolutePath
            if (!loggingPath.isFile) {
                missingFiles.add(loggingPath.relativeTo(root).invariantSeparatorsPath)
            }
        }
        var missingAssetObjects = 0
        if (metadata.has("assetIndex") || metadata.has("assets")) {
            val indexFile = safeChild(
                File(root, "assets/indexes"),
                "$assetIndex.json"
            )
            if (!indexFile.isFile) {
                missingFiles.add(indexFile.relativeTo(root).invariantSeparatorsPath)
            } else {
                val indexJson = JSONObject(indexFile.readText(Charsets.UTF_8))
                val objects = indexJson.optJSONObject("objects")
                if (objects != null) {
                    val keys = objects.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val hash = objects.optJSONObject(key)?.optString("hash").orEmpty().lowercase()
                        if (!hash.matches(Regex("[a-f0-9]{40}"))) continue
                        val objectFile = safeChild(
                            File(root, "assets/objects"),
                            "${hash.substring(0, 2)}/$hash"
                        )
                        if (!objectFile.isFile) missingAssetObjects++
                    }
                }
            }
        }
        width?.takeIf { it > 0 }?.let { values["resolution_width"] = it.toString() }
        height?.takeIf { it > 0 }?.let { values["resolution_height"] = it.toString() }

        val libraries = metadata.optJSONArray("libraries")
        val classpath = mutableListOf<File>()
        val missingLibraries = mutableListOf<String>()
        var skippedLibraries = 0
        if (libraries != null) {
            for (index in 0 until libraries.length()) {
                val library = libraries.optJSONObject(index) ?: continue
                if (!MojangRuleEvaluator.isAllowed(library.optJSONArray("rules"))) {
                    skippedLibraries++
                    continue
                }
                val artifactPath = library.optJSONObject("downloads")
                    ?.optJSONObject("artifact")?.optString("path")
                    ?.takeIf { it.isNotBlank() }
                    ?: legacyArtifactPath(library.optString("name"))
                if (artifactPath == null) {
                    skippedLibraries++
                    continue
                }
                val artifact = safeChild(File(root, "libraries"), artifactPath)
                if (artifact.isFile) {
                    classpath.add(artifact)
                } else {
                    missingLibraries.add(library.optString("name").ifBlank { artifactPath })
                }
            }
        }

        val clientJar = File(versionDirectory, "$versionId.jar")
        require(clientJar.isFile) { "Minecraft client JAR is missing: ${clientJar.name}" }
        classpath.add(clientJar)
        values["classpath"] = classpath.joinToString(File.pathSeparator) { it.absolutePath }

        val unresolved = linkedSetOf<String>()
        val argumentData = metadata.optJSONObject("arguments")
        val jvmRaw = argumentData?.optJSONArray("jvm")
        val gameRaw = argumentData?.optJSONArray("game")
        val jvmArguments = if (jvmRaw != null) {
            flattenArguments(jvmRaw, unresolved, values)
        } else {
            legacyJvmArguments(runtimeHome, nativesDirectory, classpath, unresolved, values)
        }
        val gameArguments = if (gameRaw != null) {
            flattenArguments(gameRaw, unresolved, values)
        } else {
            val legacy = metadata.optString("minecraftArguments")
            if (legacy.isNotBlank()) {
                flattenLegacyArguments(legacy, unresolved, values)
            } else {
                emptyList()
            }
        }

        return MinecraftLaunchPlan(
            versionId = versionId,
            javaMajor = javaMajor,
            mainClass = mainClass,
            windowingBackend = MinecraftWindowingBackendDetector.detect(metadata),
            instanceDirectory = instanceRoot,
            nativesDirectory = nativesDirectory.canonicalFile,
            classpath = classpath.distinctBy { it.canonicalPath },
            jvmArguments = jvmArguments,
            gameArguments = gameArguments,
            unresolvedPlaceholders = unresolved,
            missingLibraries = missingLibraries,
            missingFiles = missingFiles,
            missingAssetObjects = missingAssetObjects,
            skippedLibraries = skippedLibraries
        )
    }

    private fun flattenArguments(
        source: JSONArray,
        unresolved: MutableSet<String>,
        values: Map<String, String>
    ): List<String> {
        val output = mutableListOf<String>()
        for (index in 0 until source.length()) {
            when (val item = source.get(index)) {
                is String -> output.add(expand(item, unresolved, values))
                is JSONObject -> {
                    if (MojangRuleEvaluator.isAllowed(item.optJSONArray("rules"))) {
                        val value = item.opt("value")
                        when (value) {
                            is String -> output.add(expand(value, unresolved, values))
                            is JSONArray -> {
                                for (valueIndex in 0 until value.length()) {
                                    val part = value.optString(valueIndex)
                                    if (part.isNotEmpty()) {
                                        output.add(expand(part, unresolved, values))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return output
    }

    private fun flattenLegacyArguments(
        raw: String,
        unresolved: MutableSet<String>,
        values: Map<String, String>
    ): List<String> {
        val tokens = Regex(""""([^"]*)"|'([^']*)'|(\S+) """.replace(" ", ""))
            .findAll(raw)
            .map { match -> match.groups[1]?.value ?: match.groups[2]?.value ?: match.value }
        return tokens.map { expand(it, unresolved, values) }.toList()
    }

    private fun legacyJvmArguments(
        runtimeHome: File,
        nativesDirectory: File,
        classpath: List<File>,
        unresolved: MutableSet<String>,
        values: Map<String, String>
    ): List<String> {
        val raw = listOf(
            "-Djava.library.path=${nativesDirectory.absolutePath}",
            "-Dminecraft.launcher.brand=NEXOR",
            "-Dminecraft.launcher.version=0.8.0",
            "-cp",
            classpath.joinToString(File.pathSeparator) { it.absolutePath }
        )
        // runtimeHome is intentionally validated here; execution is handled by a later bridge.
        require(runtimeHome.isDirectory) { "Selected Java runtime is not installed" }
        return raw.map { expand(it, unresolved, values) }
    }

    private fun expand(
        input: String,
        unresolved: MutableSet<String>,
        values: Map<String, String>
    ): String = placeholderPattern.replace(input) { match ->
        val key = match.groupValues[1]
        values[key] ?: run {
            unresolved.add(key)
            match.value
        }
    }

    private fun legacyArtifactPath(coordinate: String): String? {
        val coordinateAndExtension = coordinate.split('@', limit = 2)
        val parts = coordinateAndExtension[0].split(':')
        if (parts.size !in 3..4) return null
        val group = parts[0]
        val artifact = parts[1]
        val version = parts[2]
        val classifier = parts.getOrNull(3).orEmpty()
        val extension = coordinateAndExtension.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "jar"
        if (!extension.matches(Regex("[A-Za-z0-9]{1,10}"))) return null
        if (classifier.contains("natives", ignoreCase = true)) return null
        if (listOf(group, artifact, version, classifier).any {
                it.contains("..") || it.contains('/') || it.contains('\\')
            }) return null
        if (listOf(group, artifact, version).any { it.isBlank() }) return null
        val groupPath = group.replace('.', '/')
        val classifierSuffix = if (classifier.isBlank()) "" else "-$classifier"
        return "$groupPath/$artifact/$version/$artifact-$version$classifierSuffix.$extension"
    }

    private fun safeChild(parent: File, relativePath: String): File {
        require(relativePath.isNotBlank()) { "Empty library path" }
        val root = parent.canonicalFile
        val target = File(root, relativePath).canonicalFile
        require(target.path.startsWith(root.path + File.separator)) {
            "Library path escapes libraries directory"
        }
        return target
    }
}

/** Mojang version rules: rules are evaluated in order; the last match wins. */
internal object MojangRuleEvaluator {
    fun isAllowed(rules: JSONArray?): Boolean {
        if (rules == null) return true
        var allowed = false
        for (index in 0 until rules.length()) {
            val rule = rules.optJSONObject(index) ?: continue
            if (matches(rule)) {
                when (rule.optString("action")) {
                    "allow" -> allowed = true
                    "disallow" -> allowed = false
                }
            }
        }
        return allowed
    }

    private fun matches(rule: JSONObject): Boolean {
        val os = rule.optJSONObject("os")
        if (os != null) {
            val name = os.optString("name")
            if (name.isNotBlank() && name != "linux") return false
            val arch = os.optString("arch")
            if (arch.isNotBlank() && runCatching {
                    !Regex(arch).matches("aarch64") && !Regex(arch).matches("arm64")
                }.getOrDefault(true)
            ) return false
            val version = os.optString("version")
            if (version.isNotBlank() && runCatching {
                    !Regex(version).matches(System.getProperty("os.version").orEmpty())
                }.getOrDefault(true)
            ) return false
        }
        val features = rule.optJSONObject("features") ?: return true
        val keys = features.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            // These are launcher capabilities, not facts about the Android device.
            val supported = when (key) {
                "is_demo_user", "has_custom_resolution" -> false
                else -> false
            }
            if (features.optBoolean(key, false) != supported) return false
        }
        return true
    }
}
