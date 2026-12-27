package dev.tidebox.app.data.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// Shapes of docs/mobile-api.md (server repository). Unknown fields are ignored,
// every field that may be missing has a default.

@Serializable
data class FileItem(
    val id: String,
    @SerialName("parent_id") val parentId: String? = null,
    val name: String = "",
    val type: String = "file",
    @SerialName("mime_type") val mimeType: String? = null,
    val size: Long? = null,
    val sha256: String? = null,
    val etag: String? = null,
    val rev: Long = 0,
    @SerialName("is_starred") val isStarred: Boolean = false,
    @SerialName("is_trashed") val isTrashed: Boolean = false,
    @SerialName("shares_count") val sharesCount: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("modified_at") val modifiedAt: String? = null,
    @SerialName("taken_at") val takenAt: String? = null,
    @SerialName("trashed_at") val trashedAt: String? = null,
    @SerialName("content_url") val contentUrl: String? = null,
    @SerialName("thumbnail_url") val thumbnailUrl: String? = null,
    @SerialName("preview_url") val previewUrl: String? = null,
    @SerialName("parent_path") val parentPath: String? = null,
    @SerialName("has_children") val hasChildren: Boolean? = null,
    @SerialName("ancestor_ids") val ancestorIds: List<String>? = null,
    // Photo metadata (docs/photo-metadata.md): on photos and videos, null or
    // missing when unknown, absent on folders and other files and on servers
    // that do not send it yet. Decoded leniently: a value of an unexpected
    // shape becomes null instead of failing the whole listing.
    @Serializable(with = TolerantInt::class) val width: Int? = null,
    @Serializable(with = TolerantInt::class) val height: Int? = null,
    @Serializable(with = TolerantString::class) @SerialName("media_kind") val mediaKind: String? = null,
    @Serializable(with = TolerantDouble::class) val duration: Double? = null,
    @Serializable(with = TolerantCamera::class) val camera: PhotoCamera? = null,
    @Serializable(with = TolerantExposure::class) val exposure: PhotoExposure? = null,
    @Serializable(with = TolerantGps::class) val gps: PhotoGps? = null,
    @Serializable(with = TolerantPlace::class) val place: PhotoPlace? = null,
    // People sharing (people_sharing): only on items another account shared with
    // this one; the account's own items never carry them.
    val owner: ItemOwner? = null,
    val can: ItemCan? = null,
    /** "view" or "edit": the effective permission on a shared item. */
    val permission: String? = null,
    /** GET shared only: when the item was shared with this account. */
    @SerialName("shared_at") val sharedAt: String? = null,
) {
    /** Another account's item, shared with this one: owner-only actions are hidden. */
    val isShared: Boolean get() = owner != null
    val canRename: Boolean get() = owner == null || can?.rename == true
    val canDelete: Boolean get() = owner == null || can?.delete == true
    val canMove: Boolean get() = owner == null || can?.move == true
    /** For a folder: new files and folders may be added inside. */
    val canEdit: Boolean get() = owner == null || can?.edit == true
    val isFolder: Boolean get() = type == "folder"
    val mime: String get() = mimeType ?: "application/octet-stream"
    val isImage: Boolean get() = !isFolder && mime.startsWith("image/")
    val isVideo: Boolean get() = !isFolder && mime.startsWith("video/")
    val isAudio: Boolean get() = !isFolder && mime.startsWith("audio/")
    val isPdf: Boolean get() = !isFolder && mime == "application/pdf"
}

/** The account a shared item belongs to. */
@Serializable
data class ItemOwner(val id: Long = 0, val name: String = "")

/** What this account may do with a shared item (missing = no). */
@Serializable
data class ItemCan(
    val edit: Boolean = false,
    val delete: Boolean = false,
    val rename: Boolean = false,
    val move: Boolean = false,
    val share: Boolean = false,
)

@Serializable
data class ItemResponse(val item: FileItem)

@Serializable
data class ItemsPage(
    val items: List<FileItem> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class ChildrenPage(
    val folder: FileItem? = null,
    val items: List<FileItem> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class TrashPage(
    val items: List<FileItem> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
    @SerialName("retention_days") val retentionDays: Int? = null,
)

@Serializable
data class PathEntry(
    val id: String? = null,
    val name: String? = null,
    @SerialName("is_trashed") val isTrashed: Boolean = false,
)

/**
 * [shared]: the item is another account's (people sharing); the path then
 * starts at the topmost folder shared with this account, without a root entry.
 */
@Serializable
data class PathResponse(val path: List<PathEntry> = emptyList(), val shared: Boolean = false)

@Serializable
data class EnsureFoldersResponse(val folders: Map<String, String> = emptyMap())

@Serializable
data class MoveResult(
    val moved: Int = 0,
    val renamed: Int = 0,
    val replaced: Int = 0,
    val merged: Int = 0,
    val skipped: Int = 0,
    val unchanged: Int = 0,
    @SerialName("skipped_names") val skippedNames: List<String> = emptyList(),
)

/** `POST files/copy`: 200 (done) or 202 (queued). */
@Serializable
data class CopyResult(
    val copied: Int = 0,
    val renamed: Int = 0,
    val replaced: Int = 0,
    val merged: Int = 0,
    val skipped: Int = 0,
    val files: Int = 0,
    val folders: Int = 0,
    val bytes: Long = 0,
    @SerialName("skipped_names") val skippedNames: List<String> = emptyList(),
    val ids: List<String> = emptyList(),
    val queued: Boolean = false,
    val job: String? = null,
    val nodes: Int? = null,
)

/** One clash of a move/copy with `on_conflict: fail`. */
@Serializable
data class MoveConflict(
    val id: String,
    val name: String = "",
    val type: String = "file",
    val size: Long? = null,
    @SerialName("modified_at") val modifiedAt: String? = null,
    val existing: ConflictExisting? = null,
)

@Serializable
data class ConflictExisting(
    val id: String? = null,
    val type: String = "file",
    val size: Long? = null,
    @SerialName("modified_at") val modifiedAt: String? = null,
)

@Serializable
data class CopyJob(
    val id: String? = null,
    val state: String = "queued",
    val items: Int = 0,
    @SerialName("target_id") val targetId: String? = null,
    @SerialName("target_name") val targetName: String? = null,
    @SerialName("queued_at") val queuedAt: String? = null,
    @SerialName("finished_at") val finishedAt: String? = null,
    val summary: CopyResult? = null,
    val code: String? = null,
)

@Serializable
data class CopyJobsResponse(val jobs: List<CopyJob> = emptyList())

@Serializable
data class TrashResult(
    val trashed: List<String> = emptyList(),
    val missing: List<String> = emptyList(),
)

@Serializable
data class RestoreResult(
    val restored: List<FileItem> = emptyList(),
    val missing: List<String> = emptyList(),
)

@Serializable
data class DeleteResult(
    val deleted: List<String> = emptyList(),
    val missing: List<String> = emptyList(),
)

@Serializable
data class EmptyTrashResult(val deleted: Int = 0)

@Serializable
data class SignedLink(
    val url: String,
    @SerialName("expires_at") val expiresAt: String? = null,
)

@Serializable
data class VersionFile(
    val id: String,
    val name: String = "",
    val size: Long? = null,
    @SerialName("mime_type") val mimeType: String? = null,
    @SerialName("modified_at") val modifiedAt: String? = null,
    @SerialName("is_trashed") val isTrashed: Boolean = false,
    val etag: String? = null,
)

@Serializable
data class FileVersion(
    val id: String,
    val version: Int,
    val size: Long = 0,
    @SerialName("mime_type") val mimeType: String? = null,
    val sha256: String? = null,
    @SerialName("modified_at") val modifiedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class VersionsResponse(
    val file: VersionFile? = null,
    val keep: Int? = null,
    @SerialName("min_interval") val minInterval: Int? = null,
    val count: Int = 0,
    @SerialName("total_size") val totalSize: Long = 0,
    val truncated: Boolean = false,
    val versions: List<FileVersion> = emptyList(),
)

@Serializable
data class RestoreVersionResponse(
    val restored: Int? = null,
    val item: FileItem? = null,
)

@Serializable
data class LookupFile(
    val id: String,
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("parent_path") val parentPath: String? = null,
    val name: String = "",
    val size: Long? = null,
    @SerialName("modified_at") val modifiedAt: String? = null,
    @SerialName("is_trashed") val isTrashed: Boolean = false,
)

@Serializable
data class LookupResult(
    val sha256: String,
    val size: Long? = null,
    val found: Boolean = false,
    val files: List<LookupFile> = emptyList(),
)

@Serializable
data class LookupResponse(val results: List<LookupResult> = emptyList())

/** An upload session, or the completion shape when `complete` is true. */
@Serializable
data class UploadSession(
    val id: String? = null,
    val complete: Boolean = false,
    val offset: Long = 0,
    val size: Long = 0,
    val name: String? = null,
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("on_conflict") val onConflict: String? = null,
    @SerialName("chunk_size") val chunkSize: Long? = null,
    @SerialName("max_chunk") val maxChunk: Long? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    val outcome: String? = null,
    val item: FileItem? = null,
)

@Serializable
data class UploadCheckConflict(
    val index: Int,
    val name: String? = null,
    val reason: String = "conflict",
    val path: String? = null,
    val existing: FileItem? = null,
)

@Serializable
data class UploadCheckInvalid(val index: Int, val reason: String? = null)

@Serializable
data class UploadCheckResponse(
    val conflicts: List<UploadCheckConflict> = emptyList(),
    val invalid: List<UploadCheckInvalid> = emptyList(),
)

@Serializable
data class Change(
    val seq: Long = 0,
    val op: String,
    val id: String,
    @SerialName("parent_id") val parentId: String? = null,
    val item: FileItem? = null,
)

@Serializable
data class ChangesResponse(
    val cursor: String,
    @SerialName("has_more") val hasMore: Boolean = false,
    val changes: List<Change> = emptyList(),
)

@Serializable
data class ShareFile(
    val id: String,
    val name: String = "",
    val type: String = "file",
    @SerialName("mime_type") val mimeType: String? = null,
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("is_trashed") val isTrashed: Boolean = false,
)

@Serializable
data class Share(
    val id: String,
    val token: String? = null,
    val url: String = "",
    val permission: String = "download",
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("is_expired") val isExpired: Boolean = false,
    @SerialName("has_password") val hasPassword: Boolean = false,
    @SerialName("access_count") val accessCount: Int = 0,
    @SerialName("uploads_count") val uploadsCount: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    val file: ShareFile? = null,
)

@Serializable
data class ShareCounts(val total: Int = 0, val active: Int = 0)

@Serializable
data class SharesPage(
    val items: List<Share> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
    val counts: ShareCounts? = null,
)

@Serializable
data class FileSharesResponse(
    val file: ShareFile? = null,
    val shares: List<Share> = emptyList(),
    @SerialName("upload_available") val uploadAvailable: Boolean = false,
)

@Serializable
data class ShareResponse(val share: Share)

@Serializable
data class StorageBreakdown(val files: Long = 0, val trash: Long = 0, val versions: Long = 0)

@Serializable
data class StorageInfo(
    val used: Long = 0,
    val quota: Long = 0,
    val available: Long? = null,
    val breakdown: StorageBreakdown? = null,
    @SerialName("disk_free") val diskFree: Long? = null,
    @SerialName("disk_reserve") val diskReserve: Long? = null,
    @SerialName("files_without_checksum") val filesWithoutChecksum: Long = 0,
)

// ---- capabilities --------------------------------------------------------

@Serializable
data class CapServer(
    val name: String? = null,
    @SerialName("base_url") val baseUrl: String? = null,
    val time: String? = null,
)

@Serializable
data class UploadLimits(
    @SerialName("chunk_size") val chunkSize: Long = 16L * 1024 * 1024,
    @SerialName("max_chunk") val maxChunk: Long = 32L * 1024 * 1024,
    @SerialName("max_file_size") val maxFileSize: Long = 0,
    @SerialName("max_open_sessions") val maxOpenSessions: Int = 20,
    @SerialName("session_ttl_hours") val sessionTtlHours: Int = 72,
)

@Serializable
data class CapLimits(
    @SerialName("page_size_default") val pageSizeDefault: Int = 200,
    @SerialName("page_size_max") val pageSizeMax: Int = 1000,
    @SerialName("search_page_size_max") val searchPageSizeMax: Int = 500,
    @SerialName("bulk_ids_max") val bulkIdsMax: Int = 1000,
    @SerialName("lookup_max") val lookupMax: Int = 1000,
    @SerialName("changes_page_max") val changesPageMax: Int = 1000,
    @SerialName("changes_retention_days") val changesRetentionDays: Int = 30,
    @SerialName("name_max_length") val nameMaxLength: Int = 255,
    @SerialName("path_segments_max") val pathSegmentsMax: Int = 50,
    val upload: UploadLimits = UploadLimits(),
    @SerialName("storage_quota") val storageQuota: Long = 0,
    @SerialName("versions_keep") val versionsKeep: Int = 10,
    @SerialName("trash_retention_days") val trashRetentionDays: Int = 30,
    @SerialName("signed_link_ttl_max") val signedLinkTtlMax: Int = 86400,
)

@Serializable
data class CapSearch(
    val types: List<String> = emptyList(),
    val dates: List<String> = emptyList(),
    val sizes: List<String> = emptyList(),
    val sorts: List<String> = emptyList(),
)

@Serializable
data class Capabilities(
    @SerialName("api_version") val apiVersion: Int = 1,
    @SerialName("api_revision") val apiRevision: Int = 1,
    val server: CapServer? = null,
    val features: Map<String, Boolean> = emptyMap(),
    val limits: CapLimits = CapLimits(),
    @SerialName("conflict_policies") val conflictPolicies: Map<String, List<String>> = emptyMap(),
    val search: CapSearch = CapSearch(),
    @SerialName("share_permissions") val sharePermissions: List<String> = emptyList(),
)

// ---- device API ----------------------------------------------------------

@Serializable
data class User(val id: Long = 0, val name: String = "", val email: String = "")

@Serializable
data class Device(
    val id: String,
    val name: String = "",
    val platform: String = "android",
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("last_used_at") val lastUsedAt: String? = null,
    @SerialName("last_ip") val lastIp: String? = null,
    @SerialName("revoked_at") val revokedAt: String? = null,
    @SerialName("webdav_password") val webdavPassword: Boolean = false,
    val settings: DeviceSettings? = null,
)

@Serializable
data class MeWebdav(val url: String? = null, val enabled: Boolean = false)

@Serializable
data class MeUploads(
    @SerialName("protocol_version") val protocolVersion: Int = 1,
    val url: String? = null,
    val available: Boolean = false,
    @SerialName("chunk_size") val chunkSize: Long? = null,
    @SerialName("max_chunk_size") val maxChunkSize: Long? = null,
    @SerialName("device_token") val deviceToken: Boolean = false,
)

@Serializable
data class QuickLogin(val enabled: Boolean = true, @SerialName("ttl_seconds") val ttlSeconds: Int = 120)

@Serializable
data class MeServer(
    val name: String? = null,
    @SerialName("base_url") val baseUrl: String? = null,
    @SerialName("api_version") val apiVersion: Int = 1,
    @SerialName("api_revision") val apiRevision: Int = 1,
    @SerialName("capabilities_url") val capabilitiesUrl: String? = null,
    val webdav: MeWebdav? = null,
    val uploads: MeUploads? = null,
    @SerialName("quick_login") val quickLogin: QuickLogin? = null,
)

@Serializable
data class MeResponse(
    val user: User = User(),
    val device: Device,
    val server: MeServer = MeServer(),
)

@Serializable
data class PairWebdav(
    val url: String? = null,
    val username: String? = null,
    val password: String? = null,
    @SerialName("app_password_id") val appPasswordId: Long? = null,
)

@Serializable
data class PairResponse(
    val token: String,
    @SerialName("token_type") val tokenType: String = "Bearer",
    val device: Device,
    val webdav: PairWebdav? = null,
    val user: User = User(),
    val server: MeServer = MeServer(),
)

@Serializable
data class DeviceResponse(val device: Device)

@Serializable
data class BackupStatus(
    @SerialName("last_run_at") val lastRunAt: String? = null,
    @SerialName("last_success_at") val lastSuccessAt: String? = null,
    @SerialName("last_error") val lastError: String? = null,
    @SerialName("uploaded_total") val uploadedTotal: Long = 0,
    val pending: Long = 0,
)

@Serializable
data class CameraBackupSettings(
    val enabled: Boolean = false,
    @SerialName("folder_id") val folderId: String? = null,
    @SerialName("folder_path") val folderPath: String? = null,
    @SerialName("folder_status") val folderStatus: String? = null,
    val subfolders: String = "year_month",
    @SerialName("include_videos") val includeVideos: Boolean = true,
    @SerialName("wifi_only") val wifiOnly: Boolean = true,
    @SerialName("charging_only") val chargingOnly: Boolean = false,
    @SerialName("on_conflict") val onConflict: String = "keep_both",
    val status: BackupStatus? = null,
)

@Serializable
data class DeviceSettings(
    @SerialName("camera_backup") val cameraBackup: CameraBackupSettings? = null,
    @SerialName("offline_folders") val offlineFolders: List<String>? = null,
)

@Serializable
data class DeviceSettingsResponse(
    val settings: DeviceSettings = DeviceSettings(),
    @SerialName("updated_at") val updatedAt: String? = null,
)

// ---- appearance ---------------------------------------------------------

/** The account's theme, shared with the web app (capability `appearance_sync`). */
@Serializable
data class AppearanceResponse(
    /** "system", "light" or "dark"; anything else is read as "system" (core/ThemeSync.normalize). */
    @Serializable(with = TolerantString::class) val appearance: String? = null,
)

// ---- quick sign-in ------------------------------------------------------

@Serializable
data class PendingLoginRequest(
    val id: String,
    @SerialName("browser_family") val browserFamily: String? = null,
    @SerialName("for_this_account") val forThisAccount: Boolean = false,
    @SerialName("age_seconds") val ageSeconds: Long = 0,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("expires_in") val expiresIn: Long = 0,
)

@Serializable
data class PendingLoginRequests(
    @SerialName("login_requests") val loginRequests: List<PendingLoginRequest> = emptyList(),
)

@Serializable
data class LoginRequestInfo(
    val id: String,
    val ip: String? = null,
    val browser: String? = null,
    val system: String? = null,
    @SerialName("user_agent") val userAgent: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("expires_in") val expiresIn: Long = 0,
    @SerialName("match_number") val matchNumber: Int? = null,
)

@Serializable
data class LoginRequestDetail(
    val status: String,
    @SerialName("login_request") val loginRequest: LoginRequestInfo? = null,
)

/** The JSON error shape. */
@Serializable
data class ApiErrorBody(
    val code: String = "unknown",
    val message: String = "",
    val errors: JsonObject? = null,
)

// ---- app updates (app_updates) ---------------------------------------------

/** `GET /api/v1/app/android/latest`: the newest published build of the app. */
@Serializable
data class AppRelease(
    @SerialName("package_name") val packageName: String = "",
    @SerialName("version_code") val versionCode: Long = 0,
    @SerialName("version_name") val versionName: String = "",
    @SerialName("file_name") val fileName: String = "",
    val size: Long = 0,
    val sha256: String = "",
    @SerialName("min_sdk") val minSdk: Int = 1,
    @SerialName("target_sdk") val targetSdk: Int = 0,
    @SerialName("signing_cert_sha256") val signingCertSha256: String = "",
    val notes: ReleaseNotes = ReleaseNotes(),
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("apk_url") val apkUrl: String? = null,
) {
    /** The notes in the phone's language (Italian or English), the other one when empty. */
    fun notesFor(language: String): String {
        val preferred = if (language == "it") notes.italian else notes.english
        val other = if (language == "it") notes.english else notes.italian
        return preferred.ifBlank { other }.trim()
    }
}

@Serializable
data class ReleaseNotes(
    @SerialName("it") val italian: String = "",
    @SerialName("en") val english: String = "",
)


// ---- photos and albums (docs/mobile-api.md "Photos and albums") ----

@Serializable
data class PhotoCamera(val make: String? = null, val model: String? = null, val lens: String? = null)

@Serializable
data class PhotoExposure(
    @SerialName("focal_length_mm") val focalLengthMm: Double? = null,
    val aperture: Double? = null,
    @SerialName("exposure_time") val exposureTime: Double? = null,
    val iso: Int? = null,
    val flash: Boolean? = null,
)

@Serializable
data class PhotoGps(val lat: Double? = null, val lng: Double? = null, val alt: Double? = null) {
    /** Both coordinates known and in range. */
    val isValid: Boolean
        get() = lat != null && lng != null && !lat.isNaN() && !lng.isNaN() && lat in -90.0..90.0 && lng in -180.0..180.0
}

@Serializable
data class PhotoPlace(
    val city: String? = null,
    val region: String? = null,
    val country: String? = null,
    @SerialName("country_code") val countryCode: String? = null,
)

@Serializable
data class PhotosPage(
    val items: List<FileItem> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
    val undated: Int? = null,
)

/** Cover of an album, place or automatic album. */
@Serializable
data class PhotoCover(
    val id: String? = null,
    val kind: String? = null,
    @SerialName("thumbnail_url") val thumbnailUrl: String? = null,
)

@Serializable
data class PlaceCity(
    val id: Long = 0,
    val name: String = "",
    val region: String? = null,
    val count: Int = 0,
    @SerialName("album_key") val albumKey: String = "",
    val cover: PhotoCover? = null,
)

@Serializable
data class PlaceCountry(
    val code: String = "",
    val name: String = "",
    val count: Int = 0,
    @SerialName("album_key") val albumKey: String = "",
    val cover: PhotoCover? = null,
    val cities: List<PlaceCity> = emptyList(),
)

@Serializable
data class PlacesResponse(val countries: List<PlaceCountry> = emptyList())

/** Rows `[id, lat, lng, thumbnail version or null, video 0/1]`. */
@Serializable
data class PhotoMapResponse(val points: List<kotlinx.serialization.json.JsonArray> = emptyList())

@Serializable
data class AutoAlbum(
    val key: String = "",
    val type: String = "",
    val section: String = "",
    val title: String = "",
    val count: Int = 0,
    val from: String? = null,
    val to: String? = null,
    val cover: PhotoCover? = null,
)

@Serializable
data class AutoAlbumsResponse(val albums: List<AutoAlbum> = emptyList())

@Serializable
data class Album(
    val id: String,
    val name: String = "",
    val count: Int = 0,
    @SerialName("cover_file_id") val coverFileId: String? = null,
    val cover: PhotoCover? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class AlbumsResponse(val albums: List<Album> = emptyList())

/** Items of a manual or automatic album (the album object itself is not needed here). */
@Serializable
data class AlbumItemsPage(
    val items: List<FileItem> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

// ---- people (docs/mobile-api.md "People", capability people, rev 3) ----

@Serializable
data class Person(
    val id: Long,
    val name: String? = null,
    val hidden: Boolean = false,
    val photos: Int = 0,
    val faces: Int = 0,
    @SerialName("cover_face_id") val coverFaceId: Long? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    val from: String? = null,
    val to: String? = null,
)

/** state "ok", or "off" when the owner switched People off on the web. */
@Serializable
data class PeopleResponse(val state: String = "off", val people: List<Person> = emptyList())

@Serializable
data class PersonResponse(val person: Person? = null)

@Serializable
data class PersonPhotosPage(
    val person: Person? = null,
    val items: List<FileItem> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class Face(
    val id: Long,
    @SerialName("file_id") val fileId: String? = null,
    @SerialName("picture_url") val pictureUrl: String? = null,
)

@Serializable
data class FacesResponse(val faces: List<Face> = emptyList())

/** person: where the faces went; source: the person they left (null when it has no face left). */
@Serializable
data class MoveFacesResult(val person: Person? = null, val source: Person? = null)

// ---- photo cleanup (docs/mobile-api.md "Photo cleanup", capability photo_cleanup, rev 3) ----

@Serializable
data class ShotQuality(
    @Serializable(with = TolerantInt::class) val score: Int? = null,
    @Serializable(with = TolerantDouble::class) val sharpness: Double? = null,
    val flags: List<String> = emptyList(),
)

/** The fields a burst item adds to the photo item. */
@Serializable
data class ShotExtras(
    val quality: ShotQuality? = null,
    val notes: List<String> = emptyList(),
    val shared: Boolean = false,
)

@Serializable
data class BurstGroupRaw(
    val key: String = "",
    val count: Int = 0,
    val bytes: Long = 0,
    val suggested: String? = null,
    val reasons: List<String> = emptyList(),
    val items: List<JsonObject> = emptyList(),
)

@Serializable
data class BurstsPage(
    val tier: String = "bursts",
    val total: Int = 0,
    val groups: List<BurstGroupRaw> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class BurstDismissResult(val tier: String = "bursts", val signature: String = "", val ids: List<String> = emptyList())
