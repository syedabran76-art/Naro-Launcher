package com.narostudios.engine.rendering

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.narostudios.engine.core.ElfInspector
import java.io.File

/**
 * Discovers installed FCL / Zalith Launcher v1 renderer plugin APKs
 * (`fclPlugin=true` or `zalithRendererPlugin=true` in AndroidManifest `<meta-data>`).
 */
object RendererPluginScanner {
    data class DiscoveredApkPlugin(
        val id: String,
        val packageName: String,
        val displayName: String,
        val summary: String,
        val glLibName: String,
        val eglLibName: String?,
        val nativeLibraryDir: File,
        val dlopenLibs: List<String>,
        val env: Map<String, String>,
        val minMcVersion: String?,
        val maxMcVersion: String?,
    )

    fun scan(context: Context): List<DiscoveredApkPlugin> {
        val pm = context.packageManager
        val apps = runCatching {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
        }.getOrNull() ?: return emptyList()

        val out = ArrayList<DiscoveredApkPlugin>()
        for (info in apps) {
            if ((info.flags and ApplicationInfo.FLAG_SYSTEM) != 0) continue
            val parsed = parseApplicationInfo(info) { appInfo ->
                runCatching { appInfo.loadLabel(pm).toString() }.getOrElse { appInfo.packageName }
            } ?: continue
            out += parsed
        }
        return out
    }

    internal fun parseApplicationInfo(
        info: ApplicationInfo,
        labelProvider: (ApplicationInfo) -> String,
    ): DiscoveredApkPlugin? {
        val meta = info.metaData ?: return null
        val isFcl = meta.getBoolean("fclPlugin", false)
        val isZalith = meta.getBoolean("zalithRendererPlugin", false)
        if (!isFcl && !isZalith) return null

        val rendererSpec = meta.getString("renderer")?.takeIf { it.isNotBlank() } ?: return null
        val des = meta.getString("des")?.takeIf { it.isNotBlank() } ?: labelProvider(info)
        val pojawEnv = meta.getString("pojavEnv").orEmpty()
        val nativeDir = info.nativeLibraryDir?.takeIf { it.isNotBlank() }?.let(::File) ?: return null

        return parseMetadata(
            packageName = info.packageName,
            appName = labelProvider(info),
            rendererSpec = rendererSpec,
            description = des,
            pojavEnv = pojawEnv,
            nativeLibraryDir = nativeDir,
            minMcVersion = meta.getString("minMCVer")?.takeIf { it.isNotBlank() },
            maxMcVersion = meta.getString("maxMCVer")?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * Pure-Kotlin parser for FCL/Zalith plugin `<meta-data>` so unit tests can verify it without Android PackageManager.
     */
    internal fun parseMetadata(
        packageName: String,
        appName: String,
        rendererSpec: String,
        description: String,
        pojavEnv: String,
        nativeLibraryDir: File,
        minMcVersion: String? = null,
        maxMcVersion: String? = null,
    ): DiscoveredApkPlugin? {
        val parts = rendererSpec.split(":")
        if (parts.size < 2) return null

        var rendererId = parts[0].trim().ifEmpty { packageName }
        val glLib = parts[1].trim()
        if (glLib.isEmpty()) return null

        val rawEgl = parts.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
        val eglLib = rawEgl?.let { if (it.startsWith("/")) File(nativeLibraryDir, it.removePrefix("/")).absolutePath else it }

        val envMap = linkedMapOf<String, String>()
        val dlopenList = mutableListOf<String>()

        for (entry in pojavEnv.split(":")) {
            val idx = entry.indexOf('=')
            if (idx <= 0) continue
            val key = entry.substring(0, idx).trim()
            val value = entry.substring(idx + 1).trim()
            when (key) {
                "POJAV_RENDERER" -> if (value.isNotEmpty()) rendererId = value
                "DLOPEN" -> value.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach(dlopenList::add)
                "LIB_MESA_NAME", "MESA_LIBRARY" -> {
                    envMap[key] = if (value.startsWith("/")) value else File(nativeLibraryDir, value).absolutePath
                }
                else -> envMap[key] = value
            }
        }

        // Verify at least the GL library exists and is ARM64 if nativeLibraryDir is populated on disk
        val glFile = if (glLib.startsWith("/")) File(glLib) else File(nativeLibraryDir, glLib)
        if (glFile.isFile && !ElfInspector.inspect(glFile).isAndroidArm64) {
            return null
        }

        return DiscoveredApkPlugin(
            id = "apk:$packageName",
            packageName = packageName,
            displayName = description,
            summary = "Plugin APK ($appName · $rendererId)",
            glLibName = glLib,
            eglLibName = eglLib,
            nativeLibraryDir = nativeLibraryDir,
            dlopenLibs = dlopenList.distinct(),
            env = envMap,
            minMcVersion = minMcVersion,
            maxMcVersion = maxMcVersion,
        )
    }
}
