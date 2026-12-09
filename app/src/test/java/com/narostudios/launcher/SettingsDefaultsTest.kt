package com.narostudios.launcher

import com.narostudios.launcher.data.settings.AppSettings
import com.narostudios.launcher.data.settings.DownloadConcurrency
import com.narostudios.launcher.data.settings.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsDefaultsTest {
    @Test
    fun defaultsAreSafe() {
        val s = AppSettings()
        assertEquals(ThemeMode.DARK, s.themeMode)
        assertEquals(DownloadConcurrency.BALANCED, s.downloadConcurrency)
        assertTrue(s.wifiOnlyDownloads)
        assertTrue(s.notificationsEnabled)
        assertTrue(s.confirmDeleteInstall)
        assertEquals(3, s.downloadRetries)
        assertEquals(0, s.globalRamMb)
    }

    @Test
    fun concurrencyWorkers() {
        assertEquals(2, DownloadConcurrency.LOW.workers)
        assertEquals(4, DownloadConcurrency.BALANCED.workers)
        assertEquals(8, DownloadConcurrency.HIGH.workers)
        assertEquals(0, DownloadConcurrency.AUTO.workers)
    }
}
