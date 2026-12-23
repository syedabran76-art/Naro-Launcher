package com.narostudios.launcher.diag

import com.narostudios.launcher.core.Hashing
import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.core.SafePath
import com.narostudios.launcher.launcher.versions.AssetIndex
import com.narostudios.launcher.launcher.versions.LibrarySelector
import com.narostudios.launcher.launcher.versions.NaroJson
import com.narostudios.launcher.launcher.versions.RuleEnvironment
import com.narostudios.launcher.launcher.versions.VersionInstaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

enum class InstallState { UNVERIFIED, VERIFIED, INCOMPLETE }

data class ValidationResult(val versionId: String, val state: InstallState, val problems: List<String>, val checkedFiles: Int, val deep: Boolean, val atMillis: Long)

/**
 * Validates an installed version against its own metadata: client jar, every library, the asset index and every asset
 * object. Existence + size always; SHA-1 for the jar, libraries, asset index, and every asset object when [deep].
 * A version is VERIFIED only when everything passed; the result is persisted next to the version so "verified" is
 * never assumed.
 */
class InstallValidator(private val paths: LauncherPaths, private val installer: VersionInstaller) {

    suspend fun validate(versionId: String, deep: Boolean): ValidationResult = withContext(Dispatchers.IO) {
        val r = validateFiles(
            versionId = versionId,
            versionsDir = paths.versionsDir,
            librariesDir = paths.librariesDir,
            assetsDir = paths.assetsDir,
            deep = deep,
            loadLocal = installer::loadLocal,
            baseOf = installer::baseOf,
        )
        save(r)
        r
    }

    companion object {
        internal suspend fun validateFiles(
            versionId: String,
            versionsDir: File,
            librariesDir: File,
            assetsDir: File,
            deep: Boolean,
            loadLocal: (String) -> com.narostudios.launcher.launcher.versions.VersionJson,
            baseOf: (String) -> String,
        ): ValidationResult = withContext(Dispatchers.IO) {
            val problems = ArrayList<String>(); var checked = 0
            try {
                val base = loadLocal(versionId)
                val jarOwner = baseOf(versionId)
                val jar = File(SafePath.resolve(versionsDir, jarOwner), "$jarOwner.jar")
                val client = base.downloads?.client
                checked++
                if (!jar.isFile) problems += "client jar missing: ${jar.name}"
                else if (client != null) {
                    if (client.size > 0 && jar.length() != client.size) problems += "client jar size mismatch (${jar.length()} != ${client.size})"
                    else if (deep && client.sha1 != null && !Hashing.sha1(jar).equals(client.sha1, true)) problems += "client jar checksum mismatch"
                }
                for (lib in LibrarySelector.select(base, RuleEnvironment())) {
                    ensureActive(); checked++
                    val f = SafePath.resolve(librariesDir, lib.path)
                    when {
                        !f.isFile -> problems += "library missing: ${lib.path}"
                        lib.size > 0 && f.length() != lib.size -> problems += "library size mismatch: ${lib.path}"
                        deep && lib.sha1 != null && !Hashing.sha1(f).equals(lib.sha1, true) -> problems += "library checksum mismatch: ${lib.path}"
                    }
                }
                val idxRef = base.assetIndex
                if (idxRef == null) problems += "version has no asset index"
                else {
                    val idx = File(assetsDir, "indexes/${idxRef.id}.json")
                    checked++
                    if (!idx.isFile) problems += "asset index missing: ${idxRef.id}"
                    else if (deep && idxRef.sha1 != null && !Hashing.sha1(idx).equals(idxRef.sha1, true)) {
                        problems += "asset index checksum mismatch: ${idxRef.id}"
                    } else {
                        val index = NaroJson.decodeFromString(AssetIndex.serializer(), idx.readText())
                        for ((name, obj) in index.objects) {
                            ensureActive(); checked++
                            val f = File(assetsDir, "objects/${obj.hash.take(2)}/${obj.hash}")
                            when {
                                !f.isFile -> problems += "asset missing: $name"
                                f.length() != obj.size -> problems += "asset size mismatch: $name"
                                deep && !Hashing.sha1(f).equals(obj.hash, true) -> problems += "asset checksum mismatch: $name"
                            }
                            if (problems.size > 200) break
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { problems += "version metadata unreadable: ${e.message}" }
            val state = if (problems.isEmpty()) InstallState.VERIFIED else InstallState.INCOMPLETE
            ValidationResult(versionId, state, problems.take(200), checked, deep, System.currentTimeMillis())
        }
    }

    private fun file(id: String) = File(paths.versionDir(id), "naro-verify.txt")

    private fun save(r: ValidationResult) {
        file(r.versionId).writeText("${r.state.name}\n${r.atMillis}\n${r.deep}\n${r.checkedFiles}\n" + r.problems.joinToString("\n"))
    }

    /** Last persisted validation, or null (= UNVERIFIED). */
    fun last(versionId: String): ValidationResult? = try {
        val l = file(versionId).readLines()
        ValidationResult(versionId, InstallState.valueOf(l[0]), l.drop(4).filter { it.isNotBlank() }, l[3].toInt(), l[2].toBoolean(), l[1].toLong())
    } catch (_: Exception) { null }

    fun stateOf(versionId: String) = last(versionId)?.state ?: InstallState.UNVERIFIED
}
