package dev.tidebox.app.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface BackupDao {
    @Upsert
    suspend fun upsert(item: BackupMediaEntity)

    @Upsert
    suspend fun upsertAll(items: List<BackupMediaEntity>)

    @Query("SELECT * FROM backup_media WHERE `key` = :key")
    suspend fun get(key: String): BackupMediaEntity?

    @Query("SELECT * FROM backup_media WHERE state = :state ORDER BY dateTaken LIMIT :limit")
    suspend fun byState(state: String, limit: Int): List<BackupMediaEntity>

    @Query("SELECT COUNT(*) FROM backup_media WHERE state = :state")
    fun observeCount(state: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM backup_media WHERE state IN ('new','hashed') OR (state = 'failed' AND attempts < 5)")
    suspend fun pendingCount(): Int

    @Query("SELECT COUNT(*) FROM backup_media WHERE state = 'uploaded'")
    suspend fun uploadedCount(): Int

    @Query("SELECT `key` FROM backup_media")
    suspend fun allKeys(): List<String>

    @Query("SELECT * FROM backup_media")
    suspend fun all(): List<BackupMediaEntity>

    /** Items whose SHA-256 is still to compute (new, or hashing failed fewer than [maxAttempts] times). */
    @Query("SELECT * FROM backup_media WHERE state = 'new' OR (state = 'failed' AND sha256 IS NULL AND attempts < :maxAttempts) ORDER BY dateTaken")
    suspend fun toHash(maxAttempts: Int): List<BackupMediaEntity>

    /** Hashed items not found on the server, plus failed uploads still worth retrying; newest first. */
    @Query("SELECT * FROM backup_media WHERE state = 'hashed' OR (state = 'failed' AND sha256 IS NOT NULL AND attempts < :maxAttempts) ORDER BY dateTaken DESC")
    suspend fun toUpload(maxAttempts: Int): List<BackupMediaEntity>

    @Query("SELECT COUNT(*) FROM backup_media WHERE state = 'failed' OR state = 'skipped'")
    fun observeFailedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM backup_media WHERE state IN ('new','hashed') OR (state = 'failed' AND attempts < 5)")
    fun observePendingCount(): Flow<Int>

    @Query("DELETE FROM backup_media WHERE `key` IN (:keys)")
    suspend fun deleteKeys(keys: List<String>)

    @Query("DELETE FROM backup_media WHERE `key` = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM backup_media")
    suspend fun deleteAll()
}
