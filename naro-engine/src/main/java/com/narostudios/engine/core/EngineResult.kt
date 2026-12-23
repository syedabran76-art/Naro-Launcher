package com.narostudios.engine.core

enum class EngineBlockReason {
    NO_JAVA_RUNTIME,
    INCOMPATIBLE_ARCHITECTURE,
    MISSING_NATIVE_BRIDGE,
    MISSING_GL_TRANSLATION,
    MISSING_LWJGL_ANDROID,
    NOT_INSTALLED,
    NO_ACCOUNT,
    NOT_SIGNED_IN,
    NO_MS_CLIENT_ID,
    UNSUPPORTED_VERSION,
}

sealed class EngineException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Network(message: String, cause: Throwable? = null) : EngineException(message, cause)
    class Integrity(message: String) : EngineException(message)
    class Unsupported(message: String) : EngineException(message)
    class Blocked(val reason: EngineBlockReason, message: String) : EngineException(message)
    class LaunchFailure(message: String, cause: Throwable? = null) : EngineException(message, cause)
}

sealed interface EngineResult<out T> {
    data class Success<T>(val value: T) : EngineResult<T>
    data class Blocked(val reason: EngineBlockReason, val message: String) : EngineResult<Nothing>
    data class Failure(val message: String, val cause: Throwable? = null) : EngineResult<Nothing>
}

data class EngineProgress(
    val stage: String,
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    val speedBps: Long = 0,
) {
    val fraction: Float? get() = if (bytesTotal > 0) (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f) else null
}
