package com.narostudios.engine

import com.narostudios.engine.assets.AssetManager
import com.narostudios.engine.core.ElfInspector
import com.narostudios.engine.core.Hashing
import com.narostudios.engine.downloader.ChecksumSpec
import com.narostudios.engine.downloader.ParallelDownloader
import com.narostudios.engine.launch.LaunchContext
import com.narostudios.engine.launch.LaunchPlanBuilder
import com.narostudios.engine.libraries.LibraryResolver
import com.narostudios.engine.natives.LwjglCatalog
import com.narostudios.engine.natives.NativeLibraryManager
import com.narostudios.engine.runtime.JavaRuntimeManager
import com.narostudios.engine.runtime.JavaRuntimeStatus
import com.narostudios.engine.storage.EnginePaths
import com.narostudios.engine.versions.AssetIndex
import com.narostudios.engine.versions.AssetObject
import com.narostudios.engine.versions.EngineJson
import com.narostudios.engine.versions.RuleEnvironment
import com.narostudios.engine.versions.VersionManager
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.system.measureNanoTime

/**
 * Phase 2 reproducible baseline benchmark suite for naro-engine.
 * Measures cold/warm launch prep, Java 8/17/21 runtime inspection, ELF/native auditing,
 * asset verification with duplicate hashes, and downloader throughput + allocations.
 *
 * NOTE: Host-JVM measurements complement (and do not replace) on-device AndroidX Microbenchmark
 * and `:game` process instrumentation on physical ARM64 hardware (OPPO CPH2823).
 */
class EngineBaselineBenchmarkTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun arm64Elf(sizeBytes: Int = 4096): ByteArray = ByteArray(sizeBytes).apply {
        this[0] = 0x7F
        this[1] = 'E'.code.toByte()
        this[2] = 'L'.code.toByte()
        this[3] = 'F'.code.toByte()
        this[4] = 2 // ELF64
        this[5] = 1 // LSB
        this[18] = 183.toByte() // EM_AARCH64
        this[19] = 0
    }

    private fun statsMs(samplesNs: List<Long>): String {
        val sorted = samplesNs.sorted()
        val medianMs = sorted[sorted.size / 2] / 1_000_000.0
        val p95Ms = sorted[((sorted.size - 1) * 0.95).toInt()] / 1_000_000.0
        val minMs = sorted.first() / 1_000_000.0
        return String.format("min=%.2f ms, median=%.2f ms, p95=%.2f ms", minMs, medianMs, p95Ms)
    }

    private fun threadAllocatedBytes(): Long = runCatching {
        val mf = Class.forName("java.lang.management.ManagementFactory")
        val bean = mf.getMethod("getThreadMXBean").invoke(null) ?: return -1L
        val sunIfc = Class.forName("com.sun.management.ThreadMXBean")
        val getAllIds = Class.forName("java.lang.management.ThreadMXBean").getMethod("getAllThreadIds")
        val getBytes = sunIfc.getMethod("getThreadAllocatedBytes", LongArray::class.java)
        val ids = getAllIds.invoke(bean) as LongArray
        val bytes = getBytes.invoke(bean, ids) as LongArray
        bytes.filter { it > 0L }.sum()
    }.getOrDefault(-1L)

    private fun createMockJre(paths: EnginePaths, major: Int, fileCount: Int = 280): File {
        val home = paths.javaHome(major).apply { mkdirs() }
        val elf = arm64Elf()
        val (libJvmRel, libJliRel, libJavaRel) = when (major) {
            8 -> Triple("jre/lib/aarch64/server/libjvm.so", "lib/aarch64/jli/libjli.so", "jre/lib/aarch64/libjava.so")
            else -> Triple("lib/server/libjvm.so", "lib/jli/libjli.so", "lib/libjava.so")
        }
        for (rel in listOf(libJvmRel, libJliRel, libJavaRel)) {
            File(home, rel).apply { parentFile?.mkdirs(); writeBytes(elf) }
        }
        val verString = if (major == 8) "1.8.0_412" else "$major.0.4"
        File(home, "release").writeText("JAVA_VERSION=\"$verString\"\nOS_ARCH=\"aarch64\"\n")
        // Populate realistic JRE tree files (conf, lib, modules, etc.)
        repeat(fileCount) { idx ->
            val sub = if (idx % 5 == 0) "lib/ext" else if (idx % 3 == 0) "conf/security" else "lib"
            File(home, "$sub/file_$idx.dat").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(64))
            }
        }
        return home
    }

    @Test
    fun benchmarkAllEngineSubsystems() = runBlocking {
        val paths = EnginePaths(tmp.newFolder("files"), tmp.newFolder("cache")).apply { ensureBaseDirs() }
        val http = OkHttpClient.Builder()
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 8; maxRequests = 64 })
            .build()
        val downloader = ParallelDownloader(http)
        val assets = AssetManager(paths, downloader)
        val vm = VersionManager(http, paths, downloader, assets)
        val runtimes = JavaRuntimeManager(paths, downloader)

        // 1. Setup realistic inherited version JSON (48 libraries)
        val libJsonList = (1..48).joinToString(",") { i ->
            """{"name":"com.example:lib-$i:1.0.$i","downloads":{"artifact":{"path":"com/example/lib-$i/1.0.$i/lib-$i-1.0.$i.jar","url":"https://example.invalid/lib-$i.jar","size":1024}}}"""
        }
        val parentJson = """
            {
              "id": "1.21.1",
              "type": "release",
              "mainClass": "net.minecraft.client.main.Main",
              "javaVersion": {"component": "java-runtime-delta", "majorVersion": 21},
              "assetIndex": {"id": "17", "url": "https://example.invalid/17.json", "size": 1000},
              "arguments": {
                "game": ["--username","${'$'}{auth_player_name}","--version","${'$'}{version_name}","--gameDir","${'$'}{game_directory}","--assetsDir","${'$'}{assets_root}","--assetIndex","${'$'}{assets_index_name}","--uuid","${'$'}{auth_uuid}","--accessToken","${'$'}{auth_access_token}","--userType","${'$'}{user_type}"],
                "jvm": ["-Djava.library.path=${'$'}{natives_directory}","-cp","${'$'}{classpath}"]
              },
              "libraries": [$libJsonList]
            }
        """.trimIndent()
        val childJson = """
            {
              "id": "fabric-loader-0.16.0-1.21.1",
              "inheritsFrom": "1.21.1",
              "type": "release",
              "mainClass": "net.fabricmc.loader.impl.launch.knot.KnotClient",
              "libraries": [{"name":"net.fabricmc:fabric-loader:0.16.0"}]
            }
        """.trimIndent()
        paths.versionJson("1.21.1").apply { parentFile?.mkdirs(); writeText(parentJson) }
        paths.versionJson("fabric-loader-0.16.0-1.21.1").apply { parentFile?.mkdirs(); writeText(childJson) }

        val coldLaunchSamples = mutableListOf<Long>()
        val warmLaunchSamples = mutableListOf<Long>()
        // Measure launch prep (loadLocal + baseOf + LibraryResolver + LaunchPlanBuilder)
        repeat(20) { iter ->
            val ns = measureNanoTime {
                val merged = vm.loadLocal("fabric-loader-0.16.0-1.21.1")
                val baseId = vm.baseOf("fabric-loader-0.16.0-1.21.1")
                val libs = LibraryResolver.select(merged, RuleEnvironment())
                val cp = LibraryResolver.buildClasspath(paths.librariesDir, libs, paths.versionJar(baseId))
                LaunchPlanBuilder.build(
                    merged,
                    LaunchContext(
                        playerName = "NARO",
                        uuid = "24802e1db8d83458b6a79a527991bede",
                        accessToken = "0",
                        userType = "legacy",
                        versionName = merged.id,
                        versionType = merged.type,
                        gameDir = paths.instanceDir("inst1").absolutePath,
                        assetsDir = paths.assetsDir.absolutePath,
                        assetsIndexName = "17",
                        nativesDir = paths.nativesDir.absolutePath,
                        librariesDir = paths.librariesDir.absolutePath,
                        classpath = cp,
                        xmxMb = 2048,
                        xmsMb = 512,
                    )
                )
            }
            if (iter < 3) coldLaunchSamples += ns else warmLaunchSamples += ns
        }

        // 2. Java 8, 17, 21 runtime inspection (280 files each)
        for (m in listOf(8, 17, 21)) {
            createMockJre(paths, m, fileCount = 280)
        }
        val jreTimes = mutableMapOf<Int, List<Long>>()
        for (m in listOf(8, 17, 21)) {
            val samples = (1..15).map {
                measureNanoTime {
                    val st = runtimes.inspectExact(m)
                    assertTrue(st is JavaRuntimeStatus.Ready)
                }
            }
            jreTimes[m] = samples
        }

        // 3. Native library & ELF inspection (300 .so files to exercise >256 cache thrashing)
        val elfData = arm64Elf(4096)
        val appNat = tmp.newFolder("appNat")
        LwjglCatalog.requiredMc121Jars.forEach { File(paths.lwjglDir, it).writeText("jar") }
        LwjglCatalog.requiredMc121Natives.forEach { File(paths.nativesDir, it).writeBytes(elfData) }
        File(appNat, "libpojavexec.so").writeBytes(elfData)
        File(appNat, "libexithook.so").writeBytes(elfData)
        File(appNat, "libpojavexec_awt.so").writeBytes(elfData)
        File(appNat, "libbytehook.so").writeBytes(elfData)
        File(paths.nativesDir, "libmobileglues.so").writeBytes(elfData)
        // Add extra .so files to exceed 256 ElfInspector cache limit
        val extraSos = (1..270).map { i ->
            File(paths.nativesDir, "libextra_$i.so").apply { writeBytes(elfData) }
        }
        val elfColdNs = measureNanoTime {
            extraSos.forEach { assertTrue(ElfInspector.inspect(it).isAndroidArm64) }
        }
        val elfWarmNs = measureNanoTime {
            extraSos.forEach { assertTrue(ElfInspector.inspect(it).isAndroidArm64) }
        }
        val auditSamples = (1..10).map {
            measureNanoTime {
                val rep = NativeLibraryManager.auditDirs(
                    searchDirs = listOf(appNat, paths.nativesDir),
                    userNatives = paths.nativesDir,
                    lwjglDir = paths.lwjglDir,
                )
                assertTrue(rep.canLaunchMinecraftGraphics)
            }
        }

        // 4. Asset verification with 4,000 entries (3,000 unique hashes, 1,000 duplicates)
        val objectsMap = LinkedHashMap<String, AssetObject>(4000)
        val payload = ByteArray(1024) { (it % 127).toByte() }
        val uniqueHashes = (0 until 3000).map { idx ->
            val p = payload.copyOf().also { it[0] = (idx and 0xFF).toByte(); it[1] = ((idx ushr 8) and 0xFF).toByte() }
            val h = Hashing.bytes(p, "SHA-1")
            assets.objectFile(h).apply { parentFile?.mkdirs(); writeBytes(p) }
            h to p.size.toLong()
        }
        for (i in 0 until 4000) {
            val (h, sz) = uniqueHashes[i % 3000]
            objectsMap["minecraft/sounds/s_$i.ogg"] = AssetObject(hash = h, size = sz)
        }
        assets.indexFile("17-bench").apply {
            parentFile?.mkdirs()
            writeText(EngineJson.encodeToString(AssetIndex.serializer(), AssetIndex(objects = objectsMap)))
        }
        val assetSizeSamples = (1..5).map {
            measureNanoTime { assertEquals(0, assets.verifyAssets("17-bench", verifySha1 = false).size) }
        }
        val assetSha1Samples = (1..5).map {
            measureNanoTime { assertEquals(0, assets.verifyAssets("17-bench", verifySha1 = true).size) }
        }

        // 5. Downloader throughput & allocations (200 x 32 KB = 6.4 MB over MockWebServer)
        val server = MockWebServer()
        server.start()
        val dlPayload = ByteArray(32 * 1024) { (it * 7).toByte() }
        val dlSha1 = Hashing.bytes(dlPayload, "SHA-1")
        repeat(200) {
            server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(dlPayload)))
        }
        val dlDir = tmp.newFolder("dl")
        val allocBefore = threadAllocatedBytes()
        val dlNs = measureNanoTime {
            coroutineScope {
                val sem = Semaphore(8)
                (0 until 200).map { i ->
                    async {
                        sem.withPermit {
                            downloader.download(
                                url = server.url("/file_$i.bin").toString(),
                                dest = File(dlDir, "file_$i.bin"),
                                checksum = ChecksumSpec(sha1 = dlSha1),
                                expectedSize = dlPayload.size.toLong(),
                            )
                        }
                    }
                }.awaitAll()
            }
        }
        val allocAfter = threadAllocatedBytes()
        server.shutdown()

        val dlMb = (200.0 * dlPayload.size) / (1024.0 * 1024.0)
        val dlSec = dlNs / 1_000_000_000.0
        val allocMb = if (allocBefore >= 0 && allocAfter >= allocBefore) (allocAfter - allocBefore) / (1024.0 * 1024.0) else -1.0

        println("=== NARO ENGINE PHASE 2 BASELINE BENCHMARK ===")
        println("LaunchPrep (cold 3): ${statsMs(coldLaunchSamples)}")
        println("LaunchPrep (warm 17): ${statsMs(warmLaunchSamples)}")
        println("Java 8 inspect (280 files): ${statsMs(jreTimes[8]!!)}")
        println("Java 17 inspect (280 files): ${statsMs(jreTimes[17]!!)}")
        println("Java 21 inspect (280 files): ${statsMs(jreTimes[21]!!)}")
        println("ElfInspector 270 libs (cold): ${String.format("%.2f ms", elfColdNs / 1e6)}")
        println("ElfInspector 270 libs (warm, >256 thrash): ${String.format("%.2f ms", elfWarmNs / 1e6)}")
        println("NativeLibraryManager.auditDirs: ${statsMs(auditSamples)}")
        println("AssetManager.verifyAssets (4000 entries, 3000 unique, size-only): ${statsMs(assetSizeSamples)}")
        println("AssetManager.verifyAssets (4000 entries, 3000 unique, SHA-1): ${statsMs(assetSha1Samples)}")
        println(String.format("ParallelDownloader (200x32KB = %.2f MB): %.2f ms (%.2f MB/s), caller-thread alloc=%.2f MB", dlMb, dlNs / 1e6, dlMb / dlSec, allocMb))
    }
}
