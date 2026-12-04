package com.narostudios.launcher

import com.narostudios.launcher.launcher.engine.LaunchContext
import com.narostudios.launcher.launcher.engine.LaunchPlanBuilder
import com.narostudios.launcher.launcher.versions.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchPlanBuilderTest {
    private fun ctx(width: Int? = null, height: Int? = null) = LaunchContext(
        playerName = "Alex", uuid = "abc", accessToken = "tok", userType = "msa", versionName = "1.21.1", versionType = "release",
        gameDir = "/g", assetsDir = "/a", assetsIndexName = "17", nativesDir = "/n", librariesDir = "/l",
        classpath = listOf("/l/a.jar", "/v/c.jar"), xmxMb = 2048, xmsMb = 512, width = width, height = height,
    )

    private val modern = VersionJson(
        id = "1.21.1", type = "release", mainClass = "net.minecraft.client.main.Main", javaVersion = JavaVersionRef("java-runtime-delta", 21),
        arguments = Arguments(
            game = listOf(
                Argument(listOf("--username")), Argument(listOf("\${auth_player_name}")),
                Argument(listOf("--accessToken")), Argument(listOf("\${auth_access_token}")),
                Argument(listOf("--width", "\${resolution_width}"), listOf(Rule("allow", features = mapOf("has_custom_resolution" to true)))),
                Argument(listOf("--demo"), listOf(Rule("allow", features = mapOf("is_demo_user" to true)))),
            ),
            jvm = listOf(
                Argument(listOf("-Djava.library.path=\${natives_directory}")),
                Argument(listOf("-XstartOnFirstThread"), listOf(Rule("allow", os = OsRule(name = "osx")))),
                Argument(listOf("-cp", "\${classpath}")),
            ),
        ),
    )

    @Test fun substitutesVariablesAndFiltersRules() {
        val plan = LaunchPlanBuilder.build(modern, ctx())
        assertEquals(listOf("--username", "Alex", "--accessToken", "tok"), plan.gameArgs)
        assertFalse("-XstartOnFirstThread" in plan.jvmArgs)
        assertTrue("-Djava.library.path=/n" in plan.jvmArgs)
        assertEquals(21, plan.javaMajor)
        assertTrue(plan.unresolvedVariables.isEmpty())
    }

    @Test fun customResolutionFeatureAddsWidth() {
        val plan = LaunchPlanBuilder.build(modern, ctx(width = 1280, height = 720))
        assertTrue(plan.gameArgs.containsAll(listOf("--width", "1280")))
    }

    @Test fun memoryAndClasspathAreEmitted() {
        val plan = LaunchPlanBuilder.build(modern, ctx())
        assertEquals("-Xms512M", plan.jvmArgs[0]); assertEquals("-Xmx2048M", plan.jvmArgs[1])
        val cp = plan.jvmArgs[plan.jvmArgs.indexOf("-cp") + 1]
        assertEquals("/l/a.jar:/v/c.jar", cp)
    }

    @Test fun legacyArgumentStringIsSplitAndSubstituted() {
        val legacy = VersionJson("1.8.9", mainClass = "net.minecraft.client.main.Main",
            minecraftArguments = "--username \${auth_player_name} --session \${auth_session} --gameDir \${game_directory}")
        val plan = LaunchPlanBuilder.build(legacy, ctx())
        assertEquals(listOf("--username", "Alex", "--session", "tok", "--gameDir", "/g"), plan.gameArgs)
        assertTrue("-cp" in plan.jvmArgs && "-Djava.library.path=/n" in plan.jvmArgs)
        assertEquals(8, plan.javaMajor)
    }

    @Test fun unknownVariablesAreReportedNotHidden() {
        val v = VersionJson("x", mainClass = "M", minecraftArguments = "--foo \${mystery_var}")
        assertEquals(setOf("mystery_var"), LaunchPlanBuilder.build(v, ctx()).unresolvedVariables)
    }
}
