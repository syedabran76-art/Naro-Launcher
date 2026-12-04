package com.narostudios.launcher

import com.narostudios.launcher.launcher.versions.Compat
import com.narostudios.launcher.launcher.versions.VersionCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class VersionCompatTest {
    @Test fun neverReportsVerified() {
        for (p in listOf(true, false)) for (i in listOf(true, false)) for (b in listOf(true, false))
            assertFalse(VersionCompat.assess(21, p, i, b).name == "VERIFIED")
    }
    @Test fun missingPrerequisitesAreReportedInPriorityOrder() {
        assertEquals(Compat.RUNTIME_UNAVAILABLE, VersionCompat.assess(21, false, false, false))
        assertEquals(Compat.RUNTIME_NOT_INSTALLED, VersionCompat.assess(21, true, false, false))
        assertEquals(Compat.BACKEND_MISSING, VersionCompat.assess(17, true, true, false))
        assertEquals(Compat.UNVERIFIED, VersionCompat.assess(17, true, true, true))
    }
}
