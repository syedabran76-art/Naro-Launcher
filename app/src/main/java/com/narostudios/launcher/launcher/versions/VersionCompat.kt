package com.narostudios.launcher.launcher.versions

/**
 * Honest compatibility level. There is deliberately no "Verified" value: nothing may be called compatible
 * until it has actually been launched on a device and recorded in docs/DEVICE_TEST_PLAN.md.
 */
enum class Compat(val label: String) {
    RUNTIME_UNAVAILABLE("No Java runtime"),
    RUNTIME_NOT_INSTALLED("Runtime not installed"),
    BACKEND_MISSING("Launch backend missing"),
    UNVERIFIED("Unverified"),
}

object VersionCompat {
    fun assess(javaMajor: Int, runtimePinned: Boolean, runtimeInstalled: Boolean, backendReady: Boolean): Compat = when {
        !runtimePinned -> Compat.RUNTIME_UNAVAILABLE
        !runtimeInstalled -> Compat.RUNTIME_NOT_INSTALLED
        !backendReady -> Compat.BACKEND_MISSING
        else -> Compat.UNVERIFIED
    }
}
