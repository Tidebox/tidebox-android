package dev.tidebox.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface OfflineDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPin(pin: OfflinePinEntity)

    @Query("DELETE FROM offline_pins WHERE id = :id")
    suspend fun deletePin(id: String)

    @Query("SELECT * FROM offline_pins ORDER BY name")
    suspend fun pins(): List<OfflinePinEntity>

    @Query("SELECT * FROM offline_pins ORDER BY name")
    fun observePins(): Flow<List<OfflinePinEntity>>

    @Query("SELECT id FROM offline_pins")
    fun observePinIds(): Flow<List<String>>

    @Query("SELECT * FROM offline_pins WHERE id = :id")
    suspend fun pin(id: String): OfflinePinEntity?

    @Query("SELECT * FROM offline_files")
    fun observeAllFiles(): Flow<List<OfflineFileEntity>>

    @Query("SELECT * FROM offline_files WHERE isFolder = 0 AND state IN ('pending','error') LIMIT :limit")
    suspend fun filesNeedingDownload(limit: Int): List<OfflineFileEntity>

    @Upsert
    suspend fun upsert(file: OfflineFileEntity)

    @Query("SELECT * FROM offline_files WHERE id = :id")
    suspend fun file(id: String): OfflineFileEntity?

    @Query("SELECT * FROM offline_files WHERE pinId = :pinId")
    suspend fun filesOfPin(pinId: String): List<OfflineFileEntity>

    @Query("SELECT * FROM offline_files WHERE parentId = :parentId")
    suspend fun children(parentId: String): List<OfflineFileEntity>

    @Query("SELECT * FROM offline_files")
    suspend fun allFiles(): List<OfflineFileEntity>

    @Query("SELECT id FROM offline_files")
    fun observeFileIds(): Flow<List<String>>

    @Query("DELETE FROM offline_files WHERE id = :id")
    suspend fun deleteFile(id: String)

    @Query("DELETE FROM offline_files WHERE pinId = :pinId")
    suspend fun deleteFilesOfPin(pinId: String)

    @Query("SELECT COALESCE(SUM(size),0) FROM offline_files WHERE localPath IS NOT NULL")
    fun observeStorageUsed(): Flow<Long>

    @Query("DELETE FROM offline_files")
    suspend fun deleteAllFiles()

    @Query("DELETE FROM offline_pins")
    suspend fun deleteAllPins()
}
