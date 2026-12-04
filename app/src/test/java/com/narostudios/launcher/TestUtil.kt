package com.narostudios.launcher

import java.util.concurrent.CountDownLatch
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

/** Dependency-free suspend runner so pure-logic tests need no coroutine test library. */
fun <T> runSuspend(block: suspend () -> T): T {
    var result: Result<T>? = null
    val latch = CountDownLatch(1)
    block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it; latch.countDown() })
    latch.await()
    return result!!.getOrThrow()
}
