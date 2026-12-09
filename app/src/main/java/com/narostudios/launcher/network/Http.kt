package com.narostudios.launcher.network

import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.launcher.versions.NaroJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

const val USER_AGENT = "NaroStudios/naro-launcher/0.1.0 (github.com/naro-studios/naro-launcher)"

fun buildHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectionPool(okhttp3.ConnectionPool(8, 5, TimeUnit.MINUTES))
    .dispatcher(okhttp3.Dispatcher().apply {
        // Align with Maximum concurrency (12) and hard max (16); Mojang hosts are few.
        maxRequests = 64
        maxRequestsPerHost = 16
    })
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .callTimeout(0, TimeUnit.SECONDS)
    .addInterceptor { chain ->
        chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
    }
    .build()

/** Cancellation-aware async execution: cancelling the coroutine cancels the HTTP call. */
suspend fun OkHttpClient.await(request: Request): Response = suspendCancellableCoroutine { cont ->
    val call = newCall(request)
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(NaroException.Network("Network error: ${e.message}", e))
        }
        override fun onResponse(call: Call, response: Response) { cont.resume(response) }
    })
}

suspend fun <T> OkHttpClient.getJson(url: String, strategy: DeserializationStrategy<T>, headers: Map<String, String> = emptyMap()): T {
    val req = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
    await(req).use { resp ->
        if (!resp.isSuccessful) throw NaroException.Network("HTTP ${resp.code} for $url")
        val body = withContext(Dispatchers.IO) { resp.body?.string() } ?: throw NaroException.Network("Empty response for $url")
        return try { NaroJson.decodeFromString(strategy, body) }
        catch (e: Exception) { throw NaroException.Network("Unexpected response format from $url", e) }
    }
}
