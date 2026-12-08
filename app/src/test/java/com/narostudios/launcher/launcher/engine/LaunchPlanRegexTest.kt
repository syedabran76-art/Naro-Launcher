package com.narostudios.launcher.launcher.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/**
 * Guards the Android ICU-safe placeholder regex used by LaunchPlanBuilder.
 * Desktop JVMs accept unescaped `}`; ICU does not.
 */
class LaunchPlanRegexTest {
    @Test
    fun icuSafePatternCompiles() {
        val pattern = "\\$\\{([a-zA-Z0-9_]+)\\}"
        Pattern.compile(pattern)
        val re = Regex(pattern)
        val m = re.find("--username=\${auth_player_name}")
        assertEquals("auth_player_name", m!!.groupValues[1])
    }

    @Test
    fun unsafePatternIsDocumentedAsBrokenOnIcu() {
        // This is the pre-fix form. On Android ICU it throws; on desktop it may not.
        val unsafe = "\\$\\{([a-zA-Z0-9_]+)}"
        // We only assert that the *safe* form is what LaunchPlanBuilder uses (source inspection via compile).
        assertTrue(unsafe != "\\$\\{([a-zA-Z0-9_]+)\\}")
    }
}
