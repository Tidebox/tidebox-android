package dev.tidebox.app.ui.nav

import kotlinx.serialization.Serializable

// Type-safe Navigation Compose destinations of the signed-in app.

@Serializable data class FolderRoute(val folderId: String? = null)
/**
 * A folder another account shared with this one (people sharing). The same
 * browser as [FolderRoute], but a destination of its own: tab switches save
 * and restore back stacks by destination, and with one destination for both
 * the "Shared with me" stack was restored when going back to Files.
 */
@Serializable data class SharedFolderRoute(val folderId: String)
@Serializable data object RecentRoute
@Serializable data object StarredRoute
@Serializable data object OfflineRoute
@Serializable data object TrashRoute
@Serializable data object SearchRoute
@Serializable data object SharesRoute
@Serializable data class DetailsRoute(val fileId: String)
@Serializable data class FileSharesRoute(val fileId: String)
@Serializable data class ImageViewerRoute(val fileId: String)
@Serializable data class PlayerRoute(val fileId: String)
@Serializable data class PdfRoute(val fileId: String)
@Serializable data object UploadsRoute
@Serializable data object ShareReceiveRoute
@Serializable data object LoginRequestsRoute
/** [scanned]: the secret came from the in-app scanner (one-tap approval allowed). */
@Serializable data class LoginApproveRoute(val secret: String, val scanned: Boolean = false)
@Serializable data object ScanLoginRoute
@Serializable data object SettingsRoute
@Serializable data object BackupSettingsRoute
@Serializable data object LicensesRoute
/** The license texts of one component; [index] in `COMPONENTS` (ui/settings/Licenses). */
@Serializable data class LicenseRoute(val index: Int)

// Tabs of the bottom bar (FolderRoute(null) and SharesRoute are the other two).
@Serializable data object PhotosRoute
/** "Shared with me" (people_sharing): what other accounts shared with this one. */
@Serializable data object SharedWithMeRoute
@Serializable data object MoreRoute

/** A manual album of the server. */
@Serializable data class AlbumRoute(val albumId: String, val name: String)
/** An automatic album (memories, trips, places, years...) by its key. */
@Serializable data class AutoAlbumRoute(val key: String, val title: String)
/** A person of People (faces grouped by person); [name] for the title while it loads. */
@Serializable data class PersonRoute(val personId: Long, val name: String? = null)
/** Burst cleanup: one group of shots at a time. */
@Serializable data object BurstsRoute
