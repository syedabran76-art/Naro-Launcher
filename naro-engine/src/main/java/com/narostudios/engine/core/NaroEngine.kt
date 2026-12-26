package com.narostudios.engine.core

import android.content.Context
import android.view.Surface
import com.narostudios.engine.assets.AssetManager
import com.narostudios.engine.authentication.DeviceCodePrompt
import com.narostudios.engine.authentication.MicrosoftAuthService
import com.narostudios.engine.authentication.TokenStorage
import com.narostudios.engine.configuration.EngineConfig
import com.narostudios.engine.configuration.GameLaunchConfig
import com.narostudios.engine.downloader.ParallelDownloader
import com.narostudios.engine.input.ControlLayoutStore
import com.narostudios.engine.launch.LaunchListener
import com.narostudios.engine.launch.LaunchPipeline
import com.narostudios.engine.launch.LaunchPipelineStep
import com.narostudios.engine.launch.LaunchPlan
import com.narostudios.engine.logging.EngineLogEntry
import com.narostudios.engine.logging.EngineLogger
import com.narostudios.engine.mods.InstalledModArtifact
import com.narostudios.engine.mods.ModrinthProjectHit
import com.narostudios.engine.mods.ModrinthService
import com.narostudios.engine.natives.LwjglImportResult
import com.narostudios.engine.natives.NativeAuditReport
import com.narostudios.engine.natives.NativeLibraryManager
import com.narostudios.engine.profiles.GameAuthSession
import com.narostudios.engine.profiles.PlayerProfile
import com.narostudios.engine.profiles.ProfileManager
import com.narostudios.engine.rendering.GlesCapabilities
import com.narostudios.engine.rendering.GlesCapabilityProbe
import com.narostudios.engine.rendering.RendererBackend
import com.narostudios.engine.rendering.RendererManager
import com.narostudios.engine.rendering.RendererStatus
import com.narostudios.engine.runtime.JavaRuntimeManager
import com.narostudios.engine.runtime.JavaRuntimeStatus
import com.narostudios.engine.storage.EnginePaths
import com.narostudios.engine.versions.InstalledVersionMeta
import com.narostudios.engine.versions.ManifestResult
import com.narostudios.engine.versions.ModLoader
import com.narostudios.engine.versions.VersionManager
import okhttp3.OkHttpClient
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit

data class EngineInstallationStatus(
    val installedJavaMajors: List<Int>,
    val nativeAudit: NativeAuditReport,
    val glesCapabilities: GlesCapabilities?,
)

/**
 * Primary public API for NARO ENGINE.
 * Developed by NARO STUDIOS — A product of NARO STUDIOS.
 */
class NaroEngine(
    private val context: Context,
    private val config: EngineConfig,
    tokenStorage: TokenStorage,
    profileStore: com.narostudios.engine.profiles.ProfileStore? = null,
    rootDir: File = context.filesDir,
    cacheDir: File = context.cacheDir,
) {
    val paths = EnginePaths(rootDir, cacheDir)
    val logger = EngineLogger(File(paths.logsDir, "naro-engine.log"))
    val http: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 8; maxRequests = 64 })
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", config.userAgent).build())
        }
        .build()

    val downloader = ParallelDownloader(http)
    val assets = AssetManager(paths, downloader)
    val versions = VersionManager(http, paths, downloader, assets, config.maxConcurrentDownloads)
    val runtimes = JavaRuntimeManager(paths, downloader)
    val natives = NativeLibraryManager(context, paths)
    val lwjgl = com.narostudios.engine.natives.LwjglManager(
        paths = paths,
        downloader = downloader,
        appNativeDir = context.applicationInfo?.nativeLibraryDir?.let(::File),
    )
    val renderers = RendererManager(paths, downloader)
    val auth = MicrosoftAuthService(http, config.microsoftClientId, tokenStorage)
    val profiles = ProfileManager(profileStore ?: com.narostudios.engine.profiles.JsonProfileStore(paths), auth)
    val modrinth = ModrinthService(http, downloader)
    val controls = ControlLayoutStore(paths)
    val launchPipeline = LaunchPipeline(context, paths, versions, runtimes, assets, natives, renderers, logger)

    private var initialized = false

    fun initialize(): EngineInstallationStatus {
        paths.ensureBaseDirs()
        initialized = true
        logger.i("Engine", "${EngineBrand.NAME} ${EngineBrand.VERSION} (${EngineBrand.ATTRIBUTION}) initialized")
        return getInstallationStatus()
    }

    suspend fun getMinecraftVersions(): ManifestResult = versions.fetchManifest()

    suspend fun installMinecraftVersion(
        versionId: String,
        loader: ModLoader = ModLoader.VANILLA,
        loaderVersion: String? = null,
        onProgress: suspend (EngineProgress) -> Unit = {},
    ): InstalledVersionMeta = when (loader) {
        ModLoader.VANILLA -> versions.installVanilla(versionId, onProgress)
        else -> {
            val lv = loaderVersion ?: throw EngineException.Unsupported("Loader version is required for ${loader.displayName}")
            versions.installLoader(loader, versionId, lv, onProgress)
        }
    }

    suspend fun downloadJavaRuntime(
        major: Int,
        onProgress: suspend (EngineProgress) -> Unit = {},
    ): JavaRuntimeStatus.Ready = runtimes.downloadAndInstall(major, onProgress)

    suspend fun installJavaRuntime(
        major: Int,
        archiveStream: InputStream,
        isZip: Boolean? = null,
        onProgress: (String) -> Unit = {},
    ): JavaRuntimeStatus.Ready = runtimes.installFromArchive(major, archiveStream, isZip, onProgress = onProgress)

    fun removeJavaRuntime(major: Int): Boolean = runtimes.remove(major)

    fun listAllRenderers() = renderers.listAllRenderers(context, natives.appNativeDir())

    suspend fun downloadRenderer(
        backend: RendererBackend,
        onProgress: suspend (EngineProgress) -> Unit = {},
    ): RendererStatus.Ready = renderers.downloadAndInstall(backend, onProgress)

    suspend fun importRenderer(
        backend: RendererBackend,
        stream: InputStream,
    ): RendererStatus.Ready = renderers.importLibrary(backend, stream)

    suspend fun importAnyRenderer(
        stream: InputStream,
        fileNameHint: String? = null,
        displayNameHint: String? = null,
    ): com.narostudios.engine.rendering.CustomRendererManifest =
        renderers.importAnyRenderer(stream, fileNameHint, displayNameHint)

    fun removeRenderer(backend: RendererBackend): Boolean = renderers.remove(backend)

    fun removeImportedRenderer(id: String): Boolean = renderers.removeImportedPlugin(id)

    suspend fun downloadLwjgl3(
        onProgress: suspend (EngineProgress) -> Unit = {},
    ): com.narostudios.engine.natives.LwjglBundleStatus.Ready = lwjgl.downloadAndInstall(onProgress)

    fun importLwjglBundle(stream: InputStream): LwjglImportResult = natives.importLwjglBundle(stream)

    fun removeLwjglBundle(): Boolean = natives.removeLwjglBundle()

    suspend fun beginMicrosoftAuth(): DeviceCodePrompt = auth.requestDeviceCode()

    suspend fun completeMicrosoftAuth(prompt: DeviceCodePrompt): PlayerProfile {
        val tokens = auth.pollForTokens(prompt)
        val mc = auth.authenticateMinecraft(tokens)
        return profiles.upsertMicrosoft(mc.uuid, mc.username)
    }

    suspend fun createOfflineProfile(username: String): PlayerProfile = profiles.createOffline(username)

    suspend fun searchMods(query: String, mcVersion: String, loader: String?): List<ModrinthProjectHit> =
        modrinth.search(query, mcVersion, loader)

    suspend fun downloadMod(
        projectId: String,
        mcVersion: String,
        loader: String,
        modsDir: File,
        alreadyInstalled: Set<String> = emptySet(),
    ): List<InstalledModArtifact> = modrinth.installWithDependencies(projectId, mcVersion, loader, modsDir, alreadyInstalled)

    fun prepareLaunch(
        launchConfig: GameLaunchConfig,
        session: GameAuthSession,
        onStep: (LaunchPipelineStep) -> Unit = {},
    ): LaunchPlan = launchPipeline.prepareLaunchPlan(launchConfig, session, onStep)

    fun startGame(
        surface: Surface,
        widthPx: Int,
        heightPx: Int,
        gameDir: File,
        logFile: File,
        plan: LaunchPlan,
        listener: LaunchListener,
    ) = launchPipeline.startInGameProcess(surface, widthPx, heightPx, gameDir, logFile, plan, listener)

    fun stopGame() {
        launchPipeline.detachSurface()
    }

    fun getLogs(): List<EngineLogEntry> = logger.snapshot()

    fun getInstallationStatus(): EngineInstallationStatus = EngineInstallationStatus(
        installedJavaMajors = runtimes.installedMajors(),
        nativeAudit = natives.audit(config.defaultRenderer),
        glesCapabilities = try { GlesCapabilityProbe.probe() } catch (_: Throwable) { null },
    )
}
