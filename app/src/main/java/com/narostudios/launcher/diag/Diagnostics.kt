package com.narostudios.launcher.diag

enum class CheckStatus { PASS, WARNING, FAIL, SKIPPED }

data class CheckResult(val id: String, val title: String, val status: CheckStatus, val detail: String)

enum class JavaState { INSTALLED, BUNDLED_NOT_UNPACKED, NOT_BUNDLED }
data class GameDirState(val path: String?, val exists: Boolean, val writable: Boolean, val error: String?)
enum class InstallCheck { NONE_SELECTED, VERIFIED, INCOMPLETE, NOT_CHECKED }
data class InstallReport(val check: InstallCheck, val versionId: String?, val problems: List<String>, val deep: Boolean = false)
data class ProfileState(val type: String, val name: String, val nameValid: Boolean)

/** Everything the diagnostics need from the device. Implemented on Android by AndroidDiagnosticsEnv; faked in tests. */
interface DiagnosticsEnv {
    val manufacturer: String; val model: String; val androidRelease: String; val sdk: Int; val abis: List<String>
    fun ram(): Pair<Int, Int>                         // total, available MB
    fun freeStorageMb(): Long?
    fun requiredNativeLibs(): Map<String, Boolean>    // name -> present in the APK's native lib dir
    fun java(major: Int): JavaState
    fun selectedJavaRequirement(): Int?               // from the selected instance's version JSON; null when nothing selected
    fun gameDir(): GameDirState
    fun install(): InstallReport
    fun gl(): Pair<String, String>?                   // renderer, version via a real EGL context; null when it could not be probed
    fun glesDeclared(): String?
    fun network(): Pair<Boolean, Boolean>?            // connected, validated; null when it cannot be determined
    suspend fun reachMojang(): Boolean?               // null = test not performed
    fun profile(): ProfileState?
    fun microsoftConfigured(): Boolean
}

/**
 * Produces one result per check. A check that cannot be performed is SKIPPED (never PASS); a check that is merely
 * informative is PASS only if the underlying value was actually read.
 */
object DiagnosticsRunner {
    suspend fun run(env: DiagnosticsEnv): List<CheckResult> {
        val out = ArrayList<CheckResult>()
        fun add(id: String, title: String, s: CheckStatus, d: String) { out += CheckResult(id, title, s, d) }
        suspend fun guarded(id: String, title: String, block: suspend () -> Unit) {
            try { block() } catch (t: Throwable) { add(id, title, CheckStatus.SKIPPED, "Skipped: the check itself failed (${t.javaClass.simpleName}: ${t.message})") }
        }

        guarded("device", "Device") {
            add("device", "Device", CheckStatus.PASS, "${env.manufacturer} ${env.model}, Android ${env.androidRelease} (SDK ${env.sdk})")
        }
        guarded("abi", "CPU architecture") {
            val arm64 = "arm64-v8a" in env.abis
            add("abi", "CPU architecture", if (arm64) CheckStatus.PASS else CheckStatus.FAIL,
                if (arm64) "arm64-v8a supported (ABIs: ${env.abis.joinToString()})" else "arm64-v8a is not supported (ABIs: ${env.abis.joinToString()}). The bundled engine and Java runtimes are arm64-only.")
        }
        guarded("ram", "Memory") {
            val (total, avail) = env.ram()
            val s = when { total < 3000 -> CheckStatus.WARNING; avail < 800 -> CheckStatus.WARNING; else -> CheckStatus.PASS }
            add("ram", "Memory", s, "$total MB total, $avail MB available" + when {
                total < 3000 -> ". Under 3 GB total: Minecraft 1.17+ may be unstable; keep the heap at or below 1 GB."
                avail < 800 -> ". Little memory is free right now; close other apps before launching."
                else -> "" })
        }
        guarded("storage", "Storage") {
            val free = env.freeStorageMb()
            if (free == null) add("storage", "Storage", CheckStatus.SKIPPED, "Skipped: free space could not be read")
            else add("storage", "Storage", when { free < 1024 -> CheckStatus.FAIL; free < 4096 -> CheckStatus.WARNING; else -> CheckStatus.PASS },
                "$free MB free" + when { free < 1024 -> ". Too little for game files." ; free < 4096 -> ". Low; a full install needs ~1 GB plus worlds." ; else -> "" })
        }
        guarded("native", "Native engine libraries") {
            val libs = env.requiredNativeLibs()
            val missing = libs.filterValues { !it }.keys
            add("native", "Native engine libraries", if (missing.isEmpty()) CheckStatus.PASS else CheckStatus.FAIL,
                if (missing.isEmpty()) "All present: ${libs.keys.joinToString()}" else "Missing from this build: ${missing.joinToString()}. The game cannot start.")
        }
        guarded("java", "Java runtimes") {
            for (m in listOf(8, 17, 21)) {
                val st = env.java(m)
                add(
                    "java$m",
                    "Java $m",
                    when (st) {
                        JavaState.INSTALLED -> CheckStatus.PASS
                        JavaState.BUNDLED_NOT_UNPACKED -> CheckStatus.WARNING
                        JavaState.NOT_BUNDLED -> CheckStatus.WARNING
                    },
                    when (st) {
                        JavaState.INSTALLED -> "Verified Android ARM64 runtime installed and ready"
                        JavaState.BUNDLED_NOT_UNPACKED -> "Needs repair/reinstall (corrupted or incompatible architecture)"
                        JavaState.NOT_BUNDLED -> "Not installed — download or import Android ARM64 JRE in Tune > Java runtimes"
                    },
                )
            }
            val req = env.selectedJavaRequirement()
            if (req == null) add("java-selected", "Selected Java runtime", CheckStatus.SKIPPED, "Skipped: no instance/version is selected")
            else {
                val chosen = listOf(8, 17, 21).firstOrNull { it >= req } ?: req
                val st = env.java(chosen)
                add(
                    "java-selected",
                    "Selected Java runtime",
                    when (st) {
                        JavaState.INSTALLED -> CheckStatus.PASS
                        JavaState.BUNDLED_NOT_UNPACKED -> CheckStatus.FAIL
                        JavaState.NOT_BUNDLED -> CheckStatus.FAIL
                    },
                    "The selected version needs Java $req: " + when (st) {
                        JavaState.INSTALLED -> "verified ARM64 runtime ready (Java $chosen)"
                        JavaState.BUNDLED_NOT_UNPACKED -> "Java $chosen runtime is corrupted or incompatible architecture"
                        JavaState.NOT_BUNDLED -> "install Java $chosen in Tune > Java runtimes (ARM64)"
                    },
                )
            }
        }
        guarded("gamedir", "Game directory") {
            val g = env.gameDir()
            when {
                g.path == null -> add("gamedir", "Game directory", CheckStatus.SKIPPED, "Skipped: no instance is selected")
                !g.exists -> add("gamedir", "Game directory", CheckStatus.WARNING, "${g.path} does not exist yet; it is created at launch")
                !g.writable -> add("gamedir", "Game directory", CheckStatus.FAIL, "${g.path} is not writable (${g.error ?: "unknown error"})")
                else -> add("gamedir", "Game directory", CheckStatus.PASS, "${g.path} exists and is writable")
            }
        }
        guarded("install", "Minecraft files") {
            val r = env.install()
            when (r.check) {
                InstallCheck.NONE_SELECTED -> add("install", "Minecraft files", CheckStatus.SKIPPED, "Skipped: no version is installed or selected")
                InstallCheck.VERIFIED -> add("install", "Minecraft files", CheckStatus.PASS, "${r.versionId}: all required files are present and passed ${if (r.deep) "size and SHA-1" else "size (not SHA-1)"} verification")
                InstallCheck.INCOMPLETE -> add("install", "Minecraft files", CheckStatus.FAIL, "${r.versionId}: ${r.problems.size} problem(s), e.g. ${r.problems.take(3).joinToString("; ")}. Use Repair in Versions.")
                InstallCheck.NOT_CHECKED -> add("install", "Minecraft files", CheckStatus.WARNING, "${r.versionId}: files have not been verified yet. Run Verify in Versions.")
            }
        }
        guarded("gl", "Graphics") {
            val gl = env.gl()
            val declared = env.glesDeclared()
            if (gl == null) add("gl", "Graphics", CheckStatus.WARNING, "Could not create an OpenGL ES context to read renderer details (declared GLES version: ${declared ?: "unknown"}).")
            else add("gl", "Graphics", CheckStatus.PASS, "Renderer: ${gl.first}; ${gl.second}; declared GLES ${declared ?: "unknown"}")
        }
        guarded("network", "Network") {
            val n = env.network()
            if (n == null) add("network", "Network", CheckStatus.SKIPPED, "Skipped: connectivity could not be determined")
            else if (!n.first) add("network", "Network", CheckStatus.WARNING, "No active network. Offline play works once files are installed; downloads and mods need a connection.")
            else {
                val reach = env.reachMojang()
                add("network", "Network", when { reach == true -> CheckStatus.PASS; reach == false -> CheckStatus.WARNING; else -> CheckStatus.WARNING },
                    "Connected${if (n.second) " (validated)" else " (not validated by Android)"}; Mojang version server " +
                        when (reach) { true -> "reachable"; false -> "NOT reachable"; null -> "reachability test not performed" })
            }
        }
        guarded("profile", "Player profile") {
            val p = env.profile()
            if (p == null) add("profile", "Player profile", CheckStatus.WARNING, "No profile selected. Create one under Style > Profiles.")
            else add("profile", "Player profile", if (p.nameValid) CheckStatus.PASS else CheckStatus.FAIL,
                "${p.type} profile '${p.name}'" + if (p.nameValid) "" else ": invalid player name (3-16 letters, digits, underscores)")
        }
        guarded("msa", "Microsoft sign-in") {
            add("msa", "Microsoft sign-in", if (env.microsoftConfigured()) CheckStatus.PASS else CheckStatus.WARNING,
                if (env.microsoftConfigured()) "A client ID is configured in this build" else "Unavailable: no Entra client ID (NARO_MS_CLIENT_ID) was configured in this build")
        }
        return out
    }
}
