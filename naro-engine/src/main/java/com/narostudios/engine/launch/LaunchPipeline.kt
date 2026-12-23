package com.narostudios.engine.launch

import android.content.Context
import android.os.Build
import android.view.Surface
import com.narostudios.engine.assets.AssetManager
import com.narostudios.engine.configuration.GameLaunchConfig
import com.narostudios.engine.core.EngineBlockReason
import com.narostudios.engine.core.EngineException
import com.narostudios.engine.core.SafePath
import com.narostudios.engine.libraries.LibraryResolver
import com.narostudios.engine.logging.EngineLogger
import com.narostudios.engine.natives.NativeLibraryManager
import com.narostudios.engine.profiles.GameAuthSession
import com.narostudios.engine.rendering.RendererBackend
import com.narostudios.engine.runtime.JavaRuntimeManager
import com.narostudios.engine.storage.EnginePaths
import com.narostudios.engine.versions.RuleEnvironment
import com.narostudios.engine.versions.VersionManager
import java.io.File

enum class LaunchPipelineStep(val label: String) {
    VALIDATE_INSTALL("Validating Minecraft installation"),
    VALIDATE_JAVA("Validating Java runtime"),
    RESOLVE_LIBRARIES("Resolving required libraries"),
    VERIFY_ASSETS("Verifying downloaded assets"),
    PREPARE_NATIVES("Preparing native libraries"),
    BUILD_CLASSPATH("Constructing classpath"),
    GENERATE_JVM_ARGS("Generating JVM arguments"),
    GENERATE_GAME_ARGS("Generating game arguments"),
    CONFIGURE_ENV("Configuring environment variables"),
    START_PROCESS("Starting JVM process"),
    MONITOR_PROCESS("Monitoring game process"),
    CAPTURE_LOGS("Capturing logs and crashes"),
}

interface LaunchListener {
    fun onStep(step: LaunchPipelineStep) {}
    fun onCursorModeChanged(grabbed: Boolean) {}
    fun onExit(code: Int, reason: String?)
}

/**
 * Executes the 12-step NARO ENGINE launch pipeline.
 * Never fakes a launch: if the native bridge, ARM64 JRE, GL translation layer, or Android LWJGL3
 * is missing, fails with an explicit [EngineException.Blocked] reason.
 */
class LaunchPipeline(
    private val context: Context,
    private val paths: EnginePaths,
    private val versions: VersionManager,
    private val runtimes: JavaRuntimeManager,
    private val assets: AssetManager,
    private val natives: NativeLibraryManager,
    private val logger: EngineLogger,
) {
    private var bridge: NativeBridge? = null
    @Volatile var isRunning: Boolean = false
        private set

    fun prepareLaunchPlan(
        config: GameLaunchConfig,
        session: GameAuthSession,
        onStep: (LaunchPipelineStep) -> Unit = {},
    ): LaunchPlan {
        // 1. Validate Minecraft installation
        onStep(LaunchPipelineStep.VALIDATE_INSTALL)
        val versionJson = versions.loadLocal(config.versionId)
        val baseId = versions.baseOf(config.versionId)
        val clientJar = paths.versionJar(baseId)
        if (!clientJar.isFile || clientJar.length() == 0L) {
            throw EngineException.Blocked(
                EngineBlockReason.NOT_INSTALLED,
                "Client JAR missing for ${config.versionId} ($baseId). Reinstall or repair this version.",
            )
        }
        val gameDir = paths.instanceDir(config.instanceId).apply { mkdirs() }

        // 2. Validate Java runtime compatibility
        onStep(LaunchPipelineStep.VALIDATE_JAVA)
        val requiredJava = versionJson.javaVersion?.majorVersion ?: 8
        runtimes.requireReady(requiredJava)

        // 3. Resolve required libraries
        onStep(LaunchPipelineStep.RESOLVE_LIBRARIES)
        val libs = LibraryResolver.select(versionJson, RuleEnvironment())
        val missingLibs = libs.filter {
            val f = SafePath.resolve(paths.librariesDir, it.path)
            !f.isFile || f.length() == 0L
        }
        if (missingLibs.isNotEmpty()) {
            throw EngineException.Blocked(
                EngineBlockReason.NOT_INSTALLED,
                "${missingLibs.size} required libraries are missing (e.g. ${missingLibs.first().name}).",
            )
        }

        // 4. Verify downloaded assets
        onStep(LaunchPipelineStep.VERIFY_ASSETS)
        val assetsIndexId = versionJson.assetIndex?.id ?: versionJson.assets.orEmpty()
        if (assetsIndexId.isNotEmpty()) {
            val assetProblems = assets.verifyAssets(assetsIndexId, verifySha1 = false)
            if (assetProblems.isNotEmpty()) {
                throw EngineException.Blocked(
                    EngineBlockReason.NOT_INSTALLED,
                    "${assetProblems.size} asset files failed verification (first: ${assetProblems.first()}).",
                )
            }
        }

        // 5. Prepare native libraries (strict Android ARM64 check)
        onStep(LaunchPipelineStep.PREPARE_NATIVES)
        val nativeAudit = natives.audit()
        if (!nativeAudit.engineBridgePresent) {
            throw EngineException.Blocked(
                EngineBlockReason.MISSING_NATIVE_BRIDGE,
                "NARO ENGINE native bridge (libnaroengine.so) is not packaged in this APK.",
            )
        }
        if (nativeAudit.glTranslationLib == null) {
            throw EngineException.Blocked(
                EngineBlockReason.MISSING_GL_TRANSLATION,
                "No Android ARM64 OpenGL-to-GLES translation library (e.g. libgl4es.so / libGLESv2_angle.so) is installed in ${paths.nativesDir.absolutePath}.",
            )
        }
        if (nativeAudit.lwjglAndroidJars.isEmpty()) {
            throw EngineException.Blocked(
                EngineBlockReason.MISSING_LWJGL_ANDROID,
                "Android-adapted LWJGL3 JARs are not installed in ${paths.lwjglDir.absolutePath}. Vanilla desktop LWJGL cannot run on Android.",
            )
        }

        // 6. Construct classpath
        onStep(LaunchPipelineStep.BUILD_CLASSPATH)
        val classpath = LibraryResolver.buildClasspath(paths.librariesDir, libs, clientJar)

        // 7 & 8. Generate JVM and game arguments
        onStep(LaunchPipelineStep.GENERATE_JVM_ARGS)
        onStep(LaunchPipelineStep.GENERATE_GAME_ARGS)
        val ctx = LaunchContext(
            playerName = session.name,
            uuid = session.uuid,
            accessToken = session.accessToken,
            userType = session.userType,
            versionName = config.versionId,
            versionType = versionJson.type,
            gameDir = gameDir.absolutePath,
            assetsDir = paths.assetsDir.absolutePath,
            assetsIndexName = assetsIndexId,
            nativesDir = paths.nativesDir.absolutePath,
            librariesDir = paths.librariesDir.absolutePath,
            classpath = classpath,
            xmxMb = config.ramMb,
            xmsMb = minOf(512, config.ramMb),
            extraJvmArgs = runtimes.defaultJvmFlags(requiredJava) + config.extraJvmArgs,
            width = config.customWidth,
            height = config.customHeight,
            renderer = config.renderer,
            resolutionScale = config.resolutionScale,
        )
        val plan = LaunchPlanBuilder.build(versionJson, ctx)
        if (plan.unresolvedVariables.isNotEmpty()) {
            throw EngineException.Unsupported("Unresolved launch variables: ${plan.unresolvedVariables.joinToString()}")
        }
        return plan
    }

    /**
     * Executes steps 9-12 in the dedicated `:game` process after the render surface is ready.
     */
    fun startInGameProcess(
        surface: Surface,
        widthPx: Int,
        heightPx: Int,
        gameDir: File,
        logFile: File,
        plan: LaunchPlan,
        listener: LaunchListener,
    ) {
        check(!isRunning) { "Game process already running" }
        val nb = NativeBridge(onCursorModeChanged = listener::onCursorModeChanged)
        if (!nb.load()) {
            listener.onExit(-1, "Failed to load libnaroengine.so")
            return
        }
        bridge = nb
        isRunning = true

        val javaReady = runtimes.requireReady(plan.javaMajor)
        val nativeAudit = natives.audit()
        val glLib = nativeAudit.glTranslationLib
            ?: run {
                isRunning = false
                listener.onExit(-1, "Missing Android ARM64 OpenGL translation library")
                return
            }

        // 9. Configure environment variables
        listener.onStep(LaunchPipelineStep.CONFIGURE_ENV)
        val libPath = runtimes.buildLibraryPath(javaReady.home, natives.appNativeDir().absolutePath)
        nb.nativeSetEnv("HOME", gameDir.absolutePath)
        nb.nativeSetEnv("JAVA_HOME", javaReady.home.absolutePath)
        nb.nativeSetEnv("TMPDIR", context.cacheDir.absolutePath)
        nb.nativeSetEnv("LD_LIBRARY_PATH", libPath)
        nb.nativeSetEnv("NARO_RENDERER", plan.renderer.id)
        if (plan.renderer == RendererBackend.GLES_TRANSLATION) {
            nb.nativeSetEnv("LIBGL_ES", "2")
            nb.nativeSetEnv("LIBGL_MIPMAP", "3")
            nb.nativeSetEnv("LIBGL_NORMALIZE", "1")
        }

        nb.nativeAttachSurface(surface, widthPx, heightPx)
        logFile.parentFile?.mkdirs()

        // 12. Capture logs and crashes
        listener.onStep(LaunchPipelineStep.CAPTURE_LOGS)
        nb.nativeRedirectStdio(logFile.absolutePath)

        // 10 & 11. Start and monitor JVM process
        Thread({
            try {
                listener.onStep(LaunchPipelineStep.START_PROCESS)
                nb.nativeChdir(gameDir.absolutePath)
                nb.nativeDlopen(glLib.absolutePath)
                nativeAudit.openAlLib?.let { nb.nativeDlopen(it.absolutePath) }

                val jliPath = javaReady.libJli?.absolutePath
                    ?: throw EngineException.Blocked(
                        EngineBlockReason.NO_JAVA_RUNTIME,
                        "libjli.so not found in ${javaReady.home.absolutePath}",
                    )
                val argv = JvmArgBuilder.buildFinalArgv(
                    plan = plan,
                    javaHome = javaReady.home,
                    libraryPath = libPath,
                    tmpDir = context.cacheDir.absolutePath,
                    gameDir = gameDir,
                    osVersion = Build.VERSION.RELEASE,
                    lwjglJars = nativeAudit.lwjglAndroidJars.map { it.absolutePath },
                    glLibName = glLib.name,
                    openAlLibPath = nativeAudit.openAlLib?.absolutePath,
                )
                logger.i("Launch", "Starting JVM via JLI_Launch (${argv.size} args)")
                listener.onStep(LaunchPipelineStep.MONITOR_PROCESS)
                val code = nb.nativeLaunchJvm(jliPath, argv.toTypedArray())
                isRunning = false
                listener.onExit(code, if (code == 0) null else "JVM exited with code $code")
            } catch (t: Throwable) {
                isRunning = false
                logger.e("Launch", "JVM launch failed", t)
                listener.onExit(-1, t.message ?: t.javaClass.simpleName)
            }
        }, "naro-engine-jvm").start()
    }

    fun resizeSurface(width: Int, height: Int) {
        bridge?.nativeResizeSurface(width, height)
    }

    fun detachSurface() {
        bridge?.nativeDetachSurface()
    }

    fun inputBridge(): NativeBridge? = bridge
}
