package com.narostudios.launcher

import com.narostudios.launcher.launcher.notifications.NotificationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NotificationIdTest {
    @Test fun distinctJobsGetDistinctProgressIds() {
        val a = NotificationHelper.progressId("install:1.21")
        val b = NotificationHelper.progressId("install:1.20.1")
        assertNotEquals(a, b)
        // Stable for same job
        assertEquals(a, NotificationHelper.progressId("install:1.21"))
        assertNotEquals(a, NotificationHelper.completeId("install:1.21"))
        NotificationHelper.releaseJobIds("install:1.21")
        NotificationHelper.releaseJobIds("install:1.20.1")
    }
}
