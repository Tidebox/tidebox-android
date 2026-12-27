package dev.tidebox.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface UploadDao {
    @Insert
    suspend fun insert(item: UploadEntity): Long

    @Insert
    suspend fun insertAll(items: List<UploadEntity>): List<Long>

    @Update
    suspend fun update(item: UploadEntity)

    @Query("SELECT * FROM uploads WHERE id = :id")
    suspend fun get(id: Long): UploadEntity?

    @Query("SELECT * FROM uploads ORDER BY id DESC")
    fun observeAll(): Flow<List<UploadEntity>>

    /** Next item to work on: running ones first (interrupted), then queued, oldest first. */
    @Query("SELECT * FROM uploads WHERE state IN ('queued','running') ORDER BY CASE state WHEN 'running' THEN 0 ELSE 1 END, id LIMIT 1")
    suspend fun nextPending(): UploadEntity?

    @Query("SELECT COUNT(*) FROM uploads WHERE state IN ('queued','running')")
    suspend fun pendingCount(): Int

    @Query("SELECT COUNT(*) FROM uploads WHERE state IN ('queued','running')")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM uploads WHERE state = 'running'")
    suspend fun runningCount(): Int

    @Query("SELECT COUNT(*) FROM uploads WHERE state IN ('queued','running') AND grantUri = :grant")
    suspend fun pendingWithGrant(grant: String): Int

    /** Rows that still need their source (anything not finished for good). */
    @Query("SELECT COUNT(*) FROM uploads WHERE grantUri = :grant AND state NOT IN ('done','cancelled')")
    suspend fun activeWithGrant(grant: String): Int

    @Query("SELECT DISTINCT grantUri FROM uploads WHERE grantUri IS NOT NULL")
    suspend fun grantUris(): List<String>

    @Query("SELECT * FROM uploads WHERE state IN ('done','cancelled')")
    suspend fun finished(): List<UploadEntity>

    @Query("SELECT * FROM uploads WHERE state IN ('queued','running')")
    suspend fun pending(): List<UploadEntity>

    @Query("UPDATE uploads SET state = 'running', updatedAt = :now WHERE id = :id AND state IN ('queued','running')")
    suspend fun markRunning(id: Long, now: Long): Int

    @Query("DELETE FROM uploads WHERE state IN ('done','cancelled')")
    suspend fun clearFinished()

    @Query("DELETE FROM uploads WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM uploads")
    suspend fun deleteAll()
}
