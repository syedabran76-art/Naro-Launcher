package com.narostudios.launcher.launcher

import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.data.db.InstalledVersionEntity
import com.narostudios.launcher.data.db.InstanceDao
import com.narostudios.launcher.data.db.InstanceEntity
import com.narostudios.launcher.data.settings.SettingsStore
import kotlinx.coroutines.flow.first
import java.util.UUID

class InstanceRepository(private val dao: InstanceDao, private val paths: LauncherPaths, private val settings: SettingsStore) {
    val instances = dao.observeAll()

    /** One default instance per installed version profile, created the first time the version is installed. */
    suspend fun ensureFor(version: InstalledVersionEntity, defaultRamMb: Int): InstanceEntity {
        dao.observeAll().first().firstOrNull { it.versionId == version.id }?.let { return it }
        val inst = InstanceEntity(UUID.randomUUID().toString(), displayName(version), version.id, ramMb = defaultRamMb)
        paths.instanceDir(inst.id).mkdirs()
        dao.upsert(inst)
        if (settings.settings.first().selectedInstanceId == null) settings.selectInstance(inst.id)
        return inst
    }

    suspend fun update(i: InstanceEntity) = dao.upsert(i)
    suspend fun select(id: String) = settings.selectInstance(id)

    suspend fun delete(id: String) {
        dao.delete(id)
        paths.instanceDir(id).deleteRecursively()
        if (settings.settings.first().selectedInstanceId == id) settings.selectInstance(null)
    }

    private fun displayName(v: InstalledVersionEntity) =
        if (v.loader == "vanilla") "Minecraft ${v.baseVersion}" else "${v.loader.replaceFirstChar { it.uppercase() }} ${v.baseVersion}"
}
