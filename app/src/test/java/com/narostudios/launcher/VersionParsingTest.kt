package com.narostudios.launcher

import com.narostudios.launcher.launcher.versions.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Requires the real kotlinx.serialization runtime (runs under Gradle, not in the stub harness). */
class VersionParsingTest {
    private val modernJson = """
    { "id": "1.21.1", "type": "release", "mainClass": "net.minecraft.client.main.Main",
      "javaVersion": { "component": "java-runtime-delta", "majorVersion": 21 },
      "assetIndex": { "id": "17", "sha1": "abc", "size": 1, "totalSize": 2, "url": "https://x/17.json" },
      "downloads": { "client": { "sha1": "def", "size": 5, "url": "https://x/client.jar" } },
      "unknownFutureField": { "ignored": true },
      "arguments": {
        "game": [ "--username", "${'$'}{auth_player_name}",
                  { "rules": [ { "action": "allow", "features": { "has_custom_resolution": true } } ],
                    "value": [ "--width", "${'$'}{resolution_width}" ] } ],
        "jvm": [ { "rules": [ { "action": "allow", "os": { "name": "osx" } } ], "value": "-XstartOnFirstThread" }, "-cp", "${'$'}{classpath}" ] },
      "libraries": [
        { "name": "com.google.guava:guava:32.1.2-jre",
          "downloads": { "artifact": { "path": "com/google/guava/guava/32.1.2-jre/guava-32.1.2-jre.jar", "sha1": "aa", "size": 3, "url": "https://x/guava.jar" } } },
        { "name": "org.lwjgl:lwjgl:3.3.3:natives-linux", "rules": [ { "action": "allow", "os": { "name": "linux" } } ],
          "downloads": { "artifact": { "path": "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar", "sha1": "bb", "size": 4, "url": "https://x/l.jar" } } } ] }
    """.trimIndent()

    @Test fun parsesStringAndObjectArguments() {
        val v = NaroJson.decodeFromString(VersionJson.serializer(), modernJson)
        assertEquals(21, v.javaVersion!!.majorVersion)
        val game = v.arguments!!.game
        assertEquals(listOf("--username"), game[0].values)
        assertEquals(listOf("--width", "\${resolution_width}"), game[2].values)
        assertEquals("allow", game[2].rules.single().action)
        assertEquals(true, game[2].rules.single().features!!["has_custom_resolution"])
        assertEquals("osx", v.arguments!!.jvm[0].rules.single().os!!.name)
    }

    @Test fun parsedVersionFeedsLibrarySelection() {
        val v = NaroJson.decodeFromString(VersionJson.serializer(), modernJson)
        assertEquals(listOf("com.google.guava:guava:32.1.2-jre"), LibrarySelector.select(v, RuleEnvironment()).map { it.name })
    }

    @Test fun parsesManifest() {
        val m = NaroJson.decodeFromString(VersionManifest.serializer(),
            """{"latest":{"release":"1.21.1","snapshot":"24w40a"},"versions":[{"id":"1.21.1","type":"release","url":"https://x","time":"t","releaseTime":"2024-08-08T12:24:45+00:00","sha1":"s","complianceLevel":1}]}""")
        assertEquals("1.21.1", m.latest.release); assertEquals("s", m.versions.single().sha1)
    }

    @Test fun parsesAssetIndexAndFabricProfile() {
        val a = NaroJson.decodeFromString(AssetIndex.serializer(), """{"objects":{"icons/a.png":{"hash":"ab12","size":10}}}""")
        assertEquals("ab12", a.objects.getValue("icons/a.png").hash); assertEquals(false, a.virtual)
        val p = NaroJson.decodeFromString(VersionJson.serializer(),
            """{"id":"fabric-loader-0.16.9-1.21.1","inheritsFrom":"1.21.1","mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient",
               "arguments":{"game":[],"jvm":["-DFabricMcEmu= net.minecraft.client.main.Main "]},
               "libraries":[{"name":"net.fabricmc:fabric-loader:0.16.9","url":"https://maven.fabricmc.net/","sha1":"zz","size":9}]}""")
        assertEquals("1.21.1", p.inheritsFrom); assertNull(p.minecraftArguments)
        assertTrue(p.libraries.single().url!!.startsWith("https://maven.fabricmc.net"))
    }
}
