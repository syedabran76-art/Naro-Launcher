package com.narostudios.launcher.launcher.engine

import android.content.Context
import android.content.Intent
import com.narostudios.launcher.core.BlockReason
import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.core.JvmArgs
import com.narostudios.launcher.core.SafePath
import com.narostudios.launcher.data.db.AccountDao
import com.narostudios.launcher.data.db.AccountEntity
import com.narostudios.launcher.data.db.InstalledVersionEntity
import com.narostudios.launcher.data.db.InstanceDao
import com.narostudios.launcher.data.db.InstanceEntity
import com.narostudios.launcher.data.db.VersionDao
import com.narostudios.launcher.diag.CrashReporter
import com.narostudios.launcher.diag.NaroLog
import com.narostudios.launcher.diag.SessionMeta
import com.narostudios.launcher.diag.SessionStatus
import com.narostudios.launcher.diag.SessionStore
import com.narostudios.launcher.diag.Stage
import com.narostudios.launcher.diag.StageStatus
import com.narostudios.launcher.launcher.accounts.AccountRepository
import com.narostudios.launcher.data.settings.SettingsStore
import com.narostudios.launcher.launcher.performance.DeviceProfile
import kotlinx.coroutines.flow.first
import com.narostudios.launcher.launcher.performance.PerformanceProfiles
import com.narostudios.launcher.launcher.runtime.JavaRuntimeManager
import com.narostudios.launcher.launcher.runtime.RuntimeStatus
import com.narostudios.launcher.launcher.versions.LibrarySelector
import com.narostudios.launcher.launcher.versions.NaroJson
import com.narostudios.launcher.launcher.versions.RuleEnvironment
import com.narostudios.launcher.launcher.versions.VersionInstaller
import com.narostudios.launcher.launcher.versions.VersionJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

sealed interface LaunchState {
    data object Idle : LaunchState
    data class Preparing(val step: String) : LaunchState
    /** An external prerequisite is missing. Not an app bug and not a success. */
    data class Blocked(val reason: BlockReason, val message: String, val sessionId: String? = null) : LaunchState
    data class Failed(val message: String, val sessionId: String? = null) : LaunchState
    /** The game activity was started with a validated plan; the game process reports further stages itself. */
    data class HandedOff(val sessionId: String) : LaunchState
}

/**
 * Prepares and starts a launch. Every step is a recorded [Stage] with real start/complete/fail events, written to the
 * session log, so a failed or stuck launch can be inspected afterwards (see the Logs screen).
 */
class LaunchController(
    private val context: Context,
    private val paths: LauncherPaths,
    private val instances: InstanceDao,
    private val versions: VersionDao,
    private val accountsDao: AccountDao,
    private val accounts: AccountRepository,
    private val installer: VersionInstaller,
    private val runtimes: JavaRuntimeManager,
    private val sessions: SessionStore,
    private val reporter: CrashReporter,
    private val settings: SettingsStore,
    private val device: DeviceProfile,
    private val selectedAccount: suspend () -> String?,
) {
    private val _state = MutableStateFlow<LaunchState>(LaunchState.Idle)
    val state: StateFlow<LaunchState> = _state.asStateFlow()

    fun reset() { _state.value = LaunchState.Idle }

    private suspend fun <T> stage(sid: String, st: Stage, block: suspend () -> T): T {
        sessions.appendStage(sid, st, StageStatus.STARTED)
        _state.value = LaunchState.Preparing(st.label)
        try {
            val r = block()
            sessions.appendStage(sid, st, StageStatus.COMPLETED)
            return r
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            sessions.appendStage(sid, st, StageStatus.FAILED, e.message ?: e.javaClass.simpleName)
            NaroLog.e("Launch", "Stage '${st.label}' failed", e)
            throw e
        }
    }

    suspend fun launch(instanceId: String): Unit = withContext(Dispatchers.IO) {
        var sid: String? = null
        try {
            _state.value = LaunchState.Preparing("Checking instance")
            val inst = instances.get(instanceId) ?: throw NaroException.Unsupported("Instance no longer exists")
            val installed = versions.get(inst.versionId)
                ?: throw NaroException.Blocked(BlockReason.NOT_INSTALLED, "Version ${inst.versionId} is not installed")
            val account = selectedAccount()?.let { accountsDao.get(it) }
                ?: throw NaroException.Blocked(BlockReason.NO_ACCOUNT, "Create or choose a profile first")

            val appVersion = try { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?" } catch (_: Exception) { "?" }
            val meta = sessions.create { id ->
                SessionMeta(id, System.currentTimeMillis(), inst.id, inst.name, installed.id, installed.baseVersion, installed.loader,
                    installed.loaderVersion, account.type, account.name, installed.javaMajor, appVersion)
            }
            sid = meta.id
            NaroLog.attachSession(sessions.sessionLog(meta.id))
            NaroLog.i("Launch", "Launch attempt ${meta.id}: instance='${inst.name}' minecraft=${installed.baseVersion} profile-id=${installed.id} " +
                "loader=${installed.loader}${installed.loaderVersion?.let { " $it" } ?: ""} account=${account.type}('${account.name}') " +
                "java-required=${installed.javaMajor} heap=${inst.ramMb}MB launcher=$appVersion")

            val (plan, planFile) = buildPlan(meta.id, inst, installed, account)
            instances.touch(instanceId, System.currentTimeMillis())
            NaroLog.i("Launch", "Handing off to the game process (main class ${plan.mainClass}, ${plan.classpath.size} classpath entries, ${plan.gameArgs.size} game args)")
            context.startActivity(Intent(context, GameActivity::class.java)
                .putExtra(GameActivity.EXTRA_PLAN, planFile.absolutePath)
                .putExtra(GameActivity.EXTRA_INSTANCE, instanceId)
                .putExtra(GameActivity.EXTRA_SESSION, meta.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            _state.value = LaunchState.HandedOff(meta.id)
        } catch (e: NaroException.Blocked) {
            fail(sid, e) { LaunchState.Blocked(e.reason, e.message ?: "Blocked", sid) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(sid, e) { LaunchState.Failed(e.message ?: e.javaClass.simpleName, sid) }
        }
        Unit
    }

    private fun fail(sid: String?, e: Exception, state: () -> LaunchState) {
        NaroLog.e("Launch", "Launch failed before the game process started: ${e.message}", e)
        if (sid != null) reporter.finalize(sid, SessionStatus.FAILED, null, e.message ?: e.javaClass.simpleName, e, null)
        _state.value = state()
    }

    /** Everything verifiable before the game process exists. Each phase is its own recorded stage. */
    private suspend fun buildPlan(sid: String, inst: InstanceEntity, installed: InstalledVersionEntity, account: AccountEntity): Pair<LaunchPlan, File> {
        val gameDir = stage(sid, Stage.PREPARE_DIR) {
            val dir = paths.instanceDir(inst.id).apply { mkdirs() }
            val probe = File(dir, ".naro-write-test")
            try { probe.writeText("ok"); probe.delete() } catch (e: Exception) { throw java.io.IOException("Game directory is not writable: $dir (${e.message})", e) }
            val free = dir.usableSpace
            NaroLog.i("Launch", "Game directory $dir is writable; ${free / 1_048_576} MB free")
            if (free < 200L * 1_048_576) throw java.io.IOException("Only ${free / 1_048_576} MB of storage is free; at least 200 MB is needed")
            File(paths.versionDir(installed.id), "natives").mkdirs()
            dir
        }

        val javaMajor = stage(sid, Stage.CHECK_JAVA) {
            val merged0 = try { installer.loadLocal(installed.id) } catch (e: Exception) {
                throw NaroException.Blocked(BlockReason.NOT_INSTALLED, "Version files are missing; reinstall ${installed.id}")
            }
            val fromMeta = merged0.javaVersion?.majorVersion ?: 8
            val appSettings = settings.settings.first()
            val required = when {
                !appSettings.autoSelectRuntime && appSettings.preferredJavaMajor in setOf(8, 17, 21) -> {
                    val pref = appSettings.preferredJavaMajor
                    when {
                        pref < fromMeta -> {
                            NaroLog.w("Launch", "Preferred Java $pref is below version requirement $fromMeta; using $fromMeta")
                            fromMeta
                        }
                        // Only exact known majors; do not assume arbitrary higher majors are safe on mobile.
                        pref !in setOf(8, 17, 21) -> fromMeta
                        else -> pref
                    }
                }
                else -> fromMeta
            }
            NaroLog.i("Launch", "Version JSON requires Java $fromMeta (component ${merged0.javaVersion?.component ?: "n/a"}); selected $required")
            when (val s = runtimes.status(required)) {
                is RuntimeStatus.Unavailable -> throw NaroException.Blocked(BlockReason.NO_JAVA_RUNTIME,
                    "This game needs Java $required, which is not bundled in this build (bundled: ${runtimes.bundled.joinToString()}).")
                is RuntimeStatus.NeedsUnpack -> NaroLog.i("Launch", "Java ${s.major} is bundled but not unpacked; unpacking now")
                is RuntimeStatus.Installed -> NaroLog.i("Launch", "Java ${s.major} already unpacked at ${s.dir}")
            }
            val home = runtimes.ensureInstalled(required) { step -> NaroLog.i("Runtime", step); _state.value = LaunchState.Preparing(step) }
            NaroLog.i("Launch", "Java runtime ready: $home (version file: ${File(home, "version").takeIf { it.isFile }?.readText()?.trim() ?: "n/a"})")
            required
        }

        val merged: VersionJson = stage(sid, Stage.CHECK_FILES) {
            val m = installer.loadLocal(installed.id)
            val jar = paths.versionJar(installed.baseVersion)
            val libFiles = LibrarySelector.select(m, RuleEnvironment()).map { SafePath.resolve(paths.librariesDir, it.path) }
            val missing = (libFiles + jar).filter { !it.isFile || it.length() == 0L }
            NaroLog.i("Launch", "Checked client jar and ${libFiles.size} libraries: ${missing.size} missing")
            if (missing.isNotEmpty()) {
                missing.take(10).forEach { NaroLog.e("Launch", "Missing or empty: $it") }
                throw NaroException.Blocked(BlockReason.NOT_INSTALLED, "${missing.size} game files are missing (e.g. ${missing.first().name}). Repair the installation from the Versions tab.")
            }
            m
        }

        val (plan, libCount) = stage(sid, Stage.RESOLVE_LIBS) {
            NaroLog.i("Auth", "Profile type: ${account.type}; name '${account.name}'")
            val session = accounts.sessionFor(account)
            NaroLog.i("Auth", "Session ready: userType=${session.userType}, uuid=${session.uuid}, token ${if (session.accessToken == "0") "placeholder (offline)" else "present (not logged)"}")
            val libs = LibrarySelector.select(merged, RuleEnvironment())
            val jar = paths.versionJar(installed.baseVersion)
            val classpath = libs.map { SafePath.resolve(paths.librariesDir, it.path).absolutePath } + jar.absolutePath
            val natives = File(paths.versionDir(installed.id), "natives")
            val appSettings = settings.settings.first()
            val ram = when {
                inst.ramMb > 0 -> inst.ramMb
                appSettings.globalRamMb > 0 -> appSettings.globalRamMb
                else -> PerformanceProfiles.recommendedRamMb(device)
            }
            val globalParsed = JvmArgs.parseDetailed(appSettings.extraJvmArgs)
            val instParsed = JvmArgs.parseDetailed(inst.extraJvmArgs)
            globalParsed.error?.let { throw NaroException.Unsupported("Invalid global JVM args: $it") }
            instParsed.error?.let { throw NaroException.Unsupported("Invalid instance JVM args: $it") }
            val globalJvm = globalParsed.args
            val instJvm = instParsed.args
            JvmArgs.validate(globalJvm + instJvm)?.let { throw NaroException.Unsupported("Invalid JVM args: $it") }
            val resW = appSettings.gameResolutionWidth.takeIf { it > 0 }
            val resH = appSettings.gameResolutionHeight.takeIf { it > 0 }
            val ctx = LaunchContext(
                playerName = session.name, uuid = session.uuid, accessToken = session.accessToken, userType = session.userType,
                versionName = installed.id, versionType = merged.type, gameDir = gameDir.absolutePath,
                assetsDir = paths.assetsDir.absolutePath, assetsIndexName = merged.assetIndex?.id ?: merged.assets.orEmpty(),
                nativesDir = natives.absolutePath, librariesDir = paths.librariesDir.absolutePath, classpath = classpath,
                xmxMb = ram, xmsMb = minOf(512, ram),
                extraJvmArgs = PerformanceProfiles.jvmArgs(javaMajor) + globalJvm + instJvm,
                width = resW, height = resH,
            )
            val built = LaunchPlanBuilder.build(merged, ctx)
            // Use the runtime major actually selected/unpacked, not only the version metadata default.
            val p = if (built.javaMajor == javaMajor) built else built.copy(javaMajor = javaMajor)
            if (p.unresolvedVariables.isNotEmpty()) throw NaroException.Unsupported("Unresolved launch variables: ${p.unresolvedVariables.joinToString()}")
            NaroLog.i("Launch", "Resolved ${libs.size} libraries; main class ${p.mainClass}; Java $javaMajor; assets index '${ctx.assetsIndexName}'")
            p to libs.size
        }

        val planFile = stage(sid, Stage.PREPARE_NATIVES) {
            when (val s = FclBackend.status(context)) {
                is BackendStatus.Missing -> throw NaroException.Blocked(BlockReason.NO_NATIVE_BACKEND, s.reason)
                BackendStatus.Ready -> NaroLog.i("Launch", "Native engine libraries present in ${context.applicationInfo.nativeLibraryDir}")
            }
            val f = File(paths.instanceDir(inst.id), "naro-launch.json")
            f.writeText(NaroJson.encodeToString(LaunchPlan.serializer(), plan))
            f
        }
        NaroLog.d("Launch", "Plan written to $planFile (libraries=$libCount)")
        return plan to planFile
    }
}
