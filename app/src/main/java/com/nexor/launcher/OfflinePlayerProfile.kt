package com.nexor.launcher

import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Local-only Minecraft identity. No account credentials or network tokens are used.
 * Intended for single-player and servers that allow offline identities.
 */
internal object OfflinePlayerProfile {
    const val DEFAULT_NAME = "Nexor"
    private val validName = Regex("[A-Za-z0-9_]{3,16}")

    fun isValidName(name: String): Boolean = validName.matches(name)

    fun requireValidName(name: String): String {
        require(isValidName(name)) {
            "Ник должен содержать 3–16 латинских букв, цифр или символов подчёркивания"
        }
        return name
    }

    /** Minecraft offline UUID: name-based UUID for "OfflinePlayer:<name>". */
    fun uuid(name: String): UUID = UUID.nameUUIDFromBytes(
        "OfflinePlayer:${requireValidName(name)}".toByteArray(StandardCharsets.UTF_8)
    )

    fun uuidWithoutDashes(name: String): String = uuid(name).toString().replace("-", "")
}
