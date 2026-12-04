package com.narostudios.launcher

import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.launcher.mods.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ModResolverTest {
    private fun v(id: String, project: String, type: String = "release", date: String = "2024-01-01", mc: String = "1.21.1",
                  loaders: List<String> = listOf("fabric"), deps: List<ModDependency> = emptyList()) =
        ModVersion(id, project, id, id, type, date, listOf(mc), loaders, deps, listOf(ModFile(Hashes(sha512 = "h$id"), "http://x/$id.jar", "$id.jar", true)))

    @Test fun picksNewestReleaseOverNewerBeta() {
        val list = listOf(v("a", "p", date = "2024-01-01"), v("b", "p", date = "2024-05-01"), v("c", "p", type = "beta", date = "2024-09-01"))
        assertEquals("b", ModCompat.pickBest(list, "1.21.1", "fabric")!!.id)
    }

    @Test fun fallsBackToBetaWhenNoRelease() =
        assertEquals("c", ModCompat.pickBest(listOf(v("c", "p", type = "beta")), "1.21.1", "fabric")!!.id)

    @Test fun rejectsWrongGameVersionOrLoader() {
        assertNull(ModCompat.pickBest(listOf(v("a", "p", mc = "1.20.1")), "1.21.1", "fabric"))
        assertNull(ModCompat.pickBest(listOf(v("a", "p", loaders = listOf("forge"))), "1.21.1", "fabric"))
    }

    @Test fun quiltAcceptsFabricMods() = assertEquals("a", ModCompat.pickBest(listOf(v("a", "p")), "1.21.1", "quilt")!!.id)

    @Test fun resolvesRequiredDependenciesTransitively() {
        val lib2 = v("lib2", "P_LIB2")
        val lib1 = v("lib1", "P_LIB1", deps = listOf(ModDependency(projectId = "P_LIB2")))
        val root = v("root", "P_ROOT", deps = listOf(ModDependency(projectId = "P_LIB1"), ModDependency(projectId = "P_OPT", type = "optional")))
        val resolver = ModResolver({ error("no by-id lookups expected") }) { pid -> listOf(lib1, lib2).filter { it.projectId == pid } }
        val plan = runSuspend { resolver.plan(root, "1.21.1", "fabric", emptySet()) }
        assertEquals(listOf("P_ROOT", "P_LIB1", "P_LIB2"), plan.map { it.projectId })
        assertEquals(listOf(false, true, true), plan.map { it.isDependency })
    }

    @Test fun skipsDependenciesAlreadyInstalled() {
        val root = v("root", "P_ROOT", deps = listOf(ModDependency(projectId = "P_LIB1")))
        val resolver = ModResolver({ error("unused") }) { error("must not be queried") }
        val plan = runSuspend { resolver.plan(root, "1.21.1", "fabric", setOf("P_LIB1")) }
        assertEquals(listOf("P_ROOT"), plan.map { it.projectId })
    }

    @Test fun missingCompatibleDependencyFailsWholeInstall() {
        val root = v("root", "P_ROOT", deps = listOf(ModDependency(projectId = "P_GONE")))
        val resolver = ModResolver({ error("unused") }) { emptyList() }
        try { runSuspend { resolver.plan(root, "1.21.1", "fabric", emptySet()) }; fail("expected Unsupported") }
        catch (e: NaroException.Unsupported) { assertTrue(e.message!!.contains("1.21.1")) }
    }

    @Test fun cyclicDependenciesTerminate() {
        val a = v("a", "A", deps = listOf(ModDependency(projectId = "B")))
        val b = v("b", "B", deps = listOf(ModDependency(projectId = "A")))
        val resolver = ModResolver({ error("unused") }) { pid -> listOf(a, b).filter { it.projectId == pid } }
        assertEquals(setOf("A", "B"), runSuspend { resolver.plan(a, "1.21.1", "fabric", emptySet()) }.map { it.projectId }.toSet())
    }

    @Test fun pinnedDependencyVersionMustBeCompatible() {
        val pinned = v("old", "L", mc = "1.19.4")
        val root = v("root", "R", deps = listOf(ModDependency(versionId = "old", projectId = "L")))
        val resolver = ModResolver({ pinned }) { emptyList() }
        try { runSuspend { resolver.plan(root, "1.21.1", "fabric", emptySet()) }; fail("expected Unsupported") } catch (_: NaroException.Unsupported) {}
    }
}
