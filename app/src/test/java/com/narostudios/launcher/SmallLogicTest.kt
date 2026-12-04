package com.narostudios.launcher

import com.narostudios.launcher.core.Hashing
import com.narostudios.launcher.core.SafePath
import com.narostudios.launcher.launcher.accounts.OfflineIdentity
import com.narostudios.launcher.launcher.customization.SkinValidator
import com.narostudios.launcher.launcher.performance.DeviceProfile
import com.narostudios.launcher.launcher.performance.PerformancePreset
import com.narostudios.launcher.launcher.performance.PerformanceProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class SmallLogicTest {
    @Test fun offlineUuidMatchesKnownVanillaValue() {
        assertEquals("b50ad385829d3141a2167e7d7539ba7f", OfflineIdentity.uuidFor("Notch"))
        assertEquals(OfflineIdentity.uuidFor("Steve_01"), OfflineIdentity.uuidFor("Steve_01"))
    }

    @Test fun offlineNameValidation() {
        assertTrue(OfflineIdentity.isValidName("Alex_1"))
        assertFalse(OfflineIdentity.isValidName("ab")); assertFalse(OfflineIdentity.isValidName("has space")); assertFalse(OfflineIdentity.isValidName("x".repeat(17)))
    }

    @Test fun skinAndCapeDimensions() {
        assertEquals(SkinValidator.Kind.SKIN_64x64, SkinValidator.classifySkin(64, 64))
        assertEquals(SkinValidator.Kind.SKIN_64x32_LEGACY, SkinValidator.classifySkin(64, 32))
        assertEquals(SkinValidator.Kind.INVALID, SkinValidator.classifySkin(128, 128))
        assertEquals(SkinValidator.Kind.CAPE_64x32, SkinValidator.classifyCape(128, 64))
        assertEquals(SkinValidator.Kind.CAPE_22x17, SkinValidator.classifyCape(22, 17))
        assertFalse(SkinValidator.uploadable(SkinValidator.Kind.SKIN_64x32_LEGACY))
    }

    @Test fun slimDetectionUsesEmptyArmColumn() {
        assertTrue(SkinValidator.looksSlim { _, _ -> 0 })
        assertFalse(SkinValidator.looksSlim { x, _ -> if (x == 47) 255 else 0 })
    }

    @Test fun optionsMergeKeepsUnrelatedLinesAndReplacesKeys() {
        val existing = "lang:en_us\nrenderDistance:32\nautoJump:false\n"
        val out = PerformanceProfiles.mergeOptions(existing, mapOf("renderDistance" to "8", "maxFps" to "60"))
        val lines = out.lines().filter { it.isNotEmpty() }
        assertTrue("lang:en_us" in lines && "autoJump:false" in lines)
        assertTrue("renderDistance:8" in lines && "renderDistance:32" !in lines && "maxFps:60" in lines)
        assertEquals(1, lines.count { it.startsWith("renderDistance:") })
    }

    @Test fun ramRecommendationIsBoundedAndSteppedAndClamped() {
        val low = DeviceProfile(3_000, 1_000, 8); val high = DeviceProfile(12_000, 6_000, 8)
        assertEquals(1024, PerformanceProfiles.recommendedRamMb(low))
        assertEquals(4096, PerformanceProfiles.recommendedRamMb(high))
        assertEquals(0, PerformanceProfiles.recommendedRamMb(high) % 256)
        assertEquals((12_000 * 0.6).toInt(), PerformanceProfiles.clampRam(99_999, high))
        assertEquals(512, PerformanceProfiles.clampRam(1, high))
        assertEquals(PerformancePreset.POTATO, PerformancePreset.suggestFor(low))
        assertEquals(PerformancePreset.QUALITY, PerformancePreset.suggestFor(high))
    }

    @Test fun java8DoesNotGetModernJvmFlags() {
        assertFalse("-XX:-UsePerfData" in PerformanceProfiles.jvmArgs(8))
        assertTrue("-XX:-UsePerfData" in PerformanceProfiles.jvmArgs(17))
    }

    @Test fun safePathBlocksTraversal() {
        val base = File(System.getProperty("java.io.tmpdir"), "naro-safe-" + System.nanoTime()).apply { mkdirs() }
        assertTrue(SafePath.resolve(base, "a/b.txt").path.startsWith(base.canonicalPath))
        try { SafePath.resolve(base, "../escape"); fail("expected rejection") } catch (_: IllegalArgumentException) {}
        assertEquals("evil.jar", SafePath.fileName("../../evil.jar"))
        try { SafePath.fileName(".."); fail("expected rejection") } catch (_: IllegalArgumentException) {}
    }

    @Test fun hashingMatchesKnownDigests() {
        val f = File.createTempFile("naro", ".txt").apply { writeText("abc"); deleteOnExit() }
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", Hashing.sha1(f))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Hashing.sha256(f))
    }
}
