package dev.tidebox.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object UploadState {
    const val QUEUED = "queued"
    const val RUNNING = "running"
    const val DONE = "done"
    const val FAILED = "failed"
    const val CANCELLED = "cancelled"
}

/** One file in the upload queue (manual uploads, shares to the app, DocumentsProvider writes). */
@Entity(tableName = "uploads", indices = [Index("state")])
data class UploadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** content:// or file:// URI of the bytes. */
    val sourceUri: String,
    val name: String,
    val size: Long,
    val mime: String? = null,
    /** Epoch milliseconds of the source's last modification, when known. */
    val modifiedAt: Long? = null,
    /** Destination folder id, null = root. */
    val parentId: String? = null,
    /** Human label of the destination ("Documents / Scans"), for the queue screen. */
    val parentLabel: String? = null,
    /** Folders below [parentId] to create (folder uploads), `a/b`. */
    val relativePath: String? = null,
    /** fail / keep_both / skip / replace */
    val onConflict: String = "keep_both",
    /** With `replace`: the content etag the app last saw (DocumentsProvider writes). */
    val replaceIfEtag: String? = null,
    val sha256: String? = null,
    val state: String = UploadState.QUEUED,
    /** The server's upload session id while the upload is open. */
    val sessionId: String? = null,
    val offset: Long = 0,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val attempts: Int = 0,
    /** The source is a private copy (shared from another app): delete it when finished. */
    val deleteSourceAfter: Boolean = false,
    /** Persisted tree/document permission to release when the queue no longer needs it. */
    val grantUri: String? = null,
    val resultItemId: String? = null,
    /** created / renamed / replaced / unchanged / skipped */
    val outcome: String? = null,
    /** manual / share / provider */
    val origin: String = "manual",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

/** A file or folder the user marked "available offline". */
@Entity(tableName = "offline_pins")
data class OfflinePinEntity(
    @PrimaryKey val id: String,
    val name: String,
    val isFolder: Boolean,
    val addedAt: Long = System.currentTimeMillis(),
)

/** A file or folder kept locally because it is (inside) an offline pin. */
@Entity(tableName = "offline_files", indices = [Index("parentId"), Index("pinId")])
data class OfflineFileEntity(
    @PrimaryKey val id: String,
    val parentId: String?,
    /** The pinned root this entry belongs to. */
    val pinId: String,
    val name: String,
    val isFolder: Boolean,
    val mime: String? = null,
    val size: Long = 0,
    /** Content etag of the local copy (null while not downloaded). */
    val etag: String? = null,
    val rev: Long = 0,
    /** Absolute path of the local copy, null for folders or while not downloaded. */
    val localPath: String? = null,
    /** ok / pending / error */
    val state: String = "pending",
    val updatedAt: Long = System.currentTimeMillis(),
)

object BackupState {
    const val NEW = "new"
    const val HASHED = "hashed"
    const val PRESENT = "present"
    const val UPLOADED = "uploaded"
    const val FAILED = "failed"
    const val SKIPPED = "skipped"
}

/** Camera backup state of one MediaStore photo or video. */
@Entity(tableName = "backup_media", indices = [Index("state")])
data class BackupMediaEntity(
    /** "image:<id>" or "video:<id>" */
    @PrimaryKey val key: String,
    val uri: String,
    val bucketId: String?,
    val name: String,
    val mime: String?,
    val size: Long,
    /** MediaStore DATE_MODIFIED, epoch seconds. */
    val dateModified: Long,
    /** DATE_TAKEN, epoch milliseconds (0 when unknown). */
    val dateTaken: Long,
    val sha256: String? = null,
    val state: String = BackupState.NEW,
    val error: String? = null,
    val uploadedItemId: String? = null,
    val attempts: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
)
