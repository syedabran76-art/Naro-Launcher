package com.narostudios.launcher.launcher.engine

import android.content.Context
import android.content.Intent
import com.narostudios.launcher.core.BlockReason
import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.core.SafePath
import com.narostudios.launcher.data.db.AccountDao
import com.narostudios.launcher.data.db.InstanceDao
import com.narostudios.launcher.data.db.VersionDao
import com.narostudios.launcher.launcher.accounts.AccountRepository
import com.narostudios.launcher.launcher.runtime.JavaRuntimeManager
import com.narostudios.launcher.launcher.versions.LibrarySelector
import com.narostudios.launcher.launcher.versions.NaroJson
import com.narostudios.launcher.launcher.versions.RuleEnvironment
import com.narostudios.launcher.launcher.versions.VersionInstaller
import com.narostudios.launcher.launcher.performance.PerformanceProfiles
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
    data class Blocked(val reason: BlockReason, val message: String) : LaunchState
    data class Failed(val message: String) : LaunchState
    /** The game activity was started with a validated plan. */
    data object HandedOff : LaunchState
}

class LaunchController(
    private val context: Context,
    private val paths: LauncherPaths,
    private val instances: InstanceDao,
    private val versions: VersionDao,
    private val accountsDao: AccountDao,
    private val accounts: AccountRepository,
    private val installer: VersionInstaller,
    private val runtimes: JavaRuntimeManager,
    private val selectedAccount: suspend () -> String?,
) {
    private val _state = MutableStateFlow<LaunchState>(LaunchState.Idle)
    val state: StateFlow<LaunchState> = _state.asStateFlow()

    fun reset() { _state.value = LaunchState.Idle }

    suspend fun launch(instanceId: String) {
        try {
            _state.value = LaunchState.Preparing("Checking instance")
            val plan = prepare(instanceId)
            _state.value = LaunchState.Preparing("Checking native engine")
            when (val s = FclBackend.status(context)) {
                is BackendStatus.Missing -> { _state.value = LaunchState.Blocked(BlockReason.NO_NATIVE_BACKEND, s.reason); return }
                BackendStatus.Ready -> Unit
            }
            runtimes.ensureInstalled(plan.javaMajor) { step -> _state.value = LaunchState.Preparing(step) }
            val planFile = File(paths.instanceDir(instanceId), "naro-launch.json")
            withContext(Dispatchers.IO) { planFile.writeText(NaroJson.encodeToString(LaunchPlan.serializer(), plan)) }
            instances.touch(instanceId, System.currentTimeMillis())
            context.startActivity(Intent(context, GameActivity::class.java)
                .putExtra(GameActivity.EXTRA_PLAN, planFile.absolutePath)
                .putExtra(GameActivity.EXTRA_INSTANCE, instanceId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            _state.value = LaunchState.HandedOff
        } catch (e: NaroException.Blocked) {
            _state.value = LaunchState.Blocked(e.reason, e.message ?: "Blocked")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = LaunchState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Everything verifiable without the native backend: files on disk, runtime, account, arguments. */
    suspend fun prepare(instanceId: String): LaunchPlan = withContext(Dispatchers.IO) {
        val inst = instances.get(instanceId) ?: throw NaroException.Unsupported("Instance no longer exists")
        val installed = versions.get(inst.versionId)
            ?: throw NaroException.Blocked(BlockReason.NOT_INSTALLED, "Version ${inst.versionId} is not installed")
        val account = selectedAccount()?.let { accountsDao.get(it) }
            ?: throw NaroException.Blocked(BlockReason.NO_ACCOUNT, "Create or choose a profile first")

        _state.value = LaunchState.Preparing("Checking files")
        val merged = try { installer.loadLocal(installed.id) } catch (e: Exception) {
            throw NaroException.Blocked(BlockReason.NOT_INSTALLED, "Version files are missing; reinstall ${installed.id}")
        }
        val libs = LibrarySelector.select(merged, RuleEnvironment())
        val libFiles = libs.map { SafePath.resolve(paths.librariesDir, it.path) }
        val jar = paths.versionJar(installed.baseVersion)
        val missing = (libFiles + jar).filter { !it.isFile }
        if (missing.isNotEmpty()) throw NaroException.Blocked(BlockReason.NOT_INSTALLED,
            "${missing.size} game files are missing (e.g. ${missing.first().name}). Reinstall the version.")

        _state.value = LaunchState.Preparing("Checking Java runtime")
        val javaMajor = merged.javaVersion?.majorVersion ?: 8
        if (runtimes.status(javaMajor) is com.narostudios.launcher.launcher.runtime.RuntimeStatus.Unavailable)
            throw NaroException.Blocked(BlockReason.NO_JAVA_RUNTIME, "This game needs Java $javaMajor, which is not bundled in this build.")

        _state.value = LaunchState.Preparing("Signing in")
        val session = accounts.sessionFor(account)

        val gameDir = paths.instanceDir(instanceId).apply { mkdirs() }
        val natives = File(paths.versionDir(installed.id), "natives").apply { mkdirs() }
        val ctx = LaunchContext(
            playerName = session.name, uuid = session.uuid, accessToken = session.accessToken, userType = session.userType,
            versionName = installed.id, versionType = merged.type, gameDir = gameDir.absolutePath,
            assetsDir = paths.assetsDir.absolutePath, assetsIndexName = merged.assetIndex?.id ?: merged.assets.orEmpty(),
            nativesDir = natives.absolutePath, librariesDir = paths.librariesDir.absolutePath,
            classpath = (libFiles + jar).map { it.absolutePath },
            xmxMb = inst.ramMb, xmsMb = minOf(512, inst.ramMb),
            extraJvmArgs = PerformanceProfiles.jvmArgs(javaMajor) + inst.extraJvmArgs.split(' ').filter { it.isNotBlank() },
        )
        val plan = LaunchPlanBuilder.build(merged, ctx)
        if (plan.unresolvedVariables.isNotEmpty())
            throw NaroException.Unsupported("Unresolved launch variables: ${plan.unresolvedVariables.joinToString()}")
        plan
    }
}
