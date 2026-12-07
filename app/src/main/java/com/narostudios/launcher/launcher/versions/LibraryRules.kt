package com.narostudios.launcher.launcher.versions

/** Describes the environment rules are evaluated against. Android is treated as arm64 Linux. */
data class RuleEnvironment(
    val osName: String = "linux",
    val arch: String = "arm64",
    val features: Set<String> = emptySet(),
)

object Rules {
    /** Mojang semantics: no rules => allowed; otherwise the last matching rule wins; default deny. */
    fun allowed(rules: List<Rule>?, env: RuleEnvironment): Boolean {
        if (rules.isNullOrEmpty()) return true
        var result = false
        for (rule in rules) {
            if (matches(rule, env)) result = rule.action == "allow"
        }
        return result
    }

    private fun matches(rule: Rule, env: RuleEnvironment): Boolean {
        rule.os?.let { os ->
            if (os.name != null && os.name != env.osName) return false
            if (os.arch != null && os.arch != env.arch) return false
        }
        rule.features?.let { required ->
            for ((feature, wanted) in required) {
                if ((feature in env.features) != wanted) return false
            }
        }
        return true
    }
}

/** A library resolved to a concrete remote file and relative on-disk path. */
data class ResolvedLibrary(val name: String, val path: String, val url: String, val sha1: String?, val size: Long)

object LibrarySelector {
    /**
     * Libraries replaced by the engine's own builds. Only LWJGL (patched jars + arm64 natives bundled with the engine)
     * and the obsolete jinput belong here. `com.mojang:text2speech` must NOT be excluded: its main artifact is pure Java
     * that Minecraft's narrator class loads at startup; excluding it causes NoClassDefFoundError during client init.
     */
    private val backendProvided = listOf("org.lwjgl", "net.java.jinput")

    fun select(version: VersionJson, env: RuleEnvironment, backendProvidesLwjgl: Boolean = true): List<ResolvedLibrary> {
        val out = LinkedHashMap<String, ResolvedLibrary>()
        for (lib in version.libraries) {
            if (!Rules.allowed(lib.rules, env)) continue
            if (backendProvidesLwjgl && backendProvided.any { lib.name.startsWith(it) }) continue
            val resolved = resolve(lib) ?: continue
            // First occurrence wins (child profile libraries are listed before parent ones).
            out.putIfAbsent(keyOf(lib.name), resolved)
        }
        return out.values.toList()
    }

    /** group:artifact[:classifier] identifies a slot; versions in the same slot must not coexist. */
    fun keyOf(name: String): String {
        val p = name.substringBefore('@').split(':')
        return if (p.size >= 4) "${p[0]}:${p[1]}:${p[3]}" else "${p[0]}:${p.getOrElse(1) { "" }}"
    }

    fun mavenPath(name: String): String {
        val ext = if ('@' in name) name.substringAfter('@') else "jar"
        val p = name.substringBefore('@').split(':')
        require(p.size >= 3) { "Bad maven coordinate: $name" }
        val (group, artifact, version) = Triple(p[0], p[1], p[2])
        val classifier = p.getOrNull(3)?.let { "-$it" }.orEmpty()
        return "${group.replace('.', '/')}/$artifact/$version/$artifact-$version$classifier.$ext"
    }

    private fun resolve(lib: Library): ResolvedLibrary? {
        val art = lib.downloads?.artifact
        if (art != null && art.url.isNotEmpty()) {
            return ResolvedLibrary(lib.name, art.path ?: mavenPath(lib.name), art.url, art.sha1, art.size)
        }
        // Natives-only (classifier) libraries have no main artifact: skip, backend supplies natives.
        if (lib.downloads != null && art == null) return null
        // Fabric/Quilt style: coordinate + base maven URL.
        val base = (lib.url ?: "https://libraries.minecraft.net/").let { if (it.endsWith("/")) it else "$it/" }
        val path = mavenPath(lib.name)
        return ResolvedLibrary(lib.name, path, base + path, lib.sha1, lib.size)
    }
}

object VersionMerger {
    /** Applies an `inheritsFrom` child (loader profile) on top of its vanilla parent. */
    fun merge(parent: VersionJson, child: VersionJson): VersionJson = VersionJson(
        id = child.id,
        type = child.type,
        mainClass = child.mainClass.ifEmpty { parent.mainClass },
        minecraftArguments = child.minecraftArguments ?: parent.minecraftArguments,
        arguments = when {
            parent.arguments == null -> child.arguments
            child.arguments == null -> parent.arguments
            else -> Arguments(
                game = parent.arguments.game + child.arguments.game,
                jvm = parent.arguments.jvm + child.arguments.jvm,
            )
        },
        assetIndex = child.assetIndex ?: parent.assetIndex,
        assets = child.assets ?: parent.assets,
        downloads = child.downloads ?: parent.downloads,
        libraries = child.libraries + parent.libraries,
        javaVersion = child.javaVersion ?: parent.javaVersion,
        inheritsFrom = null,
    )
}
