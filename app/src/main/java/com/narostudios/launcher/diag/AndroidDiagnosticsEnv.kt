package com.narostudios.launcher.diag

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.StatFs
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.launcher.accounts.OfflineIdentity
import com.narostudios.launcher.launcher.runtime.RuntimeStatus
import com.narostudios.launcher.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** Reads real device/installation state. All slow or database work happens once in [create], so the runner stays fast. */
class AndroidDiagnosticsEnv private constructor(
    private val c: AppContainer,
    private val context: Context,
    private val instanceId: String?, private val versionId: String?, private val javaReq: Int?,
    private val gameDir: File?, private val profile: ProfileState?, private val installReport: InstallReport, private val glPair: Pair<String, String>?,
) : DiagnosticsEnv {
    override val manufacturer: String get() = Build.MANUFACTURER
    override val model: String get() = Build.MODEL
    override val androidRelease: String get() = Build.VERSION.RELEASE
    override val sdk: Int get() = Build.VERSION.SDK_INT
    override val abis: List<String> get() = Build.SUPPORTED_ABIS.toList()

    private val am get() = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    override fun ram(): Pair<Int, Int> { val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }; return (mi.totalMem / 1_048_576).toInt() to (mi.availMem / 1_048_576).toInt() }
    override fun freeStorageMb(): Long? = try { StatFs(c.paths.gameRoot.path).availableBytes / 1_048_576 } catch (_: Exception) { null }

    override fun requiredNativeLibs(): Map<String, Boolean> {
        val dir = File(context.applicationInfo.nativeLibraryDir)
        val audit = com.narostudios.launcher.launcher.engine.NaroEngineBackend.audit(context)
        return linkedMapOf(
            "libpojavexec.so" to File(dir, "libpojavexec.so").isFile,
            "libexithook.so" to File(dir, "libexithook.so").isFile,
            "libc++_shared.so" to File(dir, "libc++_shared.so").isFile,
            "GL-to-GLES renderer (libmobileglues/libgl4es/ANGLE)" to (audit.glTranslationLib != null),
            "Android LWJGL3 JARs (1.21)" to audit.missingLwjglJars.isEmpty(),
            "Android LWJGL3 ARM64 natives" to audit.missingLwjglNatives.isEmpty(),
        )
    }

    override fun java(major: Int): JavaState = when (c.runtimeManager.exactStatus(major)) {
        is RuntimeStatus.Installed -> JavaState.INSTALLED
        is RuntimeStatus.IncompatibleArch -> JavaState.BUNDLED_NOT_UNPACKED
        is RuntimeStatus.Corrupted -> JavaState.BUNDLED_NOT_UNPACKED
        is RuntimeStatus.Unavailable -> JavaState.NOT_BUNDLED
    }

    override fun selectedJavaRequirement(): Int? = javaReq

    override fun gameDir(): GameDirState {
        val d = gameDir ?: return GameDirState(null, false, false, null)
        if (!d.exists()) return GameDirState(d.path, false, false, null)
        return try { val p = File(d, ".naro-write-test"); p.writeText("ok"); p.delete(); GameDirState(d.path, true, true, null) }
        catch (e: Exception) { GameDirState(d.path, true, false, e.message) }
    }

    override fun install(): InstallReport = installReport
    override fun gl(): Pair<String, String>? = glPair
    override fun glesDeclared(): String? = try { am.deviceConfigurationInfo.glEsVersion } catch (_: Exception) { null }

    override fun network(): Pair<Boolean, Boolean>? = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        if (caps == null) false to false
        else caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) to caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } catch (_: Exception) { null }

    override suspend fun reachMojang(): Boolean? = try {
        val client = c.http.newBuilder().callTimeout(5, TimeUnit.SECONDS).build()
        client.await(Request.Builder().url("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json").head().build()).use { it.code in 200..399 }
    } catch (_: Exception) { false }

    override fun profile(): ProfileState? = profile
    override fun microsoftConfigured(): Boolean = c.microsoftAuth.isConfigured

    companion object {
        suspend fun create(c: AppContainer): AndroidDiagnosticsEnv = withContext(Dispatchers.IO) {
            val s = c.settings.settings.first()
            val inst = c.db.instances().observeAll().first().let { l -> l.firstOrNull { it.id == s.selectedInstanceId } ?: l.firstOrNull() }
            val ver = inst?.let { c.db.versions().get(it.versionId) }
            val javaReq = ver?.let { try { c.versionInstaller.loadLocal(it.id).javaVersion?.majorVersion ?: 8 } catch (_: Exception) { ver.javaMajor } }
            val acc = c.db.accounts().observeAll().first().let { l -> l.firstOrNull { it.uuid == s.selectedAccountUuid } ?: l.firstOrNull() }
            val profile = acc?.let { ProfileState(it.type, it.name, it.type != "offline" || OfflineIdentity.isValidName(it.name)) }
            val report = if (ver == null) InstallReport(InstallCheck.NONE_SELECTED, null, emptyList())
            else {
                // Full SHA-1 verification of client jar, libraries, asset index, and asset objects on Dispatchers.IO.
                val r = c.installValidator.validate(ver.id, deep = true)
                InstallReport(if (r.state == InstallState.VERIFIED) InstallCheck.VERIFIED else InstallCheck.INCOMPLETE, ver.id, r.problems, r.deep)
            }
            val gl = GlProbe.probeAndCache(c.app)?.let { it.renderer to it.version }
            AndroidDiagnosticsEnv(c, c.app, inst?.id, ver?.id, javaReq, inst?.let { c.paths.instanceDir(it.id) }, profile, report, gl)
        }
    }
}
