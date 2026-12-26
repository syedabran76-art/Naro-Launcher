package com.narostudios.launcher.launcher.performance

/** Hardware facts read from the device (see DeviceProbe). */
data class DeviceProfile(val totalRamMb: Int, val availableRamMb: Int, val cores: Int) {
    val tier: Tier get() = when {
        totalRamMb < 4_096 -> Tier.LOW
        totalRamMb < 8_192 -> Tier.MID
        else -> Tier.HIGH
    }
    enum class Tier { LOW, MID, HIGH }
}

enum class PerformancePreset(val id: String, val title: String, val blurb: String) {
    POTATO("potato", "Potato", "Lowest load. For older phones and long sessions."),
    BALANCED("balanced", "Balanced", "Sensible distance and effects for most devices."),
    QUALITY("quality", "Quality", "Longer view distance and fancy graphics for strong hardware.");

    companion object {
        fun fromId(id: String) = entries.firstOrNull { it.id == id } ?: BALANCED
        fun suggestFor(device: DeviceProfile) = when (device.tier) {
            DeviceProfile.Tier.LOW -> POTATO
            DeviceProfile.Tier.MID -> BALANCED
            DeviceProfile.Tier.HIGH -> QUALITY
        }
    }
}

data class VideoOptions(
    val renderDistance: Int, val simulationDistance: Int, val maxFps: Int, val fancy: Boolean,
    val ambientOcclusion: Boolean, val particles: Int, val entityShadows: Boolean, val biomeBlend: Int, val clouds: Boolean,
) {
    /** Keys follow Minecraft's options.txt. Unknown keys are ignored by versions that lack them. */
    fun toMap(): Map<String, String> = linkedMapOf(
        "renderDistance" to renderDistance.toString(),
        "simulationDistance" to simulationDistance.toString(),
        "maxFps" to maxFps.toString(),
        "fancyGraphics" to fancy.toString(),
        "graphicsMode" to if (fancy) "1" else "0",
        "ao" to ambientOcclusion.toString(),
        "particles" to particles.toString(),
        "entityShadows" to entityShadows.toString(),
        "biomeBlendRadius" to biomeBlend.toString(),
        "renderClouds" to clouds.toString(),
        "enableVsync" to "true",
    )
}

object PerformanceProfiles {
    fun video(preset: PerformancePreset): VideoOptions = when (preset) {
        PerformancePreset.POTATO -> VideoOptions(4, 5, 30, false, false, 2, false, 0, false)
        PerformancePreset.BALANCED -> VideoOptions(8, 8, 60, false, true, 1, true, 1, true)
        PerformancePreset.QUALITY -> VideoOptions(12, 10, 60, true, true, 0, true, 3, true)
    }

    /** ~40% of physical RAM (the OS and GPU share it), capped at 4 GB, floored at 1 GB, in 256 MB steps. */
    fun recommendedRamMb(device: DeviceProfile): Int {
        val target = (device.totalRamMb * 0.4).toInt().coerceIn(1024, 4096)
        return (target / 256) * 256
    }

    /** User choice is clamped to what the device can plausibly give the JVM. */
    fun clampRam(requestedMb: Int, device: DeviceProfile): Int =
        requestedMb.coerceIn(512, maxOf(1024, (device.totalRamMb * 0.6).toInt()))

    /**
     * Conservative heuristics, not benchmarked results: single-threaded GC avoids spawning many GC threads on
     * phones. Flags unsupported by Java 8 are only added on 11+.
     */
    fun jvmArgs(javaMajor: Int): List<String> = buildList {
        if (javaMajor >= 17) {
            add("-XX:+UseG1GC")
            add("-XX:+ParallelRefProcEnabled")
            add("-XX:+UseStringDeduplication")
            add("-XX:MaxGCPauseMillis=35")
            add("-XX:+UnlockExperimentalVMOptions")
            add("-XX:G1NewSizePercent=25")
            add("-XX:G1MaxNewSizePercent=50")
            add("-XX:G1HeapRegionSize=16M")
            add("-XX:G1ReservePercent=15")
            add("-XX:G1HeapWastePercent=5")
            add("-XX:G1MixedGCCountTarget=4")
            add("-XX:InitiatingHeapOccupancyPercent=15")
            add("-XX:ReservedCodeCacheSize=256m")
        } else {
            add("-XX:+UseSerialGC")
        }
        add("-Djava.net.preferIPv4Stack=true")
        add("-Dfile.encoding=UTF-8")
        add("-Djava.awt.headless=true")
        if (javaMajor >= 11) add("-XX:-UsePerfData")
    }

    /** Pure merge: keeps every existing line, replaces/adds only the given keys. */
    fun mergeOptions(existing: String, updates: Map<String, String>): String {
        val remaining = LinkedHashMap(updates)
        val lines = existing.lines().filter { it.isNotEmpty() }.map { line ->
            val key = line.substringBefore(':', missingDelimiterValue = "")
            if (key.isNotEmpty() && key in remaining) "$key:${remaining.remove(key)}" else line
        }.toMutableList()
        remaining.forEach { (k, v) -> lines += "$k:$v" }
        return lines.joinToString("\n", postfix = "\n")
    }
}

/** Mods that reduce CPU/memory load. Compatibility is always checked against the live Modrinth API per instance. */
data class SuggestedMod(val slug: String, val reason: String, val risk: String? = null)

object SuggestedMods {
    val list = listOf(
        SuggestedMod("lithium", "Optimises game logic and chunk handling."),
        SuggestedMod("ferrite-core", "Reduces memory use."),
        SuggestedMod("modernfix", "Cuts startup time and memory."),
        SuggestedMod("entityculling", "Skips rendering hidden entities."),
        SuggestedMod("sodium", "Rendering engine rewrite.", "Works best with MobileGlues or OpenGL 3.2+ renderers."),
    )
}
