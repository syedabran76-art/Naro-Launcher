package com.narostudios.launcher.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val uuid: String,
    val name: String,
    /** "offline" or "microsoft". Microsoft tokens live in SecureStore, never in this table. */
    val type: String,
    val skinPath: String? = null,
    val skinModel: String = "classic",
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "installed_versions")
data class InstalledVersionEntity(
    @PrimaryKey val id: String,
    val baseVersion: String,
    /** vanilla | fabric | quilt */
    val loader: String,
    val loaderVersion: String? = null,
    val installedAt: Long = System.currentTimeMillis(),
    val javaMajor: Int = 8,
)

@Entity(tableName = "instances")
data class InstanceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val versionId: String,
    val performancePreset: String = "balanced",
    val ramMb: Int = 2048,
    val extraJvmArgs: String = "",
    val lastPlayed: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val label: String,
    /** QUEUED | RUNNING | DONE | FAILED | CANCELLED */
    val state: String,
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    val speedBps: Long = 0,
    val error: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "installed_mods", primaryKeys = ["instanceId", "projectId"])
data class InstalledModEntity(
    val instanceId: String,
    val projectId: String,
    val versionId: String,
    val title: String,
    val fileName: String,
    val sha512: String,
    val enabled: Boolean = true,
    /** true when installed only because another mod required it */
    val isDependency: Boolean = false,
    val iconUrl: String? = null,
)

@Entity(tableName = "capes")
data class CapeEntity(
    @PrimaryKey val id: String,
    val name: String,
    val path: String,
    val importedAt: Long = System.currentTimeMillis(),
)

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY createdAt") fun observeAll(): Flow<List<AccountEntity>>
    @Query("SELECT * FROM accounts WHERE uuid = :uuid") suspend fun get(uuid: String): AccountEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(a: AccountEntity)
    @Query("DELETE FROM accounts WHERE uuid = :uuid") suspend fun delete(uuid: String)
}

@Dao
interface VersionDao {
    @Query("SELECT * FROM installed_versions ORDER BY installedAt DESC") fun observeAll(): Flow<List<InstalledVersionEntity>>
    @Query("SELECT * FROM installed_versions WHERE id = :id") suspend fun get(id: String): InstalledVersionEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(v: InstalledVersionEntity)
    @Query("DELETE FROM installed_versions WHERE id = :id") suspend fun delete(id: String)
}

@Dao
interface InstanceDao {
    @Query("SELECT * FROM instances ORDER BY lastPlayed DESC, createdAt DESC") fun observeAll(): Flow<List<InstanceEntity>>
    @Query("SELECT * FROM instances WHERE id = :id") suspend fun get(id: String): InstanceEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(i: InstanceEntity)
    @Query("DELETE FROM instances WHERE id = :id") suspend fun delete(id: String)
    @Query("UPDATE instances SET lastPlayed = :t WHERE id = :id") suspend fun touch(id: String, t: Long)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY updatedAt DESC LIMIT 50") fun observeAll(): Flow<List<DownloadEntity>>
    @Query("SELECT * FROM downloads WHERE id = :id") suspend fun get(id: String): DownloadEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(d: DownloadEntity)
    @Query("DELETE FROM downloads WHERE state IN ('DONE','FAILED','CANCELLED')") suspend fun clearFinished()
    /** Anything left RUNNING/QUEUED after a process death can no longer be running. */
    @Query("UPDATE downloads SET state = 'FAILED', error = 'Interrupted' WHERE state IN ('RUNNING','QUEUED')")
    suspend fun failStale()
}

@Dao
interface ModDao {
    @Query("SELECT * FROM installed_mods WHERE instanceId = :instanceId ORDER BY title COLLATE NOCASE")
    fun observe(instanceId: String): Flow<List<InstalledModEntity>>
    @Query("SELECT * FROM installed_mods WHERE instanceId = :instanceId") suspend fun list(instanceId: String): List<InstalledModEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(m: InstalledModEntity)
    @Query("DELETE FROM installed_mods WHERE instanceId = :instanceId AND projectId = :projectId")
    suspend fun delete(instanceId: String, projectId: String)
}

@Dao
interface CapeDao {
    @Query("SELECT * FROM capes ORDER BY importedAt DESC") fun observeAll(): Flow<List<CapeEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(c: CapeEntity)
    @Query("DELETE FROM capes WHERE id = :id") suspend fun delete(id: String)
}

@Database(
    entities = [AccountEntity::class, InstalledVersionEntity::class, InstanceEntity::class,
        DownloadEntity::class, InstalledModEntity::class, CapeEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class NaroDatabase : RoomDatabase() {
    abstract fun accounts(): AccountDao
    abstract fun versions(): VersionDao
    abstract fun instances(): InstanceDao
    abstract fun downloads(): DownloadDao
    abstract fun mods(): ModDao
    abstract fun capes(): CapeDao
}
