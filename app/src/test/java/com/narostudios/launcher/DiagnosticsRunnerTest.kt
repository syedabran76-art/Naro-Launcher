package com.narostudios.launcher

import com.narostudios.launcher.diag.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsRunnerTest {
    private open class FakeEnv : DiagnosticsEnv {
        override val manufacturer = "Acme"; override val model = "P1"; override val androidRelease = "14"; override val sdk = 34
        override val abis = listOf("arm64-v8a", "armeabi-v7a")
        override fun ram() = 8000 to 3000
        override fun freeStorageMb(): Long? = 20_000
        override fun requiredNativeLibs() = mapOf("libnaroengine.so" to true, "libc++_shared.so" to true)
        override fun java(major: Int) = JavaState.INSTALLED
        override fun selectedJavaRequirement(): Int? = 21
        override fun gameDir() = GameDirState("/g", true, true, null)
        override fun install() = InstallReport(InstallCheck.VERIFIED, "1.21.1", emptyList(), deep = true)
        override fun gl(): Pair<String, String>? = "Mali-G78" to "OpenGL ES 3.2"
        override fun glesDeclared(): String? = "3.2"
        override fun network(): Pair<Boolean, Boolean>? = true to true
        override suspend fun reachMojang(): Boolean? = true
        override fun profile() = ProfileState("offline", "Alex", true)
        override fun microsoftConfigured() = false
    }

    private fun run(env: DiagnosticsEnv) = runSuspend { DiagnosticsRunner.run(env) }
    private fun List<CheckResult>.of(id: String) = first { it.id == id }

    @Test fun healthyDevicePassesWhileUnconfiguredMicrosoftIsAWarning() {
        val r = run(FakeEnv())
        assertEquals(CheckStatus.PASS, r.of("abi").status); assertEquals(CheckStatus.PASS, r.of("native").status)
        assertEquals(CheckStatus.PASS, r.of("install").status); assertEquals(CheckStatus.WARNING, r.of("msa").status)
        assertTrue(r.of("msa").detail.contains("no Entra client ID"))
    }

    @Test fun missingNativeLibraryAndWrongAbiFail() {
        val r = run(object : FakeEnv() { override val abis = listOf("armeabi-v7a"); override fun requiredNativeLibs() = mapOf("libnaroengine.so" to false, "libc++_shared.so" to true) })
        assertEquals(CheckStatus.FAIL, r.of("abi").status)
        assertEquals(CheckStatus.FAIL, r.of("native").status); assertTrue(r.of("native").detail.contains("libnaroengine.so"))
    }

    @Test fun javaStatesMapToPassWarningFail() {
        val r = run(object : FakeEnv() { override fun java(major: Int) = when (major) { 8 -> JavaState.INSTALLED; 17 -> JavaState.BUNDLED_NOT_UNPACKED; else -> JavaState.NOT_BUNDLED } })
        assertEquals(CheckStatus.PASS, r.of("java8").status)
        assertEquals(CheckStatus.WARNING, r.of("java17").status)
        assertEquals(CheckStatus.WARNING, r.of("java21").status) // optional slot is downloadable/importable
        assertEquals(CheckStatus.FAIL, r.of("java-selected").status) // selected version needs 21, which is missing
    }

    @Test fun selectedJavaPassesWhenReadyAndFailsWhenCorrupted() {
        val ok = run(object : FakeEnv() {
            override fun selectedJavaRequirement() = 17
            override fun java(major: Int) = if (major == 17) JavaState.INSTALLED else JavaState.NOT_BUNDLED
        })
        assertEquals(CheckStatus.PASS, ok.of("java-selected").status)

        val bad = run(object : FakeEnv() {
            override fun selectedJavaRequirement() = 17
            override fun java(major: Int) = if (major == 17) JavaState.BUNDLED_NOT_UNPACKED else JavaState.NOT_BUNDLED
        })
        assertEquals(CheckStatus.FAIL, bad.of("java-selected").status)
        assertTrue(bad.of("java-selected").detail.contains("corrupted"))
    }

    @Test fun uncheckableThingsAreSkippedNeverPassed() {
        val r = run(object : FakeEnv() {
            override fun freeStorageMb(): Long? = null; override fun selectedJavaRequirement(): Int? = null
            override fun gameDir() = GameDirState(null, false, false, null); override fun network(): Pair<Boolean, Boolean>? = null
            override fun install() = InstallReport(InstallCheck.NONE_SELECTED, null, emptyList())
        })
        listOf("storage", "java-selected", "gamedir", "network", "install").forEach { assertEquals(it, CheckStatus.SKIPPED, r.of(it).status) }
    }

    @Test fun incompleteInstallFailsAndUnverifiedIsOnlyAWarning() {
        assertEquals(CheckStatus.FAIL, run(object : FakeEnv() { override fun install() = InstallReport(InstallCheck.INCOMPLETE, "1.21.1", listOf("library missing: a.jar")) }).of("install").status)
        assertEquals(CheckStatus.WARNING, run(object : FakeEnv() { override fun install() = InstallReport(InstallCheck.NOT_CHECKED, "1.21.1", emptyList()) }).of("install").status)
    }

    @Test fun lowResourcesWarnAndReachabilityFailureIsReported() {
        val r = run(object : FakeEnv() { override fun ram() = 2000 to 500; override fun freeStorageMb(): Long? = 500; override suspend fun reachMojang(): Boolean? = false })
        assertEquals(CheckStatus.WARNING, r.of("ram").status); assertEquals(CheckStatus.FAIL, r.of("storage").status)
        assertEquals(CheckStatus.WARNING, r.of("network").status); assertTrue(r.of("network").detail.contains("NOT reachable"))
    }

    @Test fun aCheckThatThrowsBecomesSkippedWithTheError() {
        val r = run(object : FakeEnv() { override fun ram(): Pair<Int, Int> = throw IllegalStateException("boom") })
        assertEquals(CheckStatus.SKIPPED, r.of("ram").status); assertTrue(r.of("ram").detail.contains("boom"))
        assertEquals(CheckStatus.PASS, r.of("abi").status)   // the rest still ran
    }

    @Test fun invalidOfflineNameFails() {
        assertEquals(CheckStatus.FAIL, run(object : FakeEnv() { override fun profile() = ProfileState("offline", "a b", false) }).of("profile").status)
    }
}
