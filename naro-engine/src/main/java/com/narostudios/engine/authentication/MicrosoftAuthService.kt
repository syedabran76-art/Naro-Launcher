package com.narostudios.engine.authentication

import com.narostudios.engine.core.EngineBlockReason
import com.narostudios.engine.core.EngineException
import com.narostudios.engine.versions.EngineJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

data class DeviceCodePrompt(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresInSec: Int,
    val intervalSec: Int,
)

data class OAuthTokens(
    val accessToken: String,
    val refreshToken: String,
)

data class MinecraftAuthProfile(
    val uuid: String,
    val username: String,
    val accessToken: String,
    val expiresAtMs: Long,
)

interface TokenStorage {
    fun put(key: String, value: String)
    fun get(key: String): String?
    fun remove(key: String)
}

/**
 * Independent Microsoft OAuth2 (Device Code) -> Xbox Live -> XSTS -> Minecraft Services
 * authentication service for NARO ENGINE. Never collects or stores user passwords.
 */
class MicrosoftAuthService(
    private val http: OkHttpClient,
    private val clientId: String,
    private val tokenStorage: TokenStorage,
) {
    val isConfigured: Boolean get() = clientId.isNotBlank()

    private fun requireConfigured() {
        if (!isConfigured) {
            throw EngineException.Blocked(
                EngineBlockReason.NO_MS_CLIENT_ID,
                "Microsoft sign-in requires a configured Entra application client ID (NARO_MS_CLIENT_ID).",
            )
        }
    }

    suspend fun requestDeviceCode(): DeviceCodePrompt {
        requireConfigured()
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("scope", SCOPE)
            .build()
        val obj = postForm("$LOGIN_BASE/devicecode", form)
        return DeviceCodePrompt(
            deviceCode = obj.str("device_code"),
            userCode = obj.str("user_code"),
            verificationUri = obj.str("verification_uri"),
            expiresInSec = obj["expires_in"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 900,
            intervalSec = obj["interval"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 5,
        )
    }

    suspend fun pollForTokens(prompt: DeviceCodePrompt): OAuthTokens {
        requireConfigured()
        var interval = prompt.intervalSec.coerceAtLeast(1)
        val deadline = System.currentTimeMillis() + prompt.expiresInSec * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val form = FormBody.Builder()
                .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                .add("client_id", clientId)
                .add("device_code", prompt.deviceCode)
                .build()
            val (status, obj) = exec(Request.Builder().url("$LOGIN_BASE/token").post(form).build())
            if (status in 200..299) {
                return OAuthTokens(obj.str("access_token"), obj.str("refresh_token"))
            }
            when (obj["error"]?.jsonPrimitive?.contentOrNull) {
                "authorization_pending" -> Unit
                "slow_down" -> interval += 5
                "authorization_declined" -> throw EngineException.Network("Microsoft sign-in was declined by user.")
                "expired_token" -> throw EngineException.Network("Device code expired before sign-in completed.")
                else -> throw EngineException.Network(
                    "Microsoft token exchange failed (${obj["error_description"]?.jsonPrimitive?.contentOrNull ?: status})."
                )
            }
        }
        throw EngineException.Network("Device code expired.")
    }

    suspend fun refreshTokens(refreshToken: String): OAuthTokens {
        requireConfigured()
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", clientId)
            .add("refresh_token", refreshToken)
            .add("scope", SCOPE)
            .build()
        val obj = postForm("$LOGIN_BASE/token", form)
        return OAuthTokens(
            accessToken = obj.str("access_token"),
            refreshToken = obj["refresh_token"]?.jsonPrimitive?.contentOrNull ?: refreshToken,
        )
    }

    suspend fun authenticateMinecraft(tokens: OAuthTokens): MinecraftAuthProfile {
        val xbl = postJsonObject(
            "https://user.auth.xboxlive.com/user/authenticate",
            buildJsonObject {
                put("Properties", buildJsonObject {
                    put("AuthMethod", "RPS")
                    put("SiteName", "user.auth.xboxlive.com")
                    put("RpsTicket", "d=${tokens.accessToken}")
                })
                put("RelyingParty", "http://auth.xboxlive.com")
                put("TokenType", "JWT")
            },
        )
        val xblToken = xbl.str("Token")
        val uhs = xbl["DisplayClaims"]!!.jsonObject["xui"]!!.jsonArray[0].jsonObject.str("uhs")

        val (xstsStatus, xsts) = postJson(
            "https://xsts.auth.xboxlive.com/xsts/authorize",
            buildJsonObject {
                put("Properties", buildJsonObject {
                    put("SandboxId", "RETAIL")
                    put("UserTokens", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(xblToken)) })
                })
                put("RelyingParty", "rp://api.minecraftservices.com/")
                put("TokenType", "JWT")
            },
        )
        if (xstsStatus !in 200..299) {
            val code = xsts["XErr"]?.jsonPrimitive?.contentOrNull
            throw EngineException.Network(xstsErrorMessage(code))
        }
        val xstsToken = xsts.str("Token")

        val mc = postJsonObject(
            "https://api.minecraftservices.com/authentication/login_with_xbox",
            buildJsonObject { put("identityToken", "XBL3.0 x=$uhs;$xstsToken") },
        )
        val mcToken = mc.str("access_token")
        val expiresIn = mc["expires_in"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 86400L
        val expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L

        val (profStatus, prof) = exec(
            Request.Builder()
                .url("https://api.minecraftservices.com/minecraft/profile")
                .header("Authorization", "Bearer $mcToken")
                .header("Accept", "application/json")
                .build(),
        )
        if (profStatus == 404) {
            throw EngineException.Blocked(
                EngineBlockReason.NO_ACCOUNT,
                "This Microsoft account does not own Minecraft: Java Edition.",
            )
        }
        if (profStatus !in 200..299) {
            throw EngineException.Network("Minecraft profile check failed (HTTP $profStatus).")
        }

        val profile = MinecraftAuthProfile(
            uuid = prof.str("id"),
            username = prof.str("name"),
            accessToken = mcToken,
            expiresAtMs = expiresAtMs,
        )
        persistSession(profile, tokens.refreshToken)
        return profile
    }

    suspend fun getValidAccessToken(uuid: String): String {
        val exp = tokenStorage.get("ms_exp:$uuid")?.toLongOrNull() ?: 0L
        val cached = tokenStorage.get("ms_mc:$uuid")
        if (cached != null && exp - System.currentTimeMillis() > 5 * 60_000L) {
            return cached
        }
        val refresh = tokenStorage.get("ms_refresh:$uuid")
            ?: throw EngineException.Blocked(EngineBlockReason.NOT_SIGNED_IN, "Microsoft session expired; sign in again.")
        val refreshed = refreshTokens(refresh)
        return authenticateMinecraft(refreshed).accessToken
    }

    fun logout(uuid: String) {
        tokenStorage.remove("ms_refresh:$uuid")
        tokenStorage.remove("ms_mc:$uuid")
        tokenStorage.remove("ms_exp:$uuid")
    }

    private fun persistSession(profile: MinecraftAuthProfile, refreshToken: String) {
        tokenStorage.put("ms_refresh:${profile.uuid}", refreshToken)
        tokenStorage.put("ms_mc:${profile.uuid}", profile.accessToken)
        tokenStorage.put("ms_exp:${profile.uuid}", profile.expiresAtMs.toString())
    }

    private fun xstsErrorMessage(code: String?) = when (code) {
        "2148916233" -> "No Xbox profile exists for this Microsoft account."
        "2148916235" -> "Xbox Live is not available in your region."
        "2148916238" -> "This child account must be added to a Microsoft family."
        else -> "Xbox XSTS authorization failed (${code ?: "unknown"})."
    }

    private suspend fun postForm(url: String, body: RequestBody): JsonObject {
        val (s, o) = exec(Request.Builder().url(url).post(body).header("Accept", "application/json").build())
        if (s !in 200..299) throw EngineException.Network("OAuth request failed (HTTP $s)")
        return o
    }

    private suspend fun postJson(url: String, json: JsonObject): Pair<Int, JsonObject> =
        exec(
            Request.Builder()
                .url(url)
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .header("Accept", "application/json")
                .build(),
        )

    private suspend fun postJsonObject(url: String, json: JsonObject): JsonObject {
        val (s, o) = postJson(url, json)
        if (s !in 200..299) throw EngineException.Network("Request to $url failed (HTTP $s)")
        return o
    }

    private suspend fun exec(req: Request): Pair<Int, JsonObject> = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            val obj = try {
                EngineJson.parseToJsonElement(bodyStr).jsonObject
            } catch (_: Exception) {
                JsonObject(emptyMap())
            }
            resp.code to obj
        }
    }

    private fun JsonObject.str(key: String): String =
        this[key]?.jsonPrimitive?.contentOrNull ?: throw EngineException.Network("Missing field '$key' in auth response")

    companion object {
        private const val LOGIN_BASE = "https://login.microsoftonline.com/consumers/oauth2/v2.0"
        private const val SCOPE = "XboxLive.signin offline_access"
    }
}
