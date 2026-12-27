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
import com.narostudios.engine.rendering.RendererCatalog
import com.narostudios.engine.rendering.RendererManager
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
 * Never fakes a launch: if the native bridge, ARM64 JRE, selected GL renderer, or Android LWJGL3
 * (JARs + matching ARM64 natives) is missing or fails to load, fails with an explicit error.
 */
class LaunchPipeline(
    private val context: Context,
    private val paths: EnginePaths,
    private val versions: VersionManager,
    private val runtimes: JavaRuntimeManager,
    private val assets: AssetManager,
    private val natives: NativeLibraryManager,
    private val renderers: RendererManager,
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

        // 2. Validate Java runtime compatibility (honors per-instance override)
        onStep(LaunchPipelineStep.VALIDATE_JAVA)
        val requiredJava = versionJson.javaVersion?.majorVersion ?: 8
        val readyJava = runtimes.requireReady(requiredJava, preferredMajor = config.javaOverride)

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

        // 5. Prepare native libraries & selected renderer (strict Android ARM64 checks)
        onStep(LaunchPipelineStep.PREPARE_NATIVES)
        val nativeAudit = natives.audit(preferredRenderer = config.renderer)
        if (!nativeAudit.engineBridgePresent) {
            throw EngineException.Blocked(
                EngineBlockReason.MISSING_NATIVE_BRIDGE,
                "Pojav/Amethyst native bridge (libpojavexec.so) is not packaged in this APK.",
            )
        }
        renderers.requireReady(config.renderer, natives.appNativeDir())
        if (!nativeAudit.hasLwjglComplete) {
            val missingParts = buildList {
                if (nativeAudit.missingLwjglJars.isNotEmpty()) {
                    add("missing JARs: ${nativeAudit.missingLwjglJars.joinToString()}")
                }
                if (nativeAudit.missingLwjglNatives.isNotEmpty()) {
                    add("missing ARM64 .so libs: ${nativeAudit.missingLwjglNatives.joinToString()}")
                }
            }
            throw EngineException.Blocked(
                EngineBlockReason.MISSING_LWJGL_ANDROID,
                "Android LWJGL 3.3.3 is incomplete (${missingParts.joinToString("; ")}). Download or import LWJGL 3.3.3 in Tune > Renderers.",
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
            extraJvmArgs = runtimes.defaultJvmFlags(readyJava.major) + config.extraJvmArgs,
            width = config.customWidth,
            height = config.customHeight,
            renderer = config.renderer,
            selectedRendererId = config.selectedRendererId,
            resolutionScale = config.resolutionScale,
            javaOverride = config.javaOverride,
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
        if (!nb.load(context)) {
            listener.onExit(-1, "Failed to load libpojavexec.so / libexithook.so")
            return
        }
        logger.i("Launch", "Pojav native libraries loaded")
        bridge = nb
        isRunning = true

        val javaReady = try {
            runtimes.requireReady(plan.javaMajor, preferredMajor = plan.javaOverride)
        } catch (t: Throwable) {
            cleanupBridge(nb)
            listener.onExit(-1, t.message ?: "Java runtime unavailable")
            return
        }

        val resolvedRenderer = try {
            renderers.resolveForLaunch(plan.selectedRendererId, context, natives.appNativeDir())
        } catch (t: Throwable) {
            cleanupBridge(nb)
            listener.onExit(-1, t.message ?: "Selected renderer unavailable")
            return
        }

        val nativeAudit = natives.audit(preferredRenderer = resolvedRenderer.backendHint)
        if (!nativeAudit.hasLwjglComplete) {
            cleanupBridge(nb)
            listener.onExit(
                -1,
                "Android LWJGL3 is incomplete (jars=${nativeAudit.lwjglAndroidJars.size}, liblwjgl.so=${nativeAudit.hasLwjglCoreNative}).",
            )
            return
        }

        val glLib = resolvedRenderer.glLibFile
        val eglLib = resolvedRenderer.eglLibFile

        // 9. Configure environment variables for selected renderer & Pojav/Amethyst JVM engine
        listener.onStep(LaunchPipelineStep.CONFIGURE_ENV)
        val baseLibPath = runtimes.buildLibraryPath(javaReady.home, natives.appNativeDir().absolutePath)
        val libPath = (baseLibPath.split(':') + resolvedRenderer.libDir.absolutePath)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(":")
        val javaBinDir = File(javaReady.home, "bin").absolutePath
        val existingPath = System.getenv("PATH").orEmpty()
        val fullPath = listOf(javaBinDir, existingPath).filter { it.isNotBlank() }.joinToString(":")
        val amethystRenderer = when {
            glLib.name.contains("mobileglues", ignoreCase = true) -> "opengles3_desktopgl"
            resolvedRenderer.esVersionHint >= 3 -> "opengles3"
            else -> "opengles2"
        }

        nb.nativeSetEnv("NARO_NATIVEDIR", natives.appNativeDir().absolutePath)
        nb.nativeSetEnv("HOME", gameDir.absolutePath)
        nb.nativeSetEnv("JAVA_HOME", javaReady.home.absolutePath)
        nb.nativeSetEnv("TMPDIR", context.cacheDir.absolutePath)
        nb.nativeSetEnv("LD_LIBRARY_PATH", libPath)
        nb.nativeSetEnv("PATH", fullPath)
        nb.nativeSetEnv("ALSOFT_DRIVERS", "opensl")
        nb.nativeSetEnv("NARO_RENDERER", resolvedRenderer.id)
        val effectiveAmethystRenderer = resolvedRenderer.env["AMETHYST_RENDERER"]
            ?: resolvedRenderer.env["POJAV_RENDERER"]
            ?: amethystRenderer
        nb.nativeSetEnv("AMETHYST_RENDERER", effectiveAmethystRenderer)
        nb.nativeSetEnv("LIBGL_GLES", glLib.name)
        nb.nativeSetEnv("LIBGL_NAME", glLib.absolutePath)
        nb.nativeSetEnv("POJAVEXEC_EGL", eglLib?.name ?: "libEGL.so")
        nb.nativeSetEnv("LIBGL_ES", resolvedRenderer.esVersionHint.toString())
        nb.nativeSetEnv("LIBGL_MIPMAP", "3")
        nb.nativeSetEnv("LIBGL_NOERROR", "1")
        nb.nativeSetEnv("LIBGL_NOINTOVLHACK", "1")
        nb.nativeSetEnv("LIBGL_NORMALIZE", "1")
        nb.nativeSetEnv("LIBGL_SILENTSTUB", "1")
        nb.nativeSetEnv("LIBGL_VSYNC", "0")
        nb.nativeSetEnv("FORCE_VSYNC", "false")
        nb.nativeSetEnv("vblank_mode", "0")
        nb.nativeSetEnv("MESA_NO_ERROR", "1")
        nb.nativeSetEnv("MESA_GLSL_CACHE_DIR", context.cacheDir.absolutePath)
        nb.nativeSetEnv("MESA_SHADER_CACHE_DIR", context.cacheDir.absolutePath)
        if (eglLib != null) {
            nb.nativeSetEnv("NARO_EGL_LIB", eglLib.absolutePath)
        }
        resolvedRenderer.env.forEach { (k, v) ->
            when (k) {
                "POJAV_RENDERER", "POJAV_NATIVEDIR", "POJAV_ENVIRON" -> Unit
                else -> nb.nativeSetEnv(k, v)
            }
        }

        if (glLib.name.contains("mobileglues", ignoreCase = true) || resolvedRenderer.backendHint == com.narostudios.engine.rendering.RendererBackend.MOBILEGLUES) {
            val mgDir = File(gameDir, "mobileglues").apply { mkdirs() }
            nb.nativeSetEnv("MG_DIR_PATH", mgDir.absolutePath)
        }
        nb.nativeAttachSurface(surface, widthPx, heightPx)
        logFile.parentFile?.mkdirs()
        if (!logFile.exists()) {
            runCatching { logFile.createNewFile() }
        }

        // 10 & 11. Initialize Pojav/Amethyst runtime, load renderer/audio libs, and launch JVM
        listener.onStep(LaunchPipelineStep.START_PROCESS)
        Thread({
            val extraHandles = mutableListOf<Long>()
            var glHandle = 0L
            var eglHandle = 0L
            var alHandle = 0L
            try {
                // 12. Capture logs and crashes
                listener.onStep(LaunchPipelineStep.CAPTURE_LOGS)
                val stdioRc = nb.nativeRedirectStdio(logFile.absolutePath)
                if (stdioRc != 0) {
                    logger.w("Launch", "Failed to redirect stdio to $logFile (rc=$stdioRc)")
                }

                if (glLib.name.contains("mobileglues", ignoreCase = true) || resolvedRenderer.env.containsKey("MG_DIR_PATH")) {
                    File(gameDir, "mobileglues").mkdirs()
                }
                nb.nativeChdir(gameDir.absolutePath)

                for (dep in resolvedRenderer.dlopenLibs) {
                    val depFile = if (dep.startsWith("/")) File(dep) else File(resolvedRenderer.libDir, dep)
                    val target = if (depFile.isFile) depFile.absolutePath else dep
                    val h = nb.nativeDlopen(target)
                    if (h != 0L) {
                        extraHandles += h
                        logger.i("Launch", "Preloaded dependency library: $dep")
                    } else {
                        logger.w("Launch", "Optional dependency dlopen failed ($dep): ${nb.nativeGetLastError()}")
                    }
                }

                glHandle = nb.nativeDlopen(glLib.absolutePath)
                if (glHandle == 0L) {
                    val err = nb.nativeGetLastError().ifBlank { "dlopen returned null" }
                    throw EngineException.LaunchFailure("Failed to load ${glLib.name}: $err")
                }
                logger.i("Launch", "Loaded renderer library: ${glLib.name} (${resolvedRenderer.displayName})")

                if (eglLib != null && eglLib.absolutePath != glLib.absolutePath) {
                    eglHandle = nb.nativeDlopen(eglLib.absolutePath)
                    if (eglHandle == 0L) {
                        val err = nb.nativeGetLastError().ifBlank { "dlopen returned null" }
                        throw EngineException.LaunchFailure("Failed to load EGL library ${eglLib.name}: $err")
                    }
                    logger.i("Launch", "Loaded renderer EGL library: ${eglLib.name}")
                }

                val openAl = nativeAudit.openAlLib
                if (openAl != null) {
                    alHandle = nb.nativeDlopen(openAl.absolutePath)
                    if (alHandle == 0L) {
                        logger.w("Launch", "Optional audio library failed to load (${openAl.name})")
                    } else {
                        logger.i("Launch", "Loaded OpenAL audio library: ${openAl.name}")
                    }
                } else {
                    logger.i("Launch", "OpenAL (libopenal.so) not installed; game will run without audio")
                }

                val jliPath = javaReady.libJli?.absolutePath
                    ?: throw EngineException.Blocked(
                        EngineBlockReason.NO_JAVA_RUNTIME,
                        "libjli.so not found in ${javaReady.home.absolutePath}",
                    )

                nb.nativeInitJavaRuntime(javaReady.home, libPath)
                nb.nativeSetupPojavLifecycle(
                    context = context,
                    exitListener = { code, isSignal ->
                        val reason = if (isSignal) {
                            "Native signal $code caught by Pojav abort waiter"
                        } else if (code != 0) {
                            "JVM exited with code $code"
                        } else null
                        listener.onExit(code, reason)
                    },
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
                    openAlLibPath = if (alHandle != 0L) openAl?.absolutePath else null,
                    appNativeDir = natives.appNativeDir().absolutePath,
                )
                logger.i("Launch", "Starting JVM via Pojav VMLauncher (Java ${javaReady.major}, ${argv.size} args)")
                listener.onStep(LaunchPipelineStep.MONITOR_PROCESS)
                Thread.currentThread().priority = Thread.MAX_PRIORITY
                val code = nb.nativeLaunchJvm(jliPath, argv.toTypedArray())
                val reason = if (code == 0) null else "JVM exited with code $code"
                listener.onExit(code, reason)
            } catch (t: Throwable) {
                logger.e("Launch", "JVM launch failed", t)
                listener.onExit(-1, t.message ?: t.javaClass.simpleName)
            } finally {
                if (alHandle != 0L) nb.nativeCloseDl(alHandle)
                if (eglHandle != 0L) nb.nativeCloseDl(eglHandle)
                if (glHandle != 0L) nb.nativeCloseDl(glHandle)
                extraHandles.asReversed().forEach { nb.nativeCloseDl(it) }
                nb.nativeShutdownGraphics()
                cleanupBridge(nb)
            }
        }, "naro-engine-jvm").start()
    }

    private fun cleanupBridge(nb: NativeBridge) {
        isRunning = false
        try {
            nb.release()
        } finally {
            if (bridge === nb) bridge = null
        }
    }

    fun resizeSurface(width: Int, height: Int) {
        bridge?.nativeResizeSurface(width, height)
    }

    fun detachSurface() {
        bridge?.nativeDetachSurface()
    }

    fun clearInputQueue() {
        bridge?.nativeClearInputQueue()
    }

    fun inputBridge(): NativeBridge? = bridge
}
