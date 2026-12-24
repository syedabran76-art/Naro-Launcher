package com.narostudios.launcher

import com.narostudios.launcher.diag.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DiagnosticsLogicTest {
    private fun tmp(): File = File(System.getProperty("java.io.tmpdir"), "naro-diag-" + System.nanoTime()).apply { mkdirs() }

    // ---- log format -------------------------------------------------------------------------------
    @Test fun formatContainsTimestampSeverityComponentMessage() {
        val line = LogFormat.format(LogEntry(0L, Severity.WARNING, "Launch", "hello"))
        assertEquals("1970-01-01T00:00:00.000Z [WARN ] Launch: hello", line)
    }

    @Test fun formatParseRoundTripKeepsMultilineMessageAndStack() {
        val ex = IllegalStateException("boom", RuntimeException("inner"))
        val e = LogEntry(1_700_000_000_123L, Severity.ERROR, "Engine", "line one\nline two", LogFormat.stackTraceOf(ex))
        val back = LogFormat.parse(LogFormat.format(e) + "\n" + LogFormat.format(LogEntry(5L, Severity.INFO, "X", "next"))).also { assertEquals(2, it.size) }
        assertEquals(e.timeMillis, back[0].timeMillis); assertEquals(Severity.ERROR, back[0].severity); assertEquals("Engine", back[0].component)
        assertEquals("line one\nline two", back[0].message)
        assertTrue(back[0].stack!!.startsWith("java.lang.IllegalStateException: boom")); assertTrue(back[0].stack!!.contains("Caused by: java.lang.RuntimeException: inner"))
        assertEquals("next", back[1].message)
    }

    @Test fun unparseableLinesBecomeRawEntries() {
        val r = LogFormat.parse("garbage without header")
        assertEquals("raw", r.single().component)
    }

    // ---- redaction --------------------------------------------------------------------------------
    @Test fun redactorRemovesCredentialsFromCommonShapes() {
        val inputs = listOf(
            "--username Alex --accessToken abc123SECRET --uuid 1",
            "Authorization: Bearer eyJhbGciOi.abcdefghij.klmnopqrst",
            "{\"access_token\":\"SECRETVALUE\",\"refresh_token\":\"OTHERSECRET\"}",
            "url?accessToken=SECRETVALUE&x=1",
            "identityToken=XBL3.0 x=123;SECRETXSTS",
        )
        for (i in inputs) { val o = Redactor.redact(i); assertFalse(o, o.contains("SECRET") || o.contains("eyJhbGciOi")) }
        assertTrue(Redactor.redact("--username Alex").contains("Alex"))
    }

    // ---- rotation ---------------------------------------------------------------------------------
    @Test fun rollingFileRotatesAndKeepsBoundedBackups() {
        val dir = tmp(); val rf = RollingFile(File(dir, "a.log"), 100, 2)
        repeat(20) { rf.append("x".repeat(40) + "\n") }
        val files = rf.allFiles()
        assertTrue(files.size <= 3); assertTrue(files.all { it.length() <= 100 + 41 })
    }

    @Test fun pruneSessionsKeepsNewestAndProtectedOnes() {
        val root = tmp()
        listOf("20260101-000001", "20260101-000002", "20260101-000003", "20260101-000004").forEach { File(root, it).mkdirs(); File(root, "$it/session.log").writeText("data") }
        val deleted = LogRotation.pruneSessions(root, keep = 2, protect = setOf("20260101-000001"))
        assertEquals(listOf("20260101-000002", "20260101-000003"), deleted)
        assertTrue(File(root, "20260101-000001").exists() && File(root, "20260101-000004").exists())
    }

    @Test fun pruneSessionsEnforcesTotalSize() {
        val root = tmp()
        listOf("a1", "a2", "a3").forEach { File(root, it).mkdirs(); File(root, "$it/f").writeBytes(ByteArray(1000)) }
        val deleted = LogRotation.pruneSessions(root, keep = 10, maxTotalBytes = 1500)
        assertEquals(listOf("a1", "a2"), deleted)
    }

    // ---- NaroLog ----------------------------------------------------------------------------------
    @Test fun naroLogWritesRedactedEntriesToLauncherAndSessionFiles() {
        val dir = tmp(); val session = File(dir, "session.log")
        NaroLog.init(dir, "test"); NaroLog.attachSession(session)
        NaroLog.i("Auth", "using --accessToken SUPERSECRET for login")
        NaroLog.e("Engine", "failed", IllegalArgumentException("bad"))
        NaroLog.flush(3000)
        val text = session.readText()
        assertTrue(text.contains("[INFO ] Auth:")); assertFalse(text.contains("SUPERSECRET")); assertTrue(text.contains("IllegalArgumentException: bad"))
        assertTrue(File(dir, "launcher-test.log").readText().contains("Engine: failed"))
        assertTrue(NaroLog.recent(10).any { it.component == "Engine" })
    }

    // ---- stages -----------------------------------------------------------------------------------
    private fun ev(t: Long, s: Stage, st: StageStatus, d: String? = null) = StageEvent(t, s, st, d)

    @Test fun stageEventEncodingRoundTripsAwkwardDetail() {
        val e = ev(42, Stage.START_JVM, StageStatus.FAILED, "a|b\nc\\d")
        assertEquals(e, StageEvent.decode(e.encode())); assertNull(StageEvent.decode("garbage"))
    }

    @Test fun trackerAdvancesAndImpliesEarlierOpenStages() {
        val s = SessionTracker.derive(listOf(
            ev(1, Stage.PREPARE_DIR, StageStatus.STARTED), ev(2, Stage.PREPARE_DIR, StageStatus.COMPLETED),
            ev(3, Stage.CHECK_JAVA, StageStatus.STARTED),
            ev(10, Stage.INIT_NARO_ENGINE, StageStatus.STARTED)))
        assertEquals(StageStatus.COMPLETED, s.stages.first { it.stage == Stage.CHECK_JAVA }.status)
        assertTrue(s.stages.first { it.stage == Stage.CHECK_JAVA }.implied)
        assertEquals(Stage.INIT_NARO_ENGINE, s.current); assertEquals(Stage.CHECK_JAVA, s.lastCompleted)
        assertNull(s.stages.first { it.stage == Stage.START_JVM }.status)
        assertFalse(s.launched)
    }

    @Test fun failureIsReportedAndStopsStallDetection() {
        val s = SessionTracker.derive(listOf(ev(1, Stage.START_JVM, StageStatus.STARTED), ev(2, Stage.START_JVM, StageStatus.FAILED, "no vm")))
        assertEquals(Stage.START_JVM, s.failed!!.stage); assertEquals("no vm", s.failed!!.detail)
        assertNull(SessionTracker.stalled(s, 10_000_000))
    }

    @Test fun stallDetectionUsesPerStageTimeout() {
        val s = SessionTracker.derive(listOf(ev(0, Stage.INIT_NARO_ENGINE, StageStatus.STARTED)))
        assertNull(SessionTracker.stalled(s, Stage.INIT_NARO_ENGINE.timeoutSec * 1000L - 1))
        assertEquals(Stage.INIT_NARO_ENGINE, SessionTracker.stalled(s, Stage.INIT_NARO_ENGINE.timeoutSec * 1000L + 1))
    }

    @Test fun launchedOnlyWhenGameStartedOrWorldLoadedCompleted() {
        val upToMenu = Stage.entries.filter { it.ordinal <= Stage.GAME_STARTED.ordinal }
            .flatMapIndexed { i, st -> listOf(ev(i * 2L, st, StageStatus.STARTED), ev(i * 2L + 1, st, StageStatus.COMPLETED)) }
        assertTrue(SessionTracker.derive(upToMenu).launched)
        assertFalse(SessionTracker.derive(upToMenu.dropLast(1)).launched)
    }

    // ---- analysis ---------------------------------------------------------------------------------
    @Test fun analyzerIdentifiesKnownSignaturesWithEvidence() {
        val c = CrashAnalyzer.analyze(listOf("blah", "Exception in thread \"main\" java.lang.UnsatisfiedLinkError: dlopen failed: library \"libx.so\" not found"))
        assertEquals("Native library failed to load", c.label); assertTrue(c.identified); assertTrue(c.evidence!!.contains("libx.so"))
        assertEquals("JVM heap could not be reserved", CrashAnalyzer.analyze(listOf("Error occurred during initialization of VM\nCould not reserve enough space for object heap")).label)
        assertEquals("Native crash (signal)", CrashAnalyzer.analyze(listOf("F libc: Fatal signal 11 (SIGSEGV), code 1")).label)
    }

    @Test fun analyzerNeverInventsACause() {
        val c = CrashAnalyzer.analyze(listOf("everything fine", "[main/INFO]: nothing special"))
        assertFalse(c.identified); assertEquals("Unknown", c.label)
        assertFalse(CrashAnalyzer.analyze(emptyList()).identified)
    }

    @Test fun stageDetectorRecognisesRealMinecraftLinesOnly() {
        assertEquals(Stage.INIT_MINECRAFT, StageDetector.onLine("[12:00:00] [Render thread/INFO] (Minecraft) Setting user: Alex")!!.stage)
        assertEquals(Stage.INIT_GLFW, StageDetector.onLine("[Render thread/INFO] (Minecraft) Backend library: LWJGL version 3.3.3")!!.stage)
        assertEquals(Stage.INIT_RENDERER, StageDetector.onLine("Created: 1024x512x0 minecraft:textures/atlas/blocks.png-atlas")!!.stage)
        assertEquals(StageStatus.COMPLETED, StageDetector.onLine("Sound engine started")!!.status)
        assertEquals(Stage.WORLD_LOADED, StageDetector.onLine("Starting integrated minecraft server")!!.stage)
        assertEquals(StageStatus.FAILED, StageDetector.onLine("Error occurred during initialization of VM")!!.status)
        assertEquals(Stage.START_JVM, StageDetector.onLine("Error: trying to exec /data/data/com.narostudios.launcher.debug/files/runtimes/java/jre21/bin/java.")!!.stage)
        assertNull(StageDetector.onLine("[main/INFO]: random chatter"))
    }

    // ---- crash report -----------------------------------------------------------------------------
    @Test fun crashReportHasSectionsLastStageUnknownCauseAndNoSecrets() {
        val meta = SessionMeta("s1", 0, "i", "Minecraft 1.21.1", "1.21.1", "1.21.1", "vanilla", null, "offline", "Alex", 21, "0.1.0")
        val state = SessionTracker.derive(listOf(StageEvent(1, Stage.INIT_NARO_ENGINE, StageStatus.COMPLETED), StageEvent(2, Stage.START_JVM, StageStatus.STARTED)))
        val device = DeviceInfo("Acme", "Phone 1", "14", 34, listOf("arm64-v8a"), 8000, 3000, "3.2", "Mali-G78")
        val r = CrashReportBuilder.build(CrashReportInput(meta, state, "Crashed", null, "process died", CauseAnalysis.UNKNOWN, device, "reason=SIGNALED",
            listOf("out line --accessToken TOPSECRET"), listOf("launcher line"), listOf("native line"), emptyList(), null, 0L))
        assertTrue(r.contains("Cause: Unknown (not identified)")); assertTrue(r.contains("Last completed stage: Initializing NARO ENGINE"))
        assertTrue(r.contains("Minecraft: 1.21.1") && r.contains("Profile type: offline") && r.contains("Mali-G78") && r.contains("arm64-v8a"))
        assertFalse(r.contains("TOPSECRET")); assertTrue(r.contains("Game output")); assertTrue(r.contains("Native engine log"))
    }

    @Test fun liveConsoleBufferClassifiesFiltersCapsAndFormats() {
        val buf = com.narostudios.launcher.ui.logs.LiveConsoleBuffer(maxLines = 5)
        buf.append("[main/DEBUG] debug line")
        buf.append("[main/INFO] Environment: authHost='https://authserver.mojang.com'")
        buf.append("[main/WARN] OpenAL warning")
        buf.append("GLFW error 65542: WGL: The driver does not appear to support OpenGL")
        buf.append("A fatal error has been detected by the Java Runtime Environment")
        buf.append("[Render thread/INFO] Sound engine started")

        // Ring buffer cap enforced at 5
        val snap = buf.snapshot()
        assertEquals(5, snap.size)
        assertFalse(snap.any { it.text.contains("debug line") })

        // Severity filter + query
        val errs = buf.filter(Severity.ERROR, "GLFW")
        assertEquals(1, errs.size)
        assertEquals(Severity.ERROR, errs.first().severity)

        val formatted = buf.formatAll(Severity.WARNING, "")
        assertTrue(formatted.contains("[WARN]"))
        assertTrue(formatted.contains("[ERR ]") || formatted.contains("[FATAL]"))
    }

    @Test fun stageDetectorDetectsMainMenuAndInitFailures() {
        assertEquals(Stage.LOADING_MAIN_MENU, StageDetector.onLine("[Render thread/INFO]: OpenAL initialized on device OpenSL ES")!!.stage)
        val mcFail = StageDetector.onLine("Exception in thread \"main\" java.lang.NoClassDefFoundError: com/mojang/blaze3d/platform/Window")!!
        assertEquals(Stage.INIT_MINECRAFT, mcFail.stage)
        assertEquals(StageStatus.FAILED, mcFail.status)

        val glFail = StageDetector.onLine("GLFW error 65544: Failed to create the GLFW window")!!
        assertEquals(Stage.INIT_GLFW, glFail.stage)
        assertEquals(StageStatus.FAILED, glFail.status)

        val eglFail = StageDetector.onLine("eglCreateContext failed: EGL_BAD_CONFIG")!!
        assertEquals(Stage.INIT_RENDERER, eglFail.stage)
        assertEquals(StageStatus.FAILED, eglFail.status)
    }

    @Test fun stdoutWatcherDrainsCompleteLargeStreamOnStop() {
        val log = File(tmp(), "large-stdout.log")
        val lines = (1..3000).map { "Line $it: " + "x".repeat(120) } // > 360 KB
        log.writeText(lines.joinToString("\n") + "\n")

        val received = java.util.Collections.synchronizedList(ArrayList<String>())
        var firstFired = false
        val watcher = StdoutWatcher(log, onLine = { received += it }, onFirstOutput = { firstFired = true })
        watcher.start()
        Thread.sleep(250)
        watcher.stop()

        assertTrue(firstFired)
        assertEquals(3000, received.size)
        assertEquals(lines.last(), received.last())
    }
}
