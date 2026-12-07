package com.narostudios.launcher

import com.narostudios.launcher.launcher.versions.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesAndLibrariesTest {
    private val env = RuleEnvironment()

    @Test fun noRulesMeansAllowed() = assertTrue(Rules.allowed(null, env) && Rules.allowed(emptyList(), env))

    @Test fun osSpecificRuleDoesNotMatchOtherOs() {
        val onlyOsx = listOf(Rule("allow", os = OsRule(name = "osx")))
        assertFalse(Rules.allowed(onlyOsx, env))
        val notOsx = listOf(Rule("allow"), Rule("disallow", os = OsRule(name = "osx")))
        assertTrue(Rules.allowed(notOsx, env))
    }

    @Test fun lastMatchingRuleWins() {
        val rules = listOf(Rule("allow"), Rule("disallow", os = OsRule(name = "linux")))
        assertFalse(Rules.allowed(rules, env))
    }

    @Test fun featureRulesRequireTheFeature() {
        val rules = listOf(Rule("allow", features = mapOf("has_custom_resolution" to true)))
        assertFalse(Rules.allowed(rules, env))
        assertTrue(Rules.allowed(rules, env.copy(features = setOf("has_custom_resolution"))))
    }

    @Test fun mavenPathHandlesClassifierAndExtension() {
        assertEquals("org/ow2/asm/asm/9.7/asm-9.7.jar", LibrarySelector.mavenPath("org.ow2.asm:asm:9.7"))
        assertEquals("g/a/1/a-1-nat.jar", LibrarySelector.mavenPath("g:a:1:nat"))
        assertEquals("g/a/1/a-1.zip", LibrarySelector.mavenPath("g:a:1@zip"))
    }

    private fun lib(name: String, url: String? = "http://x/$name") = Library(
        name, downloads = url?.let { LibraryDownloads(LibraryArtifact(path = LibrarySelector.mavenPath(name), sha1 = "aa", size = 10, url = it)) })

    @Test fun lwjglIsLeftToTheBackend() {
        val v = VersionJson("1", libraries = listOf(lib("org.lwjgl:lwjgl:3.3.3"), lib("com.google.guava:guava:32.1.2")))
        assertEquals(listOf("com.google.guava:guava:32.1.2"), LibrarySelector.select(v, env).map { it.name })
        assertEquals(2, LibrarySelector.select(v, env, backendProvidesLwjgl = false).size)
    }

    @Test fun text2speechJarIsKeptBecauseMinecraftNeedsItAtStartup() {
        val v = VersionJson("1", libraries = listOf(lib("com.mojang:text2speech:1.18.11"), lib("org.lwjgl:lwjgl-glfw:3.3.3")))
        assertEquals(listOf("com.mojang:text2speech:1.18.11"), LibrarySelector.select(v, env).map { it.name })
    }

    @Test fun nativesOnlyLibrariesAreSkipped() {
        val nativesOnly = Library("org.foo:natives:1", downloads = LibraryDownloads(artifact = null, classifiers = mapOf("natives-linux" to LibraryArtifact(url = "u"))))
        assertTrue(LibrarySelector.select(VersionJson("1", libraries = listOf(nativesOnly)), env).isEmpty())
    }

    @Test fun mavenStyleLibraryGetsBaseUrl() {
        val fabric = Library("net.fabricmc:fabric-loader:0.16.9", url = "https://maven.fabricmc.net/")
        val r = LibrarySelector.select(VersionJson("f", libraries = listOf(fabric)), env).single()
        assertEquals("https://maven.fabricmc.net/net/fabricmc/fabric-loader/0.16.9/fabric-loader-0.16.9.jar", r.url)
    }

    @Test fun childLibraryWinsOverParentSameSlot() {
        val parent = VersionJson("1.21", mainClass = "P", libraries = listOf(lib("org.ow2.asm:asm:9.6")))
        val child = VersionJson("fabric-1.21", mainClass = "C", inheritsFrom = "1.21", libraries = listOf(lib("org.ow2.asm:asm:9.7")))
        val merged = VersionMerger.merge(parent, child)
        val picked = LibrarySelector.select(merged, env).single()
        assertEquals("org.ow2.asm:asm:9.7", picked.name)
        assertEquals("C", merged.mainClass)
        assertEquals("fabric-1.21", merged.id)
    }

    @Test fun mergeConcatenatesArgumentsParentFirst() {
        val p = VersionJson("a", arguments = Arguments(game = listOf(Argument(listOf("--p")))), assets = "12")
        val c = VersionJson("b", arguments = Arguments(game = listOf(Argument(listOf("--c")))))
        val m = VersionMerger.merge(p, c)
        assertEquals(listOf("--p", "--c"), m.arguments!!.game.flatMap { it.values })
        assertEquals("12", m.assets)
    }
}
