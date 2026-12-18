package com.nexor.launcher

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class MinecraftAccountSession(
    val playerName: String,
    val uuid: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSeconds: Long,
    val xuid: String,
    val clientId: String
)

internal data class MicrosoftDeviceCodePrompt(
    val userCode: String,
    val verificationUri: String,
    val message: String,
    val expiresInSeconds: Int
)

/**
 * Official Microsoft consumer-account device-code sign-in followed by the
 * Xbox Live -> XSTS -> Minecraft Services exchange.
 *
 * NEXOR never asks for or stores a Microsoft password. Only OAuth tokens are
 * retained, encrypted with an Android Keystore AES/GCM key.
 */
internal class MicrosoftMinecraftAuth(context: Context) {
    private val vault = AccountTokenVault(context.applicationContext)

    suspend fun signIn(
        clientId: String,
        onDeviceCode: suspend (MicrosoftDeviceCodePrompt) -> Unit
    ): MinecraftAccountSession = withContext(Dispatchers.IO) {
        val normalizedClientId = requireClientId(clientId)
        val deviceCode = postForm(
            DEVICE_CODE_URL,
            mapOf(
                "client_id" to normalizedClientId,
                "scope" to OAUTH_SCOPE
            )
        ).requireSuccess("Не удалось запросить код Microsoft")
        val prompt = MicrosoftDeviceCodePrompt(
            userCode = deviceCode.optString("user_code"),
            verificationUri = deviceCode.optString("verification_uri").ifBlank {
                "https://microsoft.com/devicelogin"
            },
            message = deviceCode.optString("message"),
            expiresInSeconds = deviceCode.optInt("expires_in", 900)
        )
        val opaqueDeviceCode = deviceCode.optString("device_code")
        require(prompt.userCode.isNotBlank() && opaqueDeviceCode.isNotBlank()) {
            "Microsoft не вернул код устройства"
        }
        withContext(Dispatchers.Main.immediate) { onDeviceCode(prompt) }

        val intervalSeconds = deviceCode.optInt("interval", 5).coerceIn(1, 30)
        val deadline = System.currentTimeMillis() + prompt.expiresInSeconds.coerceIn(60, 1800) * 1000L
        var pollInterval = intervalSeconds
        var microsoftTokens: JSONObject? = null

        while (System.currentTimeMillis() < deadline) {
            delay(pollInterval * 1000L)
            val tokenResponse = postForm(
                TOKEN_URL,
                mapOf(
                    "grant_type" to DEVICE_CODE_GRANT,
                    "client_id" to normalizedClientId,
                    "device_code" to opaqueDeviceCode
                )
            )
            if (tokenResponse.status in 200..299) {
                microsoftTokens = tokenResponse.body
                break
            }
            when (tokenResponse.body.optString("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> pollInterval = (pollInterval + 5).coerceAtMost(60)
                "authorization_declined" ->
                    throw IllegalStateException("Вход Microsoft был отклонён.")
                "expired_token" ->
                    throw IllegalStateException("Код Microsoft истёк. Запусти вход ещё раз.")
                else -> throw oauthError(tokenResponse.body, "Ошибка входа Microsoft")
            }
        }

        val tokens = microsoftTokens
            ?: throw IllegalStateException("Время действия кода Microsoft истекло.")
        val microsoftAccessToken = tokens.optString("access_token")
        val microsoftRefreshToken = tokens.optString("refresh_token")
        check(microsoftAccessToken.isNotBlank()) { "Microsoft не выдал access token." }
        check(microsoftRefreshToken.isNotBlank()) {
            "Microsoft не выдал refresh token. Проверь разрешение offline_access у приложения."
        }

        val session = exchangeForMinecraftSession(
            microsoftAccessToken,
            microsoftRefreshToken,
            normalizedClientId
        )
        vault.save(session)
        session
    }

    suspend fun restoreSession(clientId: String): MinecraftAccountSession? = withContext(Dispatchers.IO) {
        val saved = vault.load() ?: return@withContext null
        if (saved.expiresAtEpochSeconds > nowSeconds() + TOKEN_REFRESH_SKEW_SECONDS) {
            return@withContext saved
        }
        val normalizedClientId = requireClientId(clientId)
        try {
            val refreshed = postForm(
                TOKEN_URL,
                mapOf(
                    "grant_type" to "refresh_token",
                    "client_id" to normalizedClientId,
                    "refresh_token" to saved.refreshToken,
                    "scope" to OAUTH_SCOPE
                )
            ).requireSuccess("Не удалось обновить сессию Microsoft")
            val newMicrosoftAccessToken = refreshed.optString("access_token")
            check(newMicrosoftAccessToken.isNotBlank()) { "Microsoft не обновил access token." }
            val newRefreshToken = refreshed.optString("refresh_token")
                .ifBlank { saved.refreshToken }
            val session = exchangeForMinecraftSession(newMicrosoftAccessToken, newRefreshToken, normalizedClientId)
            vault.save(session)
            session
        } catch (error: Exception) {
            val reason = error.message.orEmpty().lowercase()
            if (
                reason.contains("invalid_grant") ||
                reason.contains("interaction_required") ||
                reason.contains("invalid_client") ||
                reason.contains("aadsts700082")
            ) {
                vault.clear()
                null
            } else {
                // Keep encrypted credentials after transient network/service failures.
                saved
            }
        }
    }

    fun currentSession(): MinecraftAccountSession? = vault.load()

    fun signOut() = vault.clear()

    private fun exchangeForMinecraftSession(
        microsoftAccessToken: String,
        microsoftRefreshToken: String,
        clientId: String
    ): MinecraftAccountSession {
        val xbox = postJson(
            XBOX_AUTH_URL,
            JSONObject()
                .put(
                    "Properties",
                    JSONObject()
                        .put("AuthMethod", "RPS")
                        .put("SiteName", "user.auth.xboxlive.com")
                        .put("RpsTicket", "d=$microsoftAccessToken")
                )
                .put("RelyingParty", "http://auth.xboxlive.com")
                .put("TokenType", "JWT")
        ).requireSuccess("Xbox Live не принял учётную запись Microsoft")

        val xboxToken = xbox.optString("Token")
        val xui = xbox.optJSONObject("DisplayClaims")?.optJSONArray("xui")
        val claims = xui?.optJSONObject(0)
        val userHash = claims?.optString("uhs").orEmpty()
        check(xboxToken.isNotBlank() && userHash.isNotBlank()) {
            "Xbox Live не вернул необходимые данные сессии."
        }

        val xsts = postJson(
            XSTS_URL,
            JSONObject()
                .put(
                    "Properties",
                    JSONObject()
                        .put("SandboxId", "RETAIL")
                        .put("UserTokens", org.json.JSONArray().put(xboxToken))
                )
                .put("RelyingParty", "rp://api.minecraftservices.com/")
                .put("TokenType", "JWT")
        )
        if (xsts.status !in 200..299) {
            val xerr = xsts.body.optString("XErr")
            throw IllegalStateException(
                "Xbox XSTS отклонил вход (HTTP ${xsts.status}${if (xerr.isNotBlank()) ", код $xerr" else ""}). " +
                    "Проверь состояние Xbox-аккаунта и семейные настройки; ограничения обходить нельзя."
            )
        }
        val xstsToken = xsts.body.optString("Token")
        check(xstsToken.isNotBlank()) { "Xbox XSTS не выдал токен." }
        val xuid = xsts.body.optJSONObject("DisplayClaims")
            ?.optJSONArray("xui")?.optJSONObject(0)?.optString("xid").orEmpty()
        check(xuid.isNotBlank()) { "Xbox XSTS не вернул XUID аккаунта." }

        val minecraftLogin = postJson(
            MINECRAFT_LOGIN_URL,
            JSONObject().put("identityToken", "XBL3.0 x=$userHash;$xstsToken")
        )
        if (minecraftLogin.status !in 200..299) {
            if (minecraftLogin.status == 403) {
                throw IllegalStateException(
                    "Minecraft Services вернул 403 (Invalid app registration). " +
                        "Для Microsoft Client ID этого приложения требуется разрешённый доступ к Minecraft API. " +
                        "Обычная регистрация OAuth сама по себе этого доступа не гарантирует."
                )
            }
            throw httpError(minecraftLogin, "Не удалось получить игровую сессию Minecraft")
        }
        val minecraftAccessToken = minecraftLogin.body.optString("access_token")
        check(minecraftAccessToken.isNotBlank()) { "Minecraft Services не выдал игровой токен." }

        val entitlements = getJson(ENTITLEMENTS_URL, minecraftAccessToken)
            .requireSuccess("Не удалось проверить право доступа к Minecraft")
        val items = entitlements.optJSONArray("items")
        val ownsJavaMinecraft = items != null && (0 until items.length()).any { index ->
            val name = items.optJSONObject(index)?.optString("name").orEmpty()
            name == "product_minecraft" || name == "game_minecraft"
        }
        check(ownsJavaMinecraft) {
            "Для этой учётной записи не подтверждено право доступа к Minecraft Java Edition."
        }

        val profile = getJson(PROFILE_URL, minecraftAccessToken)
        if (profile.status !in 200..299) {
            throw httpError(profile, "У учётной записи не найден профиль Minecraft")
        }
        val uuid = profile.body.optString("id").lowercase()
        val playerName = profile.body.optString("name")
        check(uuid.matches(Regex("[a-f0-9]{32}")) && OfflinePlayerProfile.isValidName(playerName)) {
            "Minecraft Services вернул некорректный профиль игрока."
        }
        val expiresIn = minecraftLogin.body.optLong("expires_in", 86_400L)
            .coerceIn(300L, 86_400L)

        return MinecraftAccountSession(
            playerName = playerName,
            uuid = uuid,
            accessToken = minecraftAccessToken,
            refreshToken = microsoftRefreshToken,
            expiresAtEpochSeconds = nowSeconds() + expiresIn,
            xuid = xuid,
            clientId = clientId
        )
    }

    private fun requireClientId(value: String): String {
        val normalized = value.trim()
        require(normalized.matches(Regex("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))) {
            "Укажи корректный Microsoft Application (client) ID."
        }
        return normalized
    }

    private data class HttpJson(val status: Int, val body: JSONObject) {
        fun requireSuccess(message: String): JSONObject {
            if (status !in 200..299) {
                val detail = body.optString("error").ifBlank {
                    body.optString("errorMessage")
                }.take(160)
                throw IllegalStateException(
                    "$message (HTTP $status${if (detail.isNotBlank()) ": $detail" else ""})."
                )
            }
            return body
        }
    }

    private fun postForm(endpoint: String, values: Map<String, String>): HttpJson {
        val body = values.entries.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
        return request(endpoint, "application/x-www-form-urlencoded; charset=utf-8", body, null)
    }

    private fun postJson(endpoint: String, body: JSONObject): HttpJson =
        request(endpoint, "application/json; charset=utf-8", body.toString(), null)

    private fun getJson(endpoint: String, bearerToken: String): HttpJson =
        request(endpoint, null, null, bearerToken)

    private fun request(
        endpoint: String,
        contentType: String?,
        body: String?,
        bearerToken: String?
    ): HttpJson {
        val connection = (URL(endpoint).openConnection() as HttpsURLConnection).apply {
            requestMethod = if (body == null) "GET" else "POST"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "NEXOR-Launcher/0.9")
            if (contentType != null) setRequestProperty("Content-Type", contentType)
            if (bearerToken != null) setRequestProperty("Authorization", "Bearer $bearerToken")
            if (body != null) doOutput = true
        }
        return try {
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.use { readLimited(it) }.orEmpty()
            val json = if (responseText.isBlank()) JSONObject() else runCatching {
                JSONObject(responseText)
            }.getOrElse { JSONObject() }
            HttpJson(status, json)
        } finally {
            connection.disconnect()
        }
    }

    private fun readLimited(input: InputStream): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= MAX_RESPONSE_BYTES) { "Ответ сервера превышает допустимый размер." }
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun oauthError(body: JSONObject, prefix: String): IllegalStateException {
        val detail = body.optString("error_description")
            .ifBlank { body.optString("error") }
            .take(240)
        return IllegalStateException(if (detail.isBlank()) prefix else "$prefix: $detail")
    }

    private fun httpError(response: HttpJson, prefix: String): IllegalStateException {
        val code = response.body.optString("error").ifBlank {
            response.body.optString("errorMessage")
        }.take(160)
        return IllegalStateException(
            "$prefix (HTTP ${response.status}${if (code.isNotBlank()) ": $code" else ""})."
        )
    }

    private fun nowSeconds(): Long = System.currentTimeMillis() / 1000L

    private companion object {
        const val DEVICE_CODE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode"
        const val TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
        const val XBOX_AUTH_URL = "https://user.auth.xboxlive.com/user/authenticate"
        const val XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize"
        const val MINECRAFT_LOGIN_URL = "https://api.minecraftservices.com/authentication/login_with_xbox"
        const val ENTITLEMENTS_URL = "https://api.minecraftservices.com/entitlements/mcstore"
        const val PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile"
        const val OAUTH_SCOPE = "XboxLive.signin offline_access openid profile"
        const val DEVICE_CODE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"
        const val TOKEN_REFRESH_SKEW_SECONDS = 300L
        const val MAX_RESPONSE_BYTES = 512 * 1024
    }
}

/** Stores account metadata and refresh/access tokens encrypted at rest. */
internal class AccountTokenVault(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun save(session: MinecraftAccountSession) {
        val json = JSONObject()
            .put("playerName", session.playerName)
            .put("uuid", session.uuid)
            .put("accessToken", session.accessToken)
            .put("refreshToken", session.refreshToken)
            .put("expiresAtEpochSeconds", session.expiresAtEpochSeconds)
            .put("xuid", session.xuid)
            .put("clientId", session.clientId)
            .toString()
            .toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(json)
        val payload = cipher.iv + encrypted
        check(preferences.edit().putString(PAYLOAD_KEY, Base64.encodeToString(payload, Base64.NO_WRAP)).commit()) {
            "Не удалось сохранить защищённую сессию."
        }
    }

    fun load(): MinecraftAccountSession? {
        val encoded = preferences.getString(PAYLOAD_KEY, null) ?: return null
        return try {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            require(payload.size > GCM_IV_BYTES + GCM_TAG_BYTES / 8) { "Invalid encrypted session" }
            val iv = payload.copyOfRange(0, GCM_IV_BYTES)
            val ciphertext = payload.copyOfRange(GCM_IV_BYTES, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BYTES, iv))
            val json = JSONObject(String(cipher.doFinal(ciphertext), Charsets.UTF_8))
            MinecraftAccountSession(
                playerName = json.getString("playerName"),
                uuid = json.getString("uuid"),
                accessToken = json.getString("accessToken"),
                refreshToken = json.getString("refreshToken"),
                expiresAtEpochSeconds = json.getLong("expiresAtEpochSeconds"),
                xuid = json.optString("xuid"),
                clientId = json.getString("clientId")
            )
        } catch (_: Exception) {
            clear()
            null
        }
    }

    fun clear() {
        preferences.edit().remove(PAYLOAD_KEY).commit()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFERENCES = "nexor_secure_account"
        const val PAYLOAD_KEY = "encrypted_account_session"
        const val KEY_ALIAS = "nexor.minecraft.account.aes.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BYTES = 128
    }
}
