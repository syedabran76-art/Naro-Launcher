package com.narostudios.launcher

import com.narostudios.launcher.launcher.BackupManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupManagerTest {
    private fun tmp() = File(System.getProperty("java.io.tmpdir"), "naro-bk-" + System.nanoTime()).apply { mkdirs() }

    @Test fun backupAndRestoreRoundTripWithoutOverwriting() {
        val a = tmp(); File(a, "saves/W1").mkdirs(); File(a, "saves/W1/level.dat").writeText("one"); File(a, "options.txt").writeText("x")
        val out = ByteArrayOutputStream()
        assertEquals(1, BackupManager.backup(a, listOf("saves"), out))
        val b = tmp(); File(b, "saves/W1").mkdirs(); File(b, "saves/W1/level.dat").writeText("existing")
        val r = BackupManager.restore(b, listOf("saves"), out.toByteArray().inputStream())
        assertEquals(0, r.files); assertEquals(1, r.skippedExisting)
        assertEquals("existing", File(b, "saves/W1/level.dat").readText())
        val c = tmp(); val r2 = BackupManager.restore(c, listOf("saves"), out.toByteArray().inputStream())
        assertEquals(1, r2.files); assertEquals("one", File(c, "saves/W1/level.dat").readText())
    }

    @Test fun restoreRejectsTraversalAndOutOfScopeEntries() {
        val bytes = ByteArrayOutputStream().also { bo -> ZipOutputStream(bo).use { z ->
            for (n in listOf("saves/ok.txt", "../escape.txt", "saves/../../escape2.txt", "mods/evil.jar", "/abs.txt")) { z.putNextEntry(ZipEntry(n)); z.write(1); z.closeEntry() } } }.toByteArray()
        val base = tmp(); val r = BackupManager.restore(base, listOf("saves"), bytes.inputStream())
        assertEquals(1, r.files); assertEquals(4, r.rejected)
        assertTrue(File(base, "saves/ok.txt").exists()); assertFalse(File(base.parentFile, "escape.txt").exists()); assertFalse(File(base, "mods/evil.jar").exists())
    }
}
