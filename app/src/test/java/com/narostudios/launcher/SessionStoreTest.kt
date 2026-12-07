package com.narostudios.launcher

import com.narostudios.launcher.diag.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Needs the real kotlinx.serialization runtime (runs under Gradle). */
class SessionStoreTest {
    private fun store() = SessionStore(File(System.getProperty("java.io.tmpdir"), "naro-ss-" + System.nanoTime()))
    private fun newMeta(s: SessionStore) = s.create { id -> SessionMeta(id, System.currentTimeMillis(), "i", "Minecraft 1.21.1", "1.21.1", "1.21.1", "vanilla", null, "offline", "Alex", 21, "0.1") }

    @Test fun createRecordsMetaStagesAndResultFirstWriterWins() {
        val s = store(); val m = newMeta(s)
        s.appendStage(m.id, Stage.PREPARE_DIR, StageStatus.STARTED); s.appendStage(m.id, Stage.PREPARE_DIR, StageStatus.COMPLETED, "ok")
        assertEquals(Stage.PREPARE_DIR, s.state(m.id).lastCompleted)
        assertTrue(s.writeResult(m.id, SessionResult(1, "SUCCESS", 0, null, "x", null)))
        assertFalse(s.writeResult(m.id, SessionResult(2, "CRASHED", null, "later guess", "x", null)))
        assertEquals("SUCCESS", s.result(m.id)!!.status)
        val sum = s.list().single(); assertEquals(SessionStatus.SUCCESS, sum.status); assertNotNull(sum.meta)
    }

    @Test fun sessionWithoutResultIsRunningAndStageDetailIsRedacted() {
        val s = store(); val m = newMeta(s)
        s.appendStage(m.id, Stage.START_JVM, StageStatus.FAILED, "args --accessToken SECRET123 failed")
        assertEquals(SessionStatus.RUNNING, s.list().single().status)
        assertFalse(s.events(m.id).single().detail!!.contains("SECRET123"))
    }

    @Test fun clearAllKeepsProtectedSessions() {
        val s = store(); val a = newMeta(s); Thread.sleep(5); val b = newMeta(s)
        s.clearAll(protect = setOf(b.id)); assertEquals(listOf(b.id), s.list().map { it.id })
    }
}
