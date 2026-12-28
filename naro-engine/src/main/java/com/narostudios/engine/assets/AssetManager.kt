package com.narostudios.engine.assets

import com.narostudios.engine.core.EngineException
import com.narostudios.engine.core.Hashing
import com.narostudios.engine.core.SafePath
import com.narostudios.engine.downloader.ChecksumSpec
import com.narostudios.engine.downloader.ParallelDownloader
import com.narostudios.engine.storage.EnginePaths
import com.narostudios.engine.versions.AssetIndex
import com.narostudios.engine.versions.AssetIndexRef
import com.narostudios.engine.versions.EngineJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Manages Minecraft asset indexes and content-addressed asset objects.
 */
class AssetManager(
    private val paths: EnginePaths,
    private val downloader: ParallelDownloader,
) {
    private val resourcesBase = "https://resources.download.minecraft.net"

    fun indexFile(indexId: String): File =
        SafePath.resolve(paths.assetsDir, "indexes/${SafePath.fileName(indexId)}.json")

    fun objectFile(hash: String): File {
        require(hash.length >= 2) { "Invalid asset hash: $hash" }
        val prefix = hash.take(2)
        return SafePath.resolve(paths.assetsDir, "objects/$prefix/$hash")
    }

    fun objectUrl(hash: String): String = "$resourcesBase/${hash.take(2)}/$hash"

    suspend fun fetchAndParseIndex(ref: AssetIndexRef): AssetIndex {
        val file = indexFile(ref.id)
        downloader.download(ref.url, file, ChecksumSpec(sha1 = ref.sha1), ref.size)
        val index = withContext(Dispatchers.IO) {
            EngineJson.decodeFromString(AssetIndex.serializer(), file.readText())
        }
        if (index.virtual || index.map_to_resources) {
            throw EngineException.Unsupported(
                "Legacy virtual/map_to_resources asset layouts (pre-1.7) are not supported."
            )
        }
        return index
    }

    fun verifyAssets(indexId: String, verifySha1: Boolean = false): List<String> {
        val f = indexFile(indexId)
        if (!f.isFile) return listOf("Missing asset index: ${f.name}")
        val index = EngineJson.decodeFromString(AssetIndex.serializer(), f.readText())
        val problems = mutableListOf<String>()
        val seenHashes = HashSet<String>(index.objects.size)
        for ((logicalPath, obj) in index.objects) {
            if (!seenHashes.add(obj.hash)) continue
            val objFile = objectFile(obj.hash)
            if (!objFile.isFile) {
                problems += "Missing asset $logicalPath (${obj.hash})"
            } else if (objFile.length() != obj.size) {
                problems += "Size mismatch for asset $logicalPath"
            } else if (verifySha1 && !Hashing.sha1(objFile).equals(obj.hash, ignoreCase = true)) {
                problems += "SHA-1 mismatch for asset $logicalPath"
            }
        }
        return problems
    }
}
