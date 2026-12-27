package dev.tidebox.app.upload

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat

/**
 * Keeps the location (EXIF GPS, video location) of uploaded photos and videos.
 *
 * Android hides it from apps without ACCESS_MEDIA_LOCATION: MediaProvider
 * zeroes the location bytes of what it serves (same length, so the GPS IFD
 * stays but reads 0/0). What applies to each kind of source:
 *
 * - MediaStore URIs (content://media/..., e.g. shares from the Gallery or
 *   the Files app, camera backup): opened with [MediaStore.setRequireOriginal],
 *   which returns the original bytes when the app holds ACCESS_MEDIA_LOCATION
 *   and fails (UnsupportedOperationException) instead of redacting otherwise.
 * - Documents of the media and external storage providers (the system file
 *   picker, folder upload): converted with [MediaStore.getMediaUri], which
 *   gives the same access to the MediaStore URI, then as above.
 * - Photo picker URIs (content://media/picker...): the picker redacts the
 *   location unless the app asks with EXTRA_REQUEST_LOCATION_METADATA_ACCESS
 *   and the user agrees in the picker; the app does not use the photo picker.
 * - Other apps' providers (Google Photos, FileProviders): their bytes are
 *   whatever that app serves; nothing to do here.
 *
 * Every conversion is checked by opening the result once; on any failure the
 * plain URI is used, so an upload never fails because of this.
 */
object MediaLocation {
    private const val MEDIA_DOCUMENTS = "com.android.providers.media.documents"
    private const val EXTERNAL_STORAGE_DOCUMENTS = "com.android.externalstorage.documents"

    fun isVisualMedia(mime: String?): Boolean =
        mime != null && (mime.startsWith("image/", ignoreCase = true) || mime.startsWith("video/", ignoreCase = true))

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * What to request to get ACCESS_MEDIA_LOCATION. It belongs to the photos
     * and videos permission group: on Android 14+ asking for it alone is
     * refused without any dialog (it only comes with a full or partial grant
     * of photos and videos), so it is asked together with them.
     */
    fun permissionsToRequest(): Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.READ_MEDIA_IMAGES)
            add(Manifest.permission.READ_MEDIA_VIDEO)
            if (Build.VERSION.SDK_INT >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        } else {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        add(Manifest.permission.ACCESS_MEDIA_LOCATION)
    }.toTypedArray()

    /**
     * The URI to read [uri] from with its original bytes, or [uri] itself
     * when no conversion applies or the converted URI cannot be opened.
     * [mime] null means unknown (the conversion is tried); a known type that
     * is not an image or a video is left alone. Call off the main thread.
     */
    fun readUri(context: Context, uri: Uri, mime: String? = null): Uri {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return uri
        if (mime != null && !isVisualMedia(mime)) return uri
        if (!hasPermission(context)) return uri
        val mediaUri = try {
            when (uri.authority) {
                MediaStore.AUTHORITY -> uri.takeUnless { isPickerUri(it) }
                MEDIA_DOCUMENTS, EXTERNAL_STORAGE_DOCUMENTS ->
                    if (DocumentsContract.isDocumentUri(context, uri)) MediaStore.getMediaUri(context, uri) else null
                else -> null
            }
        } catch (_: Exception) {
            null
        } ?: return uri
        if (mediaUri.authority != MediaStore.AUTHORITY || isPickerUri(mediaUri)) return uri
        val original = try {
            MediaStore.setRequireOriginal(mediaUri)
        } catch (_: Exception) {
            return uri
        }
        return if (canOpen(context, original)) original else uri
    }

    /** Photo picker URIs (content://media/picker/..., picker_get_content, ...). */
    private fun isPickerUri(uri: Uri): Boolean =
        uri.pathSegments.firstOrNull()?.startsWith("picker") == true

    private fun canOpen(context: Context, uri: Uri): Boolean = try {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
    } catch (_: Exception) {
        // UnsupportedOperationException (original not available), SecurityException
        // (no grant for the converted URI), FileNotFoundException, ...
        false
    }
}
