package com.narostudios.launcher.launcher.customization

import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.launcher.versions.NaroJson
import com.narostudios.launcher.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

@Serializable data class RemoteSkin(val id: String = "", val state: String = "", val url: String = "", val variant: String = "CLASSIC")
@Serializable data class RemoteCape(val id: String, val state: String = "INACTIVE", val url: String = "", val alias: String = "")
@Serializable data class RemoteProfile(val id: String, val name: String, val skins: List<RemoteSkin> = emptyList(), val capes: List<RemoteCape> = emptyList())

/** Official skin/cape endpoints. Requires a Microsoft account bearer token. Unverified without credentials. */
class MinecraftServices(private val http: OkHttpClient) {
    private val base = "https://api.minecraftservices.com/minecraft/profile"

    suspend fun profile(bearer: String): RemoteProfile {
        val text = send(Request.Builder().url(base).header("Authorization", "Bearer $bearer").build())
        return NaroJson.decodeFromString(RemoteProfile.serializer(), text)
    }

    suspend fun uploadSkin(bearer: String, png: File, slim: Boolean) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("variant", if (slim) "slim" else "classic")
            .addFormDataPart("file", "skin.png", png.asRequestBody("image/png".toMediaType()))
            .build()
        send(Request.Builder().url("$base/skins").header("Authorization", "Bearer $bearer").post(body).build())
    }

    suspend fun setActiveCape(bearer: String, capeId: String) {
        val json = """{"capeId":"$capeId"}""".toRequestBody("application/json".toMediaType())
        send(Request.Builder().url("$base/capes/active").header("Authorization", "Bearer $bearer").put(json).build())
    }

    suspend fun hideCape(bearer: String) {
        send(Request.Builder().url("$base/capes/active").header("Authorization", "Bearer $bearer").delete().build())
    }

    private suspend fun send(req: Request): String = http.await(req).use { r ->
        val text = withContext(Dispatchers.IO) { r.body?.string().orEmpty() }
        if (!r.isSuccessful) throw NaroException.Network("Minecraft Services returned HTTP ${r.code}")
        text
    }
}
