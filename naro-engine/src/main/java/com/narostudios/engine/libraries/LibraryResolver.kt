package com.narostudios.engine.libraries

import com.narostudios.engine.core.SafePath
import com.narostudios.engine.versions.Library
import com.narostudios.engine.versions.RuleEnvironment
import com.narostudios.engine.versions.Rules
import com.narostudios.engine.versions.VersionJson
import java.io.File

data class ResolvedLibrary(
    val name: String,
    val path: String,
    val url: String,
    val sha1: String?,
    val size: Long,
)

/**
 * Resolves Minecraft and mod-loader libraries from Maven coordinates and Mojang metadata,
 * filtering out incompatible OS rules and desktop-only native/LWJGL artifacts.
 */
object LibraryResolver {
    private val DESKTOP_ONLY_PREFIXES = listOf("org.lwjgl", "net.java.jinput")

    fun select(
        version: VersionJson,
        env: RuleEnvironment = RuleEnvironment(),
        excludeDesktopLwjgl: Boolean = true,
    ): List<ResolvedLibrary> {
        val out = LinkedHashMap<String, ResolvedLibrary>()
        for (lib in version.libraries) {
            if (!Rules.allowed(lib.rules, env)) continue
            if (excludeDesktopLwjgl && DESKTOP_ONLY_PREFIXES.any { lib.name.startsWith(it) }) continue
            val resolved = resolve(lib) ?: continue
            out.putIfAbsent(slotKey(lib.name), resolved)
        }
        return out.values.toList()
    }

    fun slotKey(name: String): String {
        val p = name.substringBefore('@').split(':')
        return if (p.size >= 4) "${p[0]}:${p[1]}:${p[3]}" else "${p[0]}:${p.getOrElse(1) { "" }}"
    }

    fun mavenPath(name: String): String {
        val ext = if ('@' in name) name.substringAfter('@') else "jar"
        val p = name.substringBefore('@').split(':')
        require(p.size >= 3) { "Invalid Maven coordinate: $name" }
        val (group, artifact, version) = Triple(p[0], p[1], p[2])
        val classifier = p.getOrNull(3)?.let { "-$it" }.orEmpty()
        return "${group.replace('.', '/')}/$artifact/$version/$artifact-$version$classifier.$ext"
    }

    fun buildClasspath(librariesDir: File, libs: List<ResolvedLibrary>, clientJar: File): List<String> =
        libs.map { SafePath.resolve(librariesDir, it.path).absolutePath } + clientJar.absolutePath

    private fun resolve(lib: Library): ResolvedLibrary? {
        val art = lib.downloads?.artifact
        if (art != null && art.url.isNotEmpty()) {
            return ResolvedLibrary(lib.name, art.path ?: mavenPath(lib.name), art.url, art.sha1, art.size)
        }
        if (lib.downloads != null && art == null) return null
        val base = (lib.url ?: "https://libraries.minecraft.net/").let { if (it.endsWith("/")) it else "$it/" }
        val path = mavenPath(lib.name)
        return ResolvedLibrary(lib.name, path, base + path, lib.sha1, lib.size)
    }
}
