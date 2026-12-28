package dev.tidebox.app.backup

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import dev.tidebox.app.upload.MediaLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One MediaStore photo or video. */
data class MediaEntry(
    /** "image:<id>" or "video:<id>" */
    val key: String,
    val uri: Uri,
    val bucketId: String?,
    val name: String,
    val mime: String?,
    val size: Long,
    /** Epoch seconds. */
    val dateModified: Long,
    /** Epoch milliseconds, 0 when unknown. */
    val dateTaken: Long,
    /** When the item appeared on the phone (MediaStore DATE_ADDED), epoch seconds. */
    val dateAdded: Long,
)

/** An album (MediaStore bucket) with its number of items and its newest one as [cover]. */
data class MediaBucket(val id: String, val name: String, val count: Int, val cover: Uri?)

/** Media access state of the app. */
enum class MediaAccess { NONE, PARTIAL, FULL }

object MediaSource {

    /** Permissions to request to read photos and videos (plus the original EXIF location). */
    fun permissionsToRequest(): Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.READ_MEDIA_IMAGES)
            add(Manifest.permission.READ_MEDIA_VIDEO)
            if (Build.VERSION.SDK_INT >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        } else {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    fun access(context: Context): MediaAccess {
        fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT >= 33 && granted(Manifest.permission.READ_MEDIA_IMAGES) -> MediaAccess.FULL
            Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> MediaAccess.PARTIAL
            Build.VERSION.SDK_INT < 33 && granted(Manifest.permission.READ_EXTERNAL_STORAGE) -> MediaAccess.FULL
            else -> MediaAccess.NONE
        }
    }

    fun hasAccess(context: Context): Boolean = access(context) != MediaAccess.NONE

    fun hasLocationAccess(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * The URI to read: the original (with EXIF location) when allowed and
     * openable, else [uri] itself (see [MediaLocation.readUri]).
     */
    fun readUri(context: Context, uri: Uri): Uri = MediaLocation.readUri(context, uri)

    private fun collections(includeVideos: Boolean): List<Pair<String, Uri>> = buildList {
        add("image" to MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL))
        if (includeVideos) add("video" to MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL))
    }

    /** Albums with photos (and videos), sorted by name. */
    suspend fun buckets(context: Context, includeVideos: Boolean = true): List<MediaBucket> = withContext(Dispatchers.IO) {
        val albums = linkedMapOf<String, MediaBucket>()
        for ((_, collection) in collections(includeVideos)) {
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.BUCKET_ID,
                MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            )
            runCatching {
                context.contentResolver.query(collection, projection, null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                    val itemCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_ID)
                    val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                    while (c.moveToNext()) {
                        val id = c.getString(idCol) ?: continue
                        val name = c.getString(nameCol) ?: id
                        val prev = albums[id]
                        albums[id] = prev?.copy(count = prev.count + 1)
                            ?: MediaBucket(id, name, 1, ContentUris.withAppendedId(collection, c.getLong(itemCol)))
                    }
                }
            }
        }
        albums.values.sortedBy { it.name.lowercase() }
    }

    /** A small picture of [uri] (photo or video), null when Android cannot make one. */
    suspend fun thumbnail(context: Context, uri: Uri, px: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.loadThumbnail(uri, Size(px, px), null) }.getOrNull()
    }

    /**
     * Every photo (and video) of [buckets] (all albums when null) that the
     * app can see: with partial access ("selected photos only") that is just
     * the items the user picked. The caller applies the "new photos only"
     * cut-off, so it can tell how many items it left out.
     */
    suspend fun scan(
        context: Context,
        buckets: Set<String>?,
        includeVideos: Boolean,
    ): List<MediaEntry> = withContext(Dispatchers.IO) {
        val result = mutableListOf<MediaEntry>()
        if (buckets != null && buckets.isEmpty()) return@withContext result
        for ((kind, collection) in collections(includeVideos)) {
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.DATE_TAKEN,
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.BUCKET_ID,
            )
            val where = StringBuilder("${MediaStore.MediaColumns.SIZE} > 0 AND ${MediaStore.MediaColumns.IS_PENDING} = 0")
            val args = mutableListOf<String>()
            if (buckets != null) {
                where.append(" AND ${MediaStore.MediaColumns.BUCKET_ID} IN (${buckets.joinToString(",") { "?" }})")
                args += buckets
            }
            context.contentResolver.query(
                collection, projection, where.toString(), args.toTypedArray(),
                "${MediaStore.MediaColumns.DATE_ADDED} ASC",
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val modCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                val takenCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
                val addedCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val bucketCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_ID)
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val name = c.getString(nameCol) ?: continue
                    result += MediaEntry(
                        key = "$kind:$id",
                        uri = ContentUris.withAppendedId(collection, id),
                        bucketId = c.getString(bucketCol),
                        name = name,
                        mime = c.getString(mimeCol),
                        size = c.getLong(sizeCol),
                        dateModified = c.getLong(modCol),
                        dateTaken = if (c.isNull(takenCol)) 0L else c.getLong(takenCol),
                        dateAdded = if (c.isNull(addedCol)) 0L else c.getLong(addedCol),
                    )
                }
            }
        }
        result
    }
}
