package com.narostudios.launcher


/**
 * Bounded suspend runner for JVM unit tests.
 */
fun <T> runSuspend(block: suspend () -> T): T =
    kotlinx.coroutines.runBlocking {
        kotlinx.coroutines.withTimeout(45_000) {
            block()
        }
    }

/**
 * HTTP client with short timeouts for local MockWebServer tests.
 * Production HTTP configuration remains unchanged.
 */
fun testHttpClient() = com.narostudios.launcher.network.buildHttpClient()
    .newBuilder()
    .connectTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
    .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
    .callTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
    .build()
