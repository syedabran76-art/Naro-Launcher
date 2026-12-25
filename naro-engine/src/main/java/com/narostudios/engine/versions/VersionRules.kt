package com.narostudios.engine.versions

data class RuleEnvironment(
    val osName: String = "linux",
    val arch: String = "arm64",
    val osVersion: String = "",
    val features: Set<String> = emptySet(),
)

object Rules {
    fun allowed(rules: List<Rule>?, env: RuleEnvironment): Boolean {
        if (rules.isNullOrEmpty()) return true
        var result = false
        for (rule in rules) {
            if (matches(rule, env)) {
                result = rule.action == "allow"
            }
        }
        return result
    }

    private fun matches(rule: Rule, env: RuleEnvironment): Boolean {
        rule.os?.let { os ->
            if (os.name != null && os.name != env.osName) return false
            if (os.arch != null && os.arch != env.arch) return false
            if (os.version != null && env.osVersion.isNotEmpty()) {
                val ok = runCatching { Regex(os.version).containsMatchIn(env.osVersion) }.getOrDefault(true)
                if (!ok) return false
            }
        }
        rule.features?.let { required ->
            for ((feature, wanted) in required) {
                if ((feature in env.features) != wanted) return false
            }
        }
        return true
    }
}

object VersionMerger {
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
