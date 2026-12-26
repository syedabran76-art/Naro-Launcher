package com.narostudios.launcher.launcher.engine

import com.narostudios.launcher.launcher.versions.Argument
import com.narostudios.launcher.launcher.versions.RuleEnvironment
import com.narostudios.launcher.launcher.versions.Rules
import com.narostudios.launcher.launcher.versions.VersionJson

/** Everything needed to start a JVM for one Minecraft instance. Pure data: no Android types. */
@kotlinx.serialization.Serializable
data class LaunchPlan(
    val javaMajor: Int,
    val mainClass: String,
    val jvmArgs: List<String>,
    val gameArgs: List<String>,
    val classpath: List<String>,
    val unresolvedVariables: Set<String>,
    val renderer: String = "mobileglues",
    val resolutionScale: Float = 0.75f,
    val javaOverride: Int? = null,
)

data class LaunchContext(
    val playerName: String,
    val uuid: String,
    val accessToken: String,
    val userType: String,          // "msa" for Microsoft accounts, "legacy" for offline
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
    val launcherName: String = "NARO Launcher",
    val launcherVersion: String = "0.1.0",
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
            gameArgs = version.minecraftArguments.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.map(::sub)
            jvmFromVersion = emptyList()
        }

        val jvm = mutableListOf("-Xms${ctx.xmsMb}M", "-Xmx${ctx.xmxMb}M", "-Dlog4j2.formatMsgNoLookups=true")
        jvm += ctx.extraJvmArgs
        if (modern != null) {
            jvm += jvmFromVersion
        } else {
            jvm += listOf("-Djava.library.path=${ctx.nativesDir}", "-cp", ctx.classpath.joinToString(":"))
        }
        // Guarantee a classpath even if a profile omitted -cp.
        if ("-cp" !in jvm && "-classpath" !in jvm) jvm += listOf("-cp", ctx.classpath.joinToString(":"))

        return LaunchPlan(
            javaMajor = version.javaVersion?.majorVersion ?: 8,
            mainClass = version.mainClass,
            jvmArgs = jvm,
            gameArgs = gameArgs,
            classpath = ctx.classpath,
            unresolvedVariables = unresolved,
        )
    }
}
