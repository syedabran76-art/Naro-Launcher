package com.narostudios.launcher.launcher.mods

import com.narostudios.launcher.core.NaroException

/** One file to place in the mods folder. */
data class PlannedMod(val projectId: String, val version: ModVersion, val file: ModFile, val isDependency: Boolean)

object ModCompat {
    /** Loaders whose mods can run on [loader]. Quilt loads Fabric mods. */
    fun acceptedLoaders(loader: String): Set<String> = when (loader) {
        "quilt" -> setOf("quilt", "fabric")
        else -> setOf(loader)
    }

    fun isCompatible(v: ModVersion, mcVersion: String, loader: String) =
        mcVersion in v.gameVersions && v.loaders.any { it in acceptedLoaders(loader) }

    /** Newest release preferred; betas/alphas only when nothing stable exists. */
    fun pickBest(versions: List<ModVersion>, mcVersion: String, loader: String): ModVersion? {
        val ok = versions.filter { it.files.isNotEmpty() && isCompatible(it, mcVersion, loader) }
        for (type in listOf("release", "beta", "alpha")) {
            ok.filter { it.versionType == type }.maxByOrNull { it.datePublished }?.let { return it }
        }
        return null
    }

    fun primaryFile(v: ModVersion): ModFile = v.files.firstOrNull { it.primary } ?: v.files.first()
}

/** Resolves required dependencies transitively. Network access is injected so the logic is unit-testable. */
class ModResolver(
    private val versionById: suspend (String) -> ModVersion,
    private val versionsForProject: suspend (String) -> List<ModVersion>,
) {
    /** @param alreadyInstalled project ids present in the instance (skipped). */
    suspend fun plan(root: ModVersion, mcVersion: String, loader: String, alreadyInstalled: Set<String>): List<PlannedMod> {
        val planned = LinkedHashMap<String, PlannedMod>()
        suspend fun visit(v: ModVersion, isDep: Boolean) {
            if (v.projectId in planned) return
            planned[v.projectId] = PlannedMod(v.projectId, v, ModCompat.primaryFile(v), isDep)
            for (d in v.dependencies) {
                if (d.type != "required") continue
                val pid = d.projectId
                if (pid != null && (pid in alreadyInstalled || pid in planned)) continue
                val dep = when {
                    d.versionId != null -> versionById(d.versionId).also {
                        if (!ModCompat.isCompatible(it, mcVersion, loader))
                            throw NaroException.Unsupported("Required dependency ${it.name.ifEmpty { it.projectId }} does not support Minecraft $mcVersion on $loader")
                    }
                    pid != null -> ModCompat.pickBest(versionsForProject(pid), mcVersion, loader)
                        ?: throw NaroException.Unsupported("A required dependency has no build for Minecraft $mcVersion on $loader")
                    else -> continue
                }
                if (dep.projectId in alreadyInstalled) continue
                visit(dep, true)
            }
        }
        visit(root, false)
        return planned.values.toList()
    }
}
