package com.narostudios.engine

import com.narostudios.engine.core.CompatibilityAdvisor
import com.narostudios.engine.core.EngineBlockReason
import com.narostudios.engine.core.EngineException
import com.narostudios.engine.core.LoaderSupportLevel
import com.narostudios.engine.downloader.ParallelDownloader
import com.narostudios.engine.launch.JvmArgBuilder
import com.narostudios.engine.launch.LaunchPlan
import com.narostudios.engine.natives.NativeLibraryManager
import com.narostudios.engine.rendering.RendererBackend
import com.narostudios.engine.rendering.RendererCatalog
import com.narostudios.engine.rendering.RendererManager
import com.narostudios.engine.rendering.RendererStatus
import com.narostudios.engine.storage.EnginePaths
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RendererAndExecutionTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun newPaths(): EnginePaths = EnginePaths(tmp.newFolder("files"), tmp.newFolder("cache"))

    private fun elfBytes(is64Bit: Boolean = true, machine: Int = 183): ByteArray {
        val bytes = ByteArray(64)
        bytes[0] = 0x7F
        bytes[1] = 'E'.code.toByte()
        bytes[2] = 'L'.code.toByte()
        bytes[3] = 'F'.code.toByte()
        bytes[4] = if (is64Bit) 2 else 1
        bytes[5] = 1
        bytes[18] = (machine and 0xFF).toByte()
        bytes[19] = ((machine ushr 8) and 0xFF).toByte()
        return bytes
    }

    private fun apkWithLib(entryPath: String, data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            zip.putNextEntry(ZipEntry(entryPath))
            zip.write(data)
            zip.closeEntry()
        }
        return bos.toByteArray()
    }

    @Test
    fun mobileGluesIsDefaultAndCatalogEntryIsVerified() {
        assertEquals(RendererBackend.MOBILEGLUES, RendererBackend.DEFAULT)
        assertEquals(RendererBackend.MOBILEGLUES, RendererBackend.fromId(null))
        assertEquals(RendererBackend.MOBILEGLUES, RendererBackend.fromId("unknown_renderer"))
        assertEquals(RendererBackend.GLES_TRANSLATION, RendererBackend.fromId("gles_translation"))

        val mg = RendererCatalog.forBackend(RendererBackend.MOBILEGLUES)
        assertNotNull(mg)
        assertEquals("2.0.1.1", mg!!.releaseVersion)
        assertEquals("LGPL-2.1", mg.license)
        assertEquals("libmobileglues.so", mg.targetLibName)
        assertEquals("lib/arm64-v8a/libmobileglues.so", mg.archiveEntryPath)
        assertEquals(64, mg.sha256.length)
        assertTrue(mg.downloadUrl.startsWith("https://github.com/MobileGL-Dev/MobileGlues-release/"))
    }

    @Test
    fun rendererEnvVarsMatchEachBackend() {
        val mg = RendererCatalog.envFor(RendererBackend.MOBILEGLUES, "libmobileglues.so")
        assertEquals("3", mg["LIBGL_ES"])
        assertEquals("libmobileglues.so", mg["NARO_GL_LIB"])

        val gl4es = RendererCatalog.envFor(RendererBackend.GLES_TRANSLATION, "libgl4es.so")
        assertEquals("2", gl4es["LIBGL_ES"])
        assertEquals("1", gl4es["LIBGL_NORMALIZE"])

        val angle = RendererCatalog.envFor(RendererBackend.ANGLE_GLES3, "libGLESv2_angle.so")
        assertEquals("android", angle["EGL_PLATFORM"])
    }

    @Test
    fun rendererManagerImportsApkRejectsWrongArchPreservesOnFailedUpdateAndRemoves() = runTest {
        val paths = newPaths()
        val mgr = RendererManager(paths, ParallelDownloader(OkHttpClient()))

        // Initially missing
        assertTrue(mgr.inspect(RendererBackend.MOBILEGLUES) is RendererStatus.Missing)

        // Import valid ARM64 libmobileglues.so from APK archive
        val apk = apkWithLib("lib/arm64-v8a/libmobileglues.so", elfBytes(machine = 183))
        val ready = mgr.importLibrary(RendererBackend.MOBILEGLUES, ByteArrayInputStream(apk))
        assertEquals("libmobileglues.so", ready.file.name)
        assertTrue(mgr.inspect(RendererBackend.MOBILEGLUES) is RendererStatus.Ready)

        // Failed update with x86_64 must reject AND preserve existing healthy ARM64 lib
        var rejected = false
        try {
            mgr.importLibrary(RendererBackend.MOBILEGLUES, ByteArrayInputStream(elfBytes(machine = 62)))
        } catch (e: EngineException.Blocked) {
            rejected = e.reason == EngineBlockReason.INCOMPATIBLE_ARCHITECTURE
        }
        assertTrue("Expected x86_64 renderer import to be rejected", rejected)
        assertTrue(mgr.inspect(RendererBackend.MOBILEGLUES) is RendererStatus.Ready)

        // Remove leaves other dirs untouched
        assertTrue(mgr.remove(RendererBackend.MOBILEGLUES))
        assertFalse(mgr.remove(RendererBackend.MOBILEGLUES))
        assertTrue(mgr.inspect(RendererBackend.MOBILEGLUES) is RendererStatus.Missing)
    }

    @Test
    fun nativeAuditRequiresAllMc121LwjglJarsAndArm64Natives() {
        val paths = newPaths().apply { ensureBaseDirs() }
        val appLibDir = tmp.newFolder("appLibs")
        File(appLibDir, "libpojavexec.so").writeBytes(elfBytes(machine = 183))
        File(appLibDir, "libexithook.so").writeBytes(elfBytes(machine = 183))
        val incompleteBridge = NativeLibraryManager.auditDirs(
            searchDirs = listOf(appLibDir, paths.nativesDir),
            userNatives = paths.nativesDir,
            lwjglDir = paths.lwjglDir,
            preferredRenderer = RendererBackend.MOBILEGLUES,
        )
        assertFalse(incompleteBridge.engineBridgePresent)
        assertEquals(listOf("libpojavexec_awt.so", "libbytehook.so"), incompleteBridge.missingBridgeLibs)

        File(appLibDir, "libpojavexec_awt.so").writeBytes(elfBytes(machine = 183))
        File(appLibDir, "libbytehook.so").writeBytes(elfBytes(machine = 183))
        File(paths.nativesDir, "libmobileglues.so").writeBytes(elfBytes(machine = 183))
        File(paths.nativesDir, "bad_x86.so").writeBytes(elfBytes(machine = 62))
        File(paths.lwjglDir, "lwjgl.jar").writeBytes("jar".toByteArray())
        File(paths.nativesDir, "liblwjgl.so").writeBytes(elfBytes(machine = 183))

        // Only lwjgl.jar + liblwjgl.so is NOT complete for MC 1.21
        val partial = NativeLibraryManager.auditDirs(
            searchDirs = listOf(appLibDir, paths.nativesDir),
            userNatives = paths.nativesDir,
            lwjglDir = paths.lwjglDir,
            preferredRenderer = RendererBackend.MOBILEGLUES,
        )
        assertTrue(partial.engineBridgePresent)
        assertTrue(partial.missingBridgeLibs.isEmpty())
        assertNotNull(partial.glTranslationLib)
        assertTrue(partial.hasLwjglCoreNative)
        assertFalse(partial.hasLwjglComplete)
        assertFalse(partial.canLaunchMinecraftGraphics)
        assertTrue(partial.missingLwjglJars.contains("lwjgl-3.3.3-merged-modules.jar"))
        assertTrue(partial.missingLwjglNatives.contains("liblwjgl_opengl.so"))
        assertEquals(listOf("bad_x86.so (x86_64)"), partial.rejectedNonArm64)

        // Wrong renderer selected (GL4ES) must report missing even though MobileGlues is present
        val wrongRenderer = NativeLibraryManager.auditDirs(
            searchDirs = listOf(appLibDir, paths.nativesDir),
            userNatives = paths.nativesDir,
            lwjglDir = paths.lwjglDir,
            preferredRenderer = RendererBackend.GLES_TRANSLATION,
        )
        assertNull(wrongRenderer.glTranslationLib)

        // Populate all MC 1.21 required JARs + ARM64 natives + OpenAL
        com.narostudios.engine.natives.LwjglCatalog.requiredMc121Jars.forEach {
            File(paths.lwjglDir, it).writeBytes("jar".toByteArray())
        }
        com.narostudios.engine.natives.LwjglCatalog.requiredMc121Natives.forEach {
            File(paths.nativesDir, it).writeBytes(elfBytes(machine = 183))
        }
        File(paths.nativesDir, "libopenal.so").writeBytes(elfBytes(machine = 183))
        val complete = NativeLibraryManager.auditDirs(
            searchDirs = listOf(appLibDir, paths.nativesDir),
            userNatives = paths.nativesDir,
            lwjglDir = paths.lwjglDir,
            preferredRenderer = RendererBackend.MOBILEGLUES,
        )
        assertTrue(complete.hasLwjglComplete)
        assertTrue(complete.canLaunchMinecraftGraphics)
        assertTrue(complete.missingLwjglJars.isEmpty())
        assertTrue(complete.missingLwjglNatives.isEmpty())
        assertNotNull(complete.openAlLib)
    }

    @Test
    fun lwjglCatalogAndManagerInspectStates() {
        val paths = newPaths().apply { ensureBaseDirs() }
        val mgr = com.narostudios.engine.natives.LwjglManager(paths)
        assertEquals(8, com.narostudios.engine.natives.LwjglCatalog.jars.size)
        assertEquals(8, com.narostudios.engine.natives.LwjglCatalog.natives.size)
        assertTrue(com.narostudios.engine.natives.LwjglCatalog.jars.all { it.sha256.length == 64 && it.sizeBytes > 0L })
        assertTrue(com.narostudios.engine.natives.LwjglCatalog.natives.all { it.sha256.length == 64 })

        assertTrue(mgr.inspect() is com.narostudios.engine.natives.LwjglBundleStatus.Missing)

        File(paths.lwjglDir, "lwjgl.jar").writeBytes("jar".toByteArray())
        val inc = mgr.inspect()
        assertTrue(inc is com.narostudios.engine.natives.LwjglBundleStatus.Incomplete)

        com.narostudios.engine.natives.LwjglCatalog.requiredMc121Jars.forEach {
            File(paths.lwjglDir, it).writeBytes("jar".toByteArray())
        }
        com.narostudios.engine.natives.LwjglCatalog.requiredMc121Natives.forEach {
            File(paths.nativesDir, it).writeBytes(elfBytes(machine = 183))
        }
        val ready = mgr.inspect()
        assertTrue(ready is com.narostudios.engine.natives.LwjglBundleStatus.Ready)
    }

    @Test
    fun compatibilityAdvisorReportsHonestLoaderAndRuntimeRecommendations() {
        val mc121 = CompatibilityAdvisor.assess("1.21", "vanilla", 21)
        assertEquals(21, mc121.recommendedJavaMajor)
        assertEquals(RendererBackend.MOBILEGLUES, mc121.recommendedRenderer)
        assertEquals(LoaderSupportLevel.SUPPORTED_PIPELINE, mc121.supportLevel)

        val mc112 = CompatibilityAdvisor.assess("1.12.2", "vanilla", 8)
        assertEquals(8, mc112.recommendedJavaMajor)
        assertEquals(RendererBackend.GLES_TRANSLATION, mc112.recommendedRenderer)

        val fabric = CompatibilityAdvisor.assess("1.20.4", "fabric", 17)
        assertEquals(17, fabric.recommendedJavaMajor)
        assertEquals(LoaderSupportLevel.SUPPORTED_PIPELINE, fabric.supportLevel)

        val forge = CompatibilityAdvisor.assess("1.20.1", "forge", 17)
        assertEquals(LoaderSupportLevel.INSTALLER_PENDING, forge.supportLevel)
    }

    @Test
    fun jvmArgBuilderSetsLwjglLibraryPathAndRendererWithoutSpuriousExports() {
        val plan = LaunchPlan(
            javaMajor = 21,
            mainClass = "net.minecraft.client.main.Main",
            jvmArgs = listOf("-Xmx2048M", "-Djava.library.path=/old/path", "-cp", "/old/cp"),
            gameArgs = listOf("--version", "1.21"),
            classpath = listOf("/libs/a.jar", "/versions/1.21/1.21.jar"),
            unresolvedVariables = emptySet(),
            renderer = RendererBackend.MOBILEGLUES,
            javaOverride = 21,
        )
        val argv = JvmArgBuilder.buildFinalArgv(
            plan = plan,
            javaHome = File("/runtimes/jre21"),
            libraryPath = "/runtimes/natives:/app/lib/arm64",
            tmpDir = "/cache",
            gameDir = File("/game"),
            osVersion = "16",
            lwjglJars = listOf("/runtimes/lwjgl/lwjgl.jar"),
            glLibName = "libmobileglues.so",
            openAlLibPath = "/runtimes/natives/libopenal.so",
        )
        assertTrue(argv.contains("-Dorg.lwjgl.opengl.libname=libmobileglues.so"))
        assertTrue(argv.contains("-Dorg.lwjgl.openal.libname=/runtimes/natives/libopenal.so"))
        assertTrue(argv.contains("-Dorg.lwjgl.librarypath=/runtimes/natives:/app/lib/arm64"))
        assertTrue(argv.contains("-Dnaro.renderer=mobileglues"))
        assertFalse(argv.contains("-Djava.library.path=/old/path"))
        assertFalse(argv.contains("--add-exports"))

        val cpIdx = argv.indexOf("-cp")
        assertTrue(cpIdx > 0)
        assertEquals("/runtimes/lwjgl/lwjgl.jar:/libs/a.jar:/versions/1.21/1.21.jar", argv[cpIdx + 1])
    }

    @Test
    fun fclZalithPluginMetadataParsesGlEglDlopenAndEnv() {
        val nativeDir = File(tmp.root, "apk-plugin/lib/arm64").apply { mkdirs() }
        val arm64Elf = fakeArm64Elf()
        File(nativeDir, "libOSMesa.so").writeBytes(arm64Elf)

        val parsed = com.narostudios.engine.rendering.RendererPluginScanner.parseMetadata(
            packageName = "com.example.zinkplugin",
            appName = "Kopper Zink",
            rendererSpec = "zink:libOSMesa.so:/libEGL_mesa.so",
            description = "Kopper Zink (Vulkan)",
            pojavEnv = "POJAV_RENDERER=mesa_zink:LIBGL_ES=3:MESA_LOADER_DRIVER_OVERRIDE=zink:LIB_MESA_NAME=libOSMesa.so:DLOPEN=libc++_shared.so,libgallium_dri.so",
            nativeLibraryDir = nativeDir,
            minMcVersion = "1.17",
            maxMcVersion = "1.21.4",
        )
        assertNotNull(parsed)
        assertEquals("apk:com.example.zinkplugin", parsed!!.id)
        assertEquals("libOSMesa.so", parsed.glLibName)
        assertEquals(File(nativeDir, "libEGL_mesa.so").absolutePath, parsed.eglLibName)
        assertEquals(listOf("libc++_shared.so", "libgallium_dri.so"), parsed.dlopenLibs)
        assertEquals("3", parsed.env["LIBGL_ES"])
        assertEquals("zink", parsed.env["MESA_LOADER_DRIVER_OVERRIDE"])
        assertEquals(File(nativeDir, "libOSMesa.so").absolutePath, parsed.env["LIB_MESA_NAME"])
        assertEquals("1.17", parsed.minMcVersion)
        assertEquals("1.21.4", parsed.maxMcVersion)
    }

    @Test
    fun importAnyRendererSupportsArbitraryMultiLibBundleAndResolveForLaunch() = kotlinx.coroutines.runBlocking {
        val paths = EnginePaths(tmp.newFolder("files"), tmp.newFolder("cache"))
        val manager = RendererManager(paths)
        val arm64Elf = fakeArm64Elf()

        val zipBytes = java.io.ByteArrayOutputStream().apply {
            java.util.zip.ZipOutputStream(this).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("lib/arm64-v8a/libnggl4es.so"))
                zos.write(arm64Elf)
                zos.closeEntry()
                zos.putNextEntry(java.util.zip.ZipEntry("lib/arm64-v8a/libEGL_ng.so"))
                zos.write(arm64Elf)
                zos.closeEntry()
                zos.putNextEntry(java.util.zip.ZipEntry("lib/arm64-v8a/libc++_shared.so"))
                zos.write(arm64Elf)
                zos.closeEntry()
            }
        }.toByteArray()

        val manifest = manager.importAnyRenderer(
            input = java.io.ByteArrayInputStream(zipBytes),
            fileNameHint = "NGGL4ES-Plugin.apk",
        )
        assertEquals("custom:nggl4es-plugin", manifest.id)
        assertEquals("libnggl4es.so", manifest.glLibName)
        assertEquals("libEGL_ng.so", manifest.eglLibName)
        assertEquals(listOf("libc++_shared.so"), manifest.dlopenLibs)

        val listed = manager.listAllRenderers().firstOrNull { it.id == manifest.id }
        assertNotNull(listed)
        assertTrue(listed!!.ready)
        assertTrue(listed.canRemove)

        val resolved = manager.resolveForLaunch(manifest.id)
        assertEquals("libnggl4es.so", resolved.glLibFile.name)
        assertEquals("libEGL_ng.so", resolved.eglLibFile?.name)
        assertEquals(listOf("libc++_shared.so"), resolved.dlopenLibs)

        assertTrue(manager.removeImportedPlugin(manifest.id))
        assertNull(manager.listAllRenderers().firstOrNull { it.id == manifest.id })
    }

    @Test
    fun bundledGl4esAndAngleAreDiscoveredAndResolvedFromJniLibs() {
        val jniLibsDir = listOf(
            File("src/main/jniLibs/arm64-v8a"),
            File("naro-engine/src/main/jniLibs/arm64-v8a"),
        ).firstOrNull { it.isDirectory }
        assertNotNull("Expected bundled arm64-v8a jniLibs directory to exist", jniLibsDir)

        val manager = RendererManager(newPaths())
        val all = manager.listAllRenderers(appNativeDir = jniLibsDir)

        val gl4es = all.firstOrNull { it.backend == RendererBackend.GLES_TRANSLATION }
        assertNotNull(gl4es)
        assertTrue(gl4es!!.ready)
        assertEquals("ready (bundled)", gl4es.statusLabel)
        assertEquals("libgl4es_114.so", gl4es.glLibName)
        assertFalse(gl4es.canRemove)

        val angle = all.firstOrNull { it.backend == RendererBackend.ANGLE_GLES3 }
        assertNotNull(angle)
        assertTrue(angle!!.ready)
        assertEquals("ready (bundled)", angle.statusLabel)
        assertEquals("libGLESv2_angle.so", angle.glLibName)
        assertEquals("libEGL_angle.so", angle.eglLibName)
        assertFalse(angle.canRemove)

        val resolvedGl4es = manager.resolveForLaunch(RendererBackend.GLES_TRANSLATION.id, appNativeDir = jniLibsDir)
        assertEquals("libgl4es_114.so", resolvedGl4es.glLibFile.name)
        assertNull(resolvedGl4es.eglLibFile)
        assertEquals(listOf("libshaderconv.so"), resolvedGl4es.dlopenLibs)

        val resolvedAngle = manager.resolveForLaunch(RendererBackend.ANGLE_GLES3.id, appNativeDir = jniLibsDir)
        assertEquals("libGLESv2_angle.so", resolvedAngle.glLibFile.name)
        assertEquals("libEGL_angle.so", resolvedAngle.eglLibFile?.name)
    }

    private fun fakeArm64Elf(): ByteArray = ByteArray(64).apply {
        this[0] = 0x7f
        this[1] = 'E'.code.toByte()
        this[2] = 'L'.code.toByte()
        this[3] = 'F'.code.toByte()
        this[4] = 2 // ELFCLASS64
        this[5] = 1 // ELFDATA2LSB
        this[6] = 1 // EV_CURRENT
        this[18] = 0xB7.toByte() // EM_AARCH64
        this[19] = 0x00
    }
}
