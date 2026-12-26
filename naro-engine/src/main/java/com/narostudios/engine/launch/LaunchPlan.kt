package com.narostudios.engine.launch

import com.narostudios.engine.core.EngineBrand
import com.narostudios.engine.rendering.RendererBackend
import com.narostudios.engine.versions.Argument
import com.narostudios.engine.versions.RuleEnvironment
import com.narostudios.engine.versions.Rules
import com.narostudios.engine.versions.VersionJson
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class LaunchPlan(
    val javaMajor: Int,
    val mainClass: String,
    val jvmArgs: List<String>,
    val gameArgs: List<String>,
    val classpath: List<String>,
    val unresolvedVariables: Set<String>,
    val renderer: RendererBackend = RendererBackend.MOBILEGLUES,
    val selectedRendererId: String = renderer.id,
    val resolutionScale: Float = 0.75f,
    val javaOverride: Int? = null,
)

data class LaunchContext(
    val playerName: String,
    val uuid: String,
    val accessToken: String,
    val userType: String,
    val versionName: String,
    val versionType: String,
    val gameDir: String,
    val assetsDir: String,
    val assetsIndexName: String,
    val nativesDir: String,
    val librariesDir: String,
    val classpath: List<String>,
    val xmxMb: Int,
    val xmsMb: Int,
    val extraJvmArgs: List<String> = emptyList(),
    val width: Int? = null,
    val height: Int? = null,
    val clientId: String = "",
    val xuid: String = "",
    val renderer: RendererBackend = RendererBackend.MOBILEGLUES,
    val selectedRendererId: String = renderer.id,
    val resolutionScale: Float = 0.75f,
    val javaOverride: Int? = null,
    val launcherName: String = EngineBrand.NAME,
    val launcherVersion: String = EngineBrand.VERSION,
)

object LaunchPlanBuilder {
    private val VAR = Regex("\\$\\{([a-zA-Z0-9_]+)\\}")

    fun build(version: VersionJson, ctx: LaunchContext): LaunchPlan {
        val features = buildSet {
            if (ctx.width != null && ctx.height != null) add("has_custom_resolution")
        }
        val env = RuleEnvironment(features = features)
        val vars = mapOf(
            "auth_player_name" to ctx.playerName,
            "auth_uuid" to ctx.uuid,
            "auth_access_token" to ctx.accessToken,
            "auth_session" to ctx.accessToken,
            "user_type" to ctx.userType,
            "user_properties" to "{}",
            "version_name" to ctx.versionName,
            "version_type" to ctx.versionType,
            "game_directory" to ctx.gameDir,
            "assets_root" to ctx.assetsDir,
            "game_assets" to ctx.assetsDir,
            "assets_index_name" to ctx.assetsIndexName,
            "natives_directory" to ctx.nativesDir,
            "library_directory" to ctx.librariesDir,
            "classpath_separator" to ":",
            "classpath" to ctx.classpath.joinToString(":"),
            "launcher_name" to ctx.launcherName,
            "launcher_version" to ctx.launcherVersion,
            "clientid" to ctx.clientId,
            "auth_xuid" to ctx.xuid,
            "resolution_width" to (ctx.width?.toString() ?: ""),
            "resolution_height" to (ctx.height?.toString() ?: ""),
        )
        val unresolved = linkedSetOf<String>()
        fun sub(s: String) = VAR.replace(s) { m ->
            vars[m.groupValues[1]] ?: run { unresolved += m.groupValues[1]; m.value }
        }
        fun expand(list: List<Argument>) = list.filter { Rules.allowed(it.rules.ifEmpty { null }, env) }
            .flatMap { it.values }.map(::sub)

        val gameArgs: List<String>
        val jvmFromVersion: List<String>
        val modern = version.arguments
        if (modern != null) {
            gameArgs = expand(modern.game)
            jvmFromVersion = expand(modern.jvm)
        } else {
            gameArgs = version.minecraftArguments.orEmpty()
                .trim()
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .map(::sub)
            jvmFromVersion = emptyList()
        }

        val jvm = mutableListOf("-Xms${ctx.xmsMb}M", "-Xmx${ctx.xmxMb}M")
        jvm += ctx.extraJvmArgs
        if (modern != null) {
            jvm += jvmFromVersion
        } else {
            jvm += listOf("-Djava.library.path=${ctx.nativesDir}", "-cp", ctx.classpath.joinToString(":"))
        }
        if ("-cp" !in jvm && "-classpath" !in jvm) {
            jvm += listOf("-cp", ctx.classpath.joinToString(":"))
        }

        return LaunchPlan(
            javaMajor = version.javaVersion?.majorVersion ?: 8,
            mainClass = version.mainClass,
            jvmArgs = jvm,
            gameArgs = gameArgs,
            classpath = ctx.classpath,
            unresolvedVariables = unresolved,
            renderer = ctx.renderer,
            selectedRendererId = ctx.selectedRendererId,
            resolutionScale = ctx.resolutionScale,
            javaOverride = ctx.javaOverride,
        )
    }
}

object JvmArgBuilder {
    fun buildFinalArgv(
        plan: LaunchPlan,
        javaHome: File,
        libraryPath: String,
        tmpDir: String,
        gameDir: File,
        osVersion: String,
        lwjglJars: List<String>,
        glLibName: String,
        openAlLibPath: String?,
        appNativeDir: String? = null,
    ): List<String> {
        require(plan.classpath.isNotEmpty()) { "Classpath is empty" }
        val clientJar = plan.classpath.last()
        val gameCp = plan.classpath.dropLast(1)

        val systemProps = buildList {
            add("-Djava.home=${javaHome.absolutePath}")
            add("-Dfile.encoding=UTF-8")
            add("-Dsun.stdout.encoding=UTF-8")
            add("-Dsun.stderr.encoding=UTF-8")
            add("-Djava.io.tmpdir=$tmpDir")
            add("-Djna.tmpdir=$tmpDir")
            add("-Djna.nosys=false")
            add("-Djna.boot.library.path=${appNativeDir ?: libraryPath}")
            add("-Duser.home=${gameDir.absolutePath}")
            add("-Dos.name=Linux")
            add("-Dos.version=Android-$osVersion")
            add("-Dminecraft.client.jar=$clientJar")
            add("-Dorg.lwjgl.opengl.libname=$glLibName")
            if (openAlLibPath != null) {
                add("-Dorg.lwjgl.openal.libname=$openAlLibPath")
            }
            add("-Dorg.lwjgl.system.allocator=system")
            add("-Dorg.lwjgl.librarypath=$libraryPath")
            add("-Djava.library.path=$libraryPath")
            add("-Dglfwstub.initEgl=false")
            add("-Dfml.earlyprogresswindow=false")
            add("-Dloader.disable_forked_guis=true")
            add("-Djdk.lang.Process.launchMechanism=FORK")
            add("-Dlog4j2.formatMsgNoLookups=true")
            add("-Dorg.lwjgl.glfw.checkThread0=false")
            add("-Dsodium.checks.issue2561=false")
            add("-Dnaro.renderer=${plan.selectedRendererId}")
            add("-XX:ActiveProcessorCount=${Runtime.getRuntime().availableProcessors()}")
        }

        val passthrough = ArrayList<String>()
        var skipNext = false
        for (a in plan.jvmArgs) {
            if (skipNext) { skipNext = false; continue }
            when {
                a == "-cp" || a == "-classpath" -> skipNext = true
                a.startsWith("-Djava.library.path=") -> Unit
                a.startsWith("-Dorg.lwjgl.librarypath=") -> Unit
                else -> passthrough += a
            }
        }

        val cp = (lwjglJars + gameCp + clientJar).joinToString(":")

        return listOf("java") +
            systemProps +
            passthrough +
            listOf("-cp", cp) +
            listOf(plan.mainClass) +
            plan.gameArgs
    }
}
