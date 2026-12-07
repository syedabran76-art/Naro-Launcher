package com.narostudios.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EngineArgsTest {
    private val req = EngineLaunchRequest(
        javaMajor = 21, classpath = listOf("/l/a.jar", "/l/jna-5.14.0.jar", "/v/1.21.1.jar"),
        mainClass = "net.minecraft.client.main.Main",
        jvmArgs = listOf("-Xms512M", "-Xmx2048M", "-Djava.library.path=/x", "-cp", "/ignored:/also", "-Dminecraft.launcher.brand=NARO"),
        gameArgs = listOf("--username", "Alex"), gameDir = File("/g"), logFile = File("/g/log.txt"),
    )

    private fun args(r: EngineLaunchRequest = req) = EngineArgs.build(
        r, File("/jre21"), "/lib/path", "/native", listOf("/lw/a.jar", "/lw/b.jar"), File("/lw/natives"), File("/jna"),
        File("/rt/MioLaunchWrapper.jar"), "/tmp", "14")

    @Test fun startsWithJavaBinaryAndEndsWithWrapperMainClassAndGameArgs() {
        val a = args()
        assertEquals("/jre21/bin/java", a.first())
        assertEquals(listOf("mio.Wrapper", "net.minecraft.client.main.Main", "--username", "Alex"), a.takeLast(4))
    }

    @Test fun classpathIsLwjglThenLibsThenWrapperThenClientJarLast() {
        val a = args(); val cp = a[a.indexOf("-cp") + 1]
        assertEquals("/lw/a.jar:/lw/b.jar:/l/a.jar:/l/jna-5.14.0.jar:/rt/MioLaunchWrapper.jar:/v/1.21.1.jar", cp)
        assertEquals(1, a.count { it == "-cp" })
    }

    @Test fun versionJsonClasspathAndNativePathAreReplacedNotDuplicated() {
        val a = args()
        assertFalse("/ignored:/also" in a)
        assertEquals(1, a.count { it.startsWith("-Djava.library.path=") })
        assertTrue("-Djava.library.path=/lib/path" in a)
        assertTrue("-Xmx2048M" in a && "-Dminecraft.launcher.brand=NARO" in a)
    }

    @Test fun rendererAndLwjglPropertiesPointAtBundledLibraries() {
        val a = args()
        assertTrue("-Dorg.lwjgl.opengl.libname=libgl4es_114.so" in a)
        assertTrue("-Dorg.lwjgl.openal.libname=/native/libopenal.so" in a)
        assertTrue("-Dorg.lwjgl.librarypath=/lw/natives" in a)
        assertTrue("-Dminecraft.client.jar=/v/1.21.1.jar" in a)
    }

    @Test fun addExportsOnlyForJava9Plus() {
        assertTrue(listOf("--add-exports", "net.minecraft.client.main/net.minecraft.client.main=ALL-UNNAMED").let { args().containsAll(it) })
        assertFalse("--add-exports" in args(req.copy(javaMajor = 8)))
    }

    @Test fun javaSelectionPicksSmallestSatisfyingAndNeverDowngrades() {
        assertEquals(8, JavaSelect.resolve(listOf(21, 8, 17), 8))
        assertEquals(17, JavaSelect.resolve(listOf(8, 17, 21), 16))
        assertEquals(21, JavaSelect.resolve(listOf(8, 17, 21), 21))
        org.junit.Assert.assertNull(JavaSelect.resolve(listOf(8, 17, 21), 25))
    }
}
