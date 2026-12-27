package dev.tidebox.app.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Local camera backup configuration (mirrored to the server's device settings). */
data class BackupConfig(
    val enabled: Boolean = false,
    val folderId: String? = null,
    val folderPath: String? = null,
    /** MediaStore bucket ids to back up; empty = every album. */
    val buckets: Set<String> = emptySet(),
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val includeVideos: Boolean = true,
    /** `none` or `year_month`. */
    val subfolders: String = "year_month",
    /** `keep_both` or `skip`. */
    val onConflict: String = "keep_both",
    /** Back up the photos already on the phone when the backup was turned on too (the default). */
    val includeExisting: Boolean = true,
    /** Epoch seconds when the backup was turned on (photos added later are new). */
    val enabledSince: Long = 0,
    /** Set when the server reported the target folder as trashed/missing. */
    val pausedReason: String? = null,
)

/** App preferences (non-secret), stored with DataStore. */
class AppSettings(context: Context) {
    private val store = context.applicationContext.dataStore

    val data: Flow<Preferences> = store.data

    // ---- browser ----
    val sort: Flow<String> = store.data.map { it[SORT] ?: "name" }
    val viewMode: Flow<String> = store.data.map { it[VIEW_MODE] ?: "list" }
    suspend fun setSort(v: String) = store.edit { it[SORT] = v }
    suspend fun setViewMode(v: String) = store.edit { it[VIEW_MODE] = v }

    // ---- uploads ----
    /** Upload policy when the name is taken: fail / keep_both / skip / replace. */
    val uploadConflict: Flow<String> = store.data.map { it[UPLOAD_CONFLICT] ?: "keep_both" }
    suspend fun setUploadConflict(v: String) = store.edit { it[UPLOAD_CONFLICT] = v }
    val uploadWifiOnly: Flow<Boolean> = store.data.map { it[UPLOAD_WIFI_ONLY] ?: false }
    suspend fun setUploadWifiOnly(v: Boolean) = store.edit { it[UPLOAD_WIFI_ONLY] = v }
    /** Upload photos and videos with their original location (EXIF GPS); see upload/MediaLocation. */
    val keepPhotoLocation: Flow<Boolean> = store.data.map { it[KEEP_PHOTO_LOCATION] ?: true }
    suspend fun setKeepPhotoLocation(v: Boolean) = store.edit { it[KEEP_PHOTO_LOCATION] = v }

    // ---- app lock ----
    val appLock: Flow<Boolean> = store.data.map { it[APP_LOCK] ?: false }
    suspend fun setAppLock(v: Boolean) = store.edit { it[APP_LOCK] = v }

    // ---- appearance ----
    /** Last known account theme (system / light / dark, see ThemeSync): the first frame is right, also offline. */
    val appearance: Flow<String> = store.data.map { it[APPEARANCE] ?: "system" }
    suspend fun setAppearance(v: String) = store.edit { it[APPEARANCE] = v }

    // ---- offline ----
    val offlineWifiOnly: Flow<Boolean> = store.data.map { it[OFFLINE_WIFI_ONLY] ?: false }
    suspend fun setOfflineWifiOnly(v: Boolean) = store.edit { it[OFFLINE_WIFI_ONLY] = v }
    suspend fun changesCursor(): String? = store.data.first()[CHANGES_CURSOR]
    suspend fun setChangesCursor(v: String?) = store.edit { if (v == null) it.remove(CHANGES_CURSOR) else it[CHANGES_CURSOR] = v }
    val lastOfflineSync: Flow<Long> = store.data.map { it[LAST_OFFLINE_SYNC] ?: 0L }
    suspend fun setLastOfflineSync(v: Long) = store.edit { it[LAST_OFFLINE_SYNC] = v }

    // ---- camera backup ----
    val backup: Flow<BackupConfig> = store.data.map { p ->
        BackupConfig(
            enabled = p[B_ENABLED] ?: false,
            folderId = p[B_FOLDER_ID],
            folderPath = p[B_FOLDER_PATH],
            buckets = p[B_BUCKETS] ?: emptySet(),
            wifiOnly = p[B_WIFI] ?: true,
            chargingOnly = p[B_CHARGING] ?: false,
            includeVideos = p[B_VIDEOS] ?: true,
            subfolders = p[B_SUBFOLDERS] ?: "year_month",
            onConflict = p[B_CONFLICT] ?: "keep_both",
            includeExisting = p[B_EXISTING] ?: true,
            enabledSince = p[B_SINCE] ?: 0L,
            pausedReason = p[B_PAUSED],
        )
    }

    suspend fun backupConfig(): BackupConfig = backup.first()

    suspend fun updateBackup(transform: (BackupConfig) -> BackupConfig) {
        store.edit { p ->
            val cur = BackupConfig(
                enabled = p[B_ENABLED] ?: false,
                folderId = p[B_FOLDER_ID],
                folderPath = p[B_FOLDER_PATH],
                buckets = p[B_BUCKETS] ?: emptySet(),
                wifiOnly = p[B_WIFI] ?: true,
                chargingOnly = p[B_CHARGING] ?: false,
                includeVideos = p[B_VIDEOS] ?: true,
                subfolders = p[B_SUBFOLDERS] ?: "year_month",
                onConflict = p[B_CONFLICT] ?: "keep_both",
                includeExisting = p[B_EXISTING] ?: true,
                enabledSince = p[B_SINCE] ?: 0L,
                pausedReason = p[B_PAUSED],
            )
            val n = transform(cur)
            p[B_ENABLED] = n.enabled
            if (n.folderId == null) p.remove(B_FOLDER_ID) else p[B_FOLDER_ID] = n.folderId
            if (n.folderPath == null) p.remove(B_FOLDER_PATH) else p[B_FOLDER_PATH] = n.folderPath
            p[B_BUCKETS] = n.buckets
            p[B_WIFI] = n.wifiOnly
            p[B_CHARGING] = n.chargingOnly
            p[B_VIDEOS] = n.includeVideos
            p[B_SUBFOLDERS] = n.subfolders
            p[B_CONFLICT] = n.onConflict
            p[B_EXISTING] = n.includeExisting
            p[B_SINCE] = n.enabledSince
            if (n.pausedReason == null) p.remove(B_PAUSED) else p[B_PAUSED] = n.pausedReason
        }
    }

    /** Cached capabilities document (JSON) so the app starts offline. */
    suspend fun cachedCapabilities(): String? = store.data.first()[CAPS_JSON]
    suspend fun setCachedCapabilities(v: String?) = store.edit { if (v == null) it.remove(CAPS_JSON) else it[CAPS_JSON] = v }

    suspend fun clearAll() = store.edit { it.clear() }

    private companion object {
        val SORT = stringPreferencesKey("sort")
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val UPLOAD_CONFLICT = stringPreferencesKey("upload_conflict")
        val UPLOAD_WIFI_ONLY = booleanPreferencesKey("upload_wifi_only")
        val KEEP_PHOTO_LOCATION = booleanPreferencesKey("keep_photo_location")
        val APP_LOCK = booleanPreferencesKey("app_lock")
        val APPEARANCE = stringPreferencesKey("appearance")
        val OFFLINE_WIFI_ONLY = booleanPreferencesKey("offline_wifi_only")
        val CHANGES_CURSOR = stringPreferencesKey("changes_cursor")
        val LAST_OFFLINE_SYNC = longPreferencesKey("last_offline_sync")
        val CAPS_JSON = stringPreferencesKey("caps_json")
        val B_ENABLED = booleanPreferencesKey("backup_enabled")
        val B_FOLDER_ID = stringPreferencesKey("backup_folder_id")
        val B_FOLDER_PATH = stringPreferencesKey("backup_folder_path")
        val B_BUCKETS = stringSetPreferencesKey("backup_buckets")
        val B_WIFI = booleanPreferencesKey("backup_wifi_only")
        val B_CHARGING = booleanPreferencesKey("backup_charging_only")
        val B_VIDEOS = booleanPreferencesKey("backup_include_videos")
        val B_SUBFOLDERS = stringPreferencesKey("backup_subfolders")
        val B_CONFLICT = stringPreferencesKey("backup_on_conflict")
        val B_EXISTING = booleanPreferencesKey("backup_include_existing")
        val B_SINCE = longPreferencesKey("backup_enabled_since")
        val B_PAUSED = stringPreferencesKey("backup_paused_reason")
    }
}
