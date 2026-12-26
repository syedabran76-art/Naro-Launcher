package com.narostudios.launcher.launcher.accounts

import com.narostudios.launcher.BuildConfig
import com.narostudios.launcher.core.BlockReason
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.launcher.versions.NaroJson
import com.narostudios.launcher.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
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
import okhttp3.RequestBody.Companion.toRequestBody

data class DeviceCode(val deviceCode: String, val userCode: String, val verificationUri: String, val expiresInSec: Int, val intervalSec: Int)
data class MsTokens(val accessToken: String, val refreshToken: String)
data class MinecraftSession(val accessToken: String, val expiresAtMs: Long, val uuid: String, val name: String)

/**
 * Microsoft -> Xbox Live -> XSTS -> Minecraft Services, using the OAuth2 *device code* flow so no redirect
 * URI or embedded browser is needed. REQUIRES a registered Entra application (see docs/MICROSOFT_AUTH.md);
 * with no client id configured every call fails with a Blocked(NO_MS_CLIENT_ID) error. Not testable without credentials.
 */
class MicrosoftAuth(private val http: OkHttpClient, private val clientId: String = BuildConfig.MS_CLIENT_ID) {
    val isConfigured get() = clientId.isNotBlank()

    private fun requireConfigured() {
        if (!isConfigured) throw NaroException.Blocked(BlockReason.NO_MS_CLIENT_ID,
            "Microsoft sign-in is unavailable because this build has no NARO_MS_CLIENT_ID configured. Use an Offline profile or rebuild with NARO_MS_CLIENT_ID.")
    }

    suspend fun requestDeviceCode(): DeviceCode {
        requireConfigured()
        val form = FormBody.Builder().add("client_id", clientId).add("scope", SCOPE).build()
        val o = postObject("$LOGIN/devicecode", form)
        return DeviceCode(o.str("device_code"), o.str("user_code"), o.str("verification_uri"),
            o["expires_in"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 900,
            o["interval"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 5)
    }

    /** Polls until the user finishes sign-in, the code expires, or the coroutine is cancelled. */
    suspend fun pollForTokens(code: DeviceCode): MsTokens {
        requireConfigured()
        var interval = code.intervalSec
        val deadline = System.currentTimeMillis() + code.expiresInSec * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val form = FormBody.Builder().add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                .add("client_id", clientId).add("device_code", code.deviceCode).build()
            val (status, o) = post("$LOGIN/token", form)
            if (status in 200..299) return MsTokens(o.str("access_token"), o.str("refresh_token"))
            when (o["error"]?.jsonPrimitive?.contentOrNull) {
                "authorization_pending" -> Unit
                "slow_down" -> interval += 5
                "authorization_declined" -> throw NaroException.Network("Sign-in was declined")
                "expired_token" -> throw NaroException.Network("The sign-in code expired")
                else -> throw NaroException.Network("Microsoft sign-in failed: ${o["error_description"]?.jsonPrimitive?.contentOrNull ?: status}")
            }
        }
        throw NaroException.Network("The sign-in code expired")
    }

    suspend fun refresh(refreshToken: String): MsTokens {
        requireConfigured()
        val form = FormBody.Builder().add("grant_type", "refresh_token").add("client_id", clientId)
            .add("refresh_token", refreshToken).add("scope", SCOPE).build()
        val o = postObject("$LOGIN/token", form)
        return MsTokens(o.str("access_token"), o["refresh_token"]?.jsonPrimitive?.contentOrNull ?: refreshToken)
    }

    /** Exchanges a Microsoft access token for a Minecraft session, verifying game ownership. */
    suspend fun minecraftSession(ms: MsTokens): MinecraftSession {
        val xbl = postJsonObject("https://user.auth.xboxlive.com/user/authenticate", buildJsonObject {
            put("Properties", buildJsonObject {
                put("AuthMethod", "RPS"); put("SiteName", "user.auth.xboxlive.com"); put("RpsTicket", "d=${ms.accessToken}")
            })
            put("RelyingParty", "http://auth.xboxlive.com"); put("TokenType", "JWT")
        })
        val xblToken = xbl.str("Token")
        val uhs = xbl["DisplayClaims"]!!.jsonObject["xui"]!!.jsonArray[0].jsonObject.str("uhs")

        val (xstsStatus, xsts) = postJson("https://xsts.auth.xboxlive.com/xsts/authorize", buildJsonObject {
            put("Properties", buildJsonObject {
                put("SandboxId", "RETAIL")
                put("UserTokens", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(xblToken)) })
            })
            put("RelyingParty", "rp://api.minecraftservices.com/"); put("TokenType", "JWT")
        })
        if (xstsStatus !in 200..299) throw NaroException.Network(xstsError(xsts["XErr"]?.jsonPrimitive?.contentOrNull))
        val xstsToken = xsts.str("Token")

        val mc = postJsonObject("https://api.minecraftservices.com/authentication/login_with_xbox", buildJsonObject {
            put("identityToken", "XBL3.0 x=$uhs;$xstsToken")
        })
        val mcToken = mc.str("access_token")
        val expires = System.currentTimeMillis() + (mc["expires_in"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 86400L) * 1000

        val (profStatus, prof) = get("https://api.minecraftservices.com/minecraft/profile", mcToken)
        if (profStatus == 404) throw NaroException.Blocked(BlockReason.NO_ACCOUNT,
            "This Microsoft account does not own Minecraft: Java Edition.")
        if (profStatus !in 200..299) throw NaroException.Network("Minecraft profile request failed (HTTP $profStatus)")
        return MinecraftSession(mcToken, expires, prof.str("id"), prof.str("name"))
    }

    private fun xstsError(code: String?) = when (code) {
        "2148916233" -> "This Microsoft account has no Xbox profile. Create one at xbox.com first."
        "2148916235" -> "Xbox Live is not available in your country."
        "2148916238" -> "This is a child account; it must be added to a Microsoft family."
        else -> "Xbox authorisation failed (${code ?: "unknown"})."
    }

    // --- HTTP plumbing -------------------------------------------------------------------------
    private suspend fun post(url: String, body: okhttp3.RequestBody): Pair<Int, JsonObject> =
        exec(Request.Builder().url(url).post(body).header("Accept", "application/json").build())

    private suspend fun postObject(url: String, body: okhttp3.RequestBody): JsonObject {
        val (s, o) = post(url, body)
        if (s !in 200..299) throw NaroException.Network("Request failed (HTTP $s)")
        return o
    }

    private suspend fun postJson(url: String, json: JsonObject) =
        post(url, json.toString().toRequestBody("application/json".toMediaType()))

    private suspend fun postJsonObject(url: String, json: JsonObject): JsonObject {
        val (s, o) = postJson(url, json)
        if (s !in 200..299) throw NaroException.Network("Request to ${url.substringAfter("//").substringBefore('/')} failed (HTTP $s)")
        return o
    }

    private suspend fun get(url: String, bearer: String) =
        exec(Request.Builder().url(url).header("Authorization", "Bearer $bearer").header("Accept", "application/json").build())

    private suspend fun exec(req: Request): Pair<Int, JsonObject> = http.await(req).use { r ->
        val text = withContext(Dispatchers.IO) { r.body?.string().orEmpty() }
        val obj = try { NaroJson.parseToJsonElement(text).jsonObject } catch (e: Exception) { JsonObject(emptyMap()) }
        r.code to obj
    }

    private fun JsonObject.str(k: String): String = this[k]?.jsonPrimitive?.contentOrNull
        ?: throw NaroException.Network("Unexpected response: missing '$k'")

    private companion object {
        const val LOGIN = "https://login.microsoftonline.com/consumers/oauth2/v2.0"
        const val SCOPE = "XboxLive.signin offline_access"
    }
}
