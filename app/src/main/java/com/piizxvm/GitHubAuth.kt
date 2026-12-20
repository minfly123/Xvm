package com.piizxvm

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal const val GITHUB_CLIENT_ID = "Ov23lidgJHcFr3vYFiJ7"
private const val KEY_ALIAS = "xvm_github_token_key"

internal data class DeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val interval: Int,
    val expiresIn: Int,
    val createdAtMillis: Long = System.currentTimeMillis()
)

internal data class GitHubIdentity(val login: String, val name: String?)
internal data class CreatedCodespace(val name: String, val webUrl: String)

internal object TokenVault {
    private const val PREFS = "xvm_secure_auth"
    private const val TOKEN = "access"
    private const val REFRESH = "refresh"
    private const val PENDING_DEVICE = "pending_device"

    private fun key(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val iv = bytes.copyOfRange(0, 12)
        val encrypted = bytes.copyOfRange(12, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    fun savePending(context: Context, code: DeviceCode) {
        val json = JSONObject()
            .put("deviceCode", code.deviceCode)
            .put("userCode", code.userCode)
            .put("verificationUri", code.verificationUri)
            .put("interval", code.interval)
            .put("expiresIn", code.expiresIn)
            .put("createdAtMillis", code.createdAtMillis)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(PENDING_DEVICE, encrypt(json.toString())).apply()
    }

    fun pending(context: Context): DeviceCode? = runCatching {
        val encrypted = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PENDING_DEVICE, null) ?: return null
        val json = JSONObject(decrypt(encrypted))
        DeviceCode(
            deviceCode = json.getString("deviceCode"),
            userCode = json.getString("userCode"),
            verificationUri = json.getString("verificationUri"),
            interval = json.getInt("interval"),
            expiresIn = json.getInt("expiresIn"),
            createdAtMillis = json.optLong("createdAtMillis", System.currentTimeMillis())
        ).takeIf { System.currentTimeMillis() < it.createdAtMillis + it.expiresIn * 1000L }
    }.getOrNull()

    fun clearPending(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(PENDING_DEVICE).apply()
    }

    fun save(context: Context, access: String, refresh: String?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(TOKEN, encrypt(access))
            .also { editor -> if (refresh.isNullOrBlank()) editor.remove(REFRESH) else editor.putString(REFRESH, encrypt(refresh)) }
            .apply()
    }

    fun access(context: Context): String? = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TOKEN, null)?.let(::decrypt)
    }.getOrNull()

    fun refresh(context: Context): String? = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(REFRESH, null)?.let(::decrypt)
    }.getOrNull()

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

internal object GitHubAuth {
    suspend fun requestDeviceCode(): DeviceCode = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("client_id", GITHUB_CLIENT_ID)
            .put("scope", "codespace read:user offline_access")
        val json = requestJson("https://github.com/login/device/code", "POST", body, oauth = true)
        DeviceCode(
            deviceCode = json.getString("device_code"),
            userCode = json.getString("user_code"),
            verificationUri = json.optString("verification_uri", "https://github.com/login/device"),
            interval = json.optInt("interval", 5),
            expiresIn = json.optInt("expires_in", 900),
            createdAtMillis = System.currentTimeMillis()
        )
    }

    suspend fun pollForToken(code: DeviceCode): Pair<String, String?> = withContext(Dispatchers.IO) {
        val deadline = code.createdAtMillis + code.expiresIn * 1000L
        var interval = code.interval.coerceAtLeast(5)
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val body = JSONObject()
                .put("client_id", GITHUB_CLIENT_ID)
                .put("device_code", code.deviceCode)
                .put("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
            val response = try {
                requestJson("https://github.com/login/oauth/access_token", "POST", body, oauth = true)
            } catch (error: java.io.IOException) {
                delay(interval * 1000L)
                continue
            }
            val token = response.optString("access_token")
            if (token.isNotBlank()) {
                return@withContext token to response.optString("refresh_token").takeIf { it.isNotBlank() }
            }
            when (response.optString("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> interval += 5
                "access_denied" -> error("Login GitHub ditolak.")
                "expired_token" -> error("Kode login kedaluwarsa. Silakan mulai login lagi.")
                else -> error(response.optString("error_description", "Login GitHub gagal."))
            }
        }
        error("Waktu login habis. Silakan coba lagi.")
    }

    suspend fun identity(token: String): GitHubIdentity = withContext(Dispatchers.IO) {
        val json = requestJson("https://api.github.com/user", "GET", null, token = token)
        GitHubIdentity(json.optString("login"), json.optString("name").takeIf { it.isNotBlank() })
    }

    suspend fun createLinuxCodespace(token: String, displayName: String): CreatedCodespace = withContext(Dispatchers.IO) {
        val repo = requestJson("https://api.github.com/repos/minfly123/Xvm", "GET", null, token = token)
        val repositoryId = repo.getLong("id")
        val body = JSONObject()
            .put("repository_id", repositoryId)
            .put("ref", "main")
            .put("geo", "SoutheastAsia")
            .put("devcontainer_path", ".devcontainer/devcontainer.json")
            .put("display_name", displayName.take(64))
            .put("idle_timeout_minutes", 30)
            .put("retention_period_minutes", 10080)
        val result = requestJson("https://api.github.com/user/codespaces", "POST", body, token = token)
        CreatedCodespace(
            name = result.optString("name"),
            webUrl = result.optString("web_url", "https://github.com/codespaces")
        )
    }

    suspend fun codespaceState(token: String, codespaceName: String): String = withContext(Dispatchers.IO) {
        val json = requestJson("https://api.github.com/user/codespaces/$codespaceName", "GET", null, token = token)
        json.optString("state", "Unknown")
    }

    suspend fun startCodespace(token: String, codespaceName: String) = withContext(Dispatchers.IO) {
        requestJson("https://api.github.com/user/codespaces/$codespaceName/start", "POST", JSONObject(), token = token)
    }

    suspend fun deleteCodespace(token: String, codespaceName: String) = withContext(Dispatchers.IO) {
        require(codespaceName.matches(Regex("[a-zA-Z0-9-]+"))) { "Nama Codespace tidak valid." }
        requestJson("https://api.github.com/user/codespaces/$codespaceName", "DELETE", null, token = token)
    }

    suspend fun probeNoVnc(url: String, cookie: String? = null): String = withContext(Dispatchers.IO) {
        val target = URL(url)
        val connection = (target.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 10000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "text/html")
            if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
        }
        try {
            val code = connection.responseCode
            if (code in 300..399) {
                throw IllegalStateException("Port desktop mengalihkan ke halaman login (HTTP $code). Buka sesi GitHub di browser lalu coba lagi.")
            }
            if (code !in 200..299) {
                throw IllegalStateException("Halaman noVNC belum merespons normal (HTTP $code).")
            }
            val html = connection.inputStream.bufferedReader().use { it.readText() }
            if (!html.contains("noVNC", ignoreCase = true)) {
                throw IllegalStateException("Alamat merespons, tetapi halaman noVNC tidak ditemukan.")
            }
            "HTTP $code · halaman noVNC terdeteksi"
        } finally {
            connection.disconnect()
        }
    }

    suspend fun codespacePortUrl(token: String, codespaceName: String, port: Int = 6080): String = withContext(Dispatchers.IO) {
        require(codespaceName.matches(Regex("[a-zA-Z0-9-]+"))) { "Nama Codespace tidak valid. Buat ulang sesi Xvm." }
        // GitHub Codespaces forwarded-port URLs use the predictable
        // https://CODESPACE-NAME-PORT.app.github.dev hostname.
        // The devcontainer declares forwardPorts so GitHub forwards 6080 automatically.
        "https://$codespaceName-$port.app.github.dev/vnc.html?autoconnect=true&resize=scale&path=websockify"
    }

    private fun requestJson(
        address: String,
        method: String,
        body: JSONObject?,
        token: String? = null,
        oauth: Boolean = false
    ): JSONObject {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Accept", if (oauth) "application/json" else "application/vnd.github+json")
            if (!oauth) {
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                if (token != null) setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = JSONObject(text.ifBlank { "{}" })
            if (connection.responseCode !in 200..299) {
                val message = json.optString("message").ifBlank { "HTTP ${connection.responseCode}" }
                throw IllegalStateException(message)
            }
            return json
        } finally {
            connection.disconnect()
        }
    }
}
