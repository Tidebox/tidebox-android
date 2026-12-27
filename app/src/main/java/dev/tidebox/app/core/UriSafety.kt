package dev.tidebox.app.core

import android.content.Context
import android.net.Uri

/**
 * Incoming URIs (shares, picked documents and trees) may only be other apps'
 * content. A URI that points at one of our own providers, a file:// URI or an
 * authority that cannot be resolved could make the app read and upload its own
 * private files, so it is refused.
 */
object UriSafety {
    private val FORBIDDEN = charArrayOf('%', '@', ':', ';', '/', '\\')

    /**
     * The URI rebuilt from validated parts (scheme `content`, the decoded
     * authority, the original path and query) when it is another app's content,
     * else null. Always open the returned URI, never the original.
     */
    fun sanitize(context: Context, uri: Uri): Uri? {
        if (uri.scheme != "content") return null
        val authority = uri.authority ?: return null
        // The decoded authority is what ContentResolver uses: it must equal the encoded one.
        if (authority.isEmpty() || authority != uri.encodedAuthority) return null
        if (authority.any { it in FORBIDDEN || it.isWhitespace() || it.isISOControl() }) return null
        val info = try {
            context.packageManager.resolveContentProvider(authority, 0)
        } catch (_: Exception) {
            null
        } ?: return null
        if (info.packageName == context.packageName) return null
        return Uri.Builder()
            .scheme("content")
            .encodedAuthority(authority)
            .encodedPath(uri.encodedPath)
            .encodedQuery(uri.encodedQuery)
            .build()
    }

    fun isForeignContent(context: Context, uri: Uri): Boolean = sanitize(context, uri) != null

    /** Sanitised, de-duplicated foreign content URIs. */
    fun filterForeign(context: Context, uris: List<Uri>): List<Uri> =
        uris.mapNotNull { sanitize(context, it) }.distinct()
}
