package dev.tidebox.app.update

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.tidebox.app.core.AppJson
import dev.tidebox.app.data.api.AppRelease
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.updateStore: DataStore<Preferences> by preferencesDataStore(name = AppUpdates.STORE)

/** What the last update check found. */
enum class CheckResult {
    /** Never checked. */
    NEVER,

    /** The installed version is the newest (or nothing is published). */
    CURRENT,

    /** A newer version is published. */
    AVAILABLE,

    /** The server has no `app_updates`. */
    UNSUPPORTED,

    /** The check failed (see [UpdateInfo.lastError]). */
    ERROR,
}

/** The persisted state of the updater, for the settings screen. */
data class UpdateInfo(
    val autoDownloadWifi: Boolean = true,
    val lastCheckAt: Long = 0,
    val lastResult: CheckResult = CheckResult.NEVER,
    val lastError: String? = null,
    /** The newest release the server reported at the last successful check (null: none). */
    val latest: AppRelease? = null,
    /** Outcome of the last install attempt that did not end with the app being replaced. */
    val lastInstallError: String? = null,
)

/** Updater preferences and state (DataStore "updates"). */
class UpdateStore(context: Context) {
    private val store = context.applicationContext.updateStore

    val info: Flow<UpdateInfo> = store.data.map { p ->
        UpdateInfo(
            autoDownloadWifi = p[AUTO_DOWNLOAD] ?: true,
            lastCheckAt = p[LAST_CHECK] ?: 0L,
            lastResult = p[LAST_RESULT]?.let { name -> CheckResult.entries.firstOrNull { it.name == name } } ?: CheckResult.NEVER,
            lastError = p[LAST_ERROR],
            latest = p[LATEST]?.let { json -> runCatching { AppJson.decodeFromString(AppRelease.serializer(), json) }.getOrNull() },
            lastInstallError = p[INSTALL_ERROR],
        )
    }

    suspend fun current(): UpdateInfo = info.first()

    suspend fun setAutoDownloadWifi(value: Boolean) = store.edit { it[AUTO_DOWNLOAD] = value }

    /** A completed check: [latest] is what the server reported (null: nothing published). */
    suspend fun checked(at: Long, result: CheckResult, latest: AppRelease?) = store.edit {
        it[LAST_CHECK] = at
        it[LAST_RESULT] = result.name
        it.remove(LAST_ERROR)
        if (latest == null) it.remove(LATEST) else it[LATEST] = AppJson.encodeToString(AppRelease.serializer(), latest)
    }

    /** A failed check: the last known release stays. */
    suspend fun checkFailed(at: Long, message: String) = store.edit {
        it[LAST_CHECK] = at
        it[LAST_RESULT] = CheckResult.ERROR.name
        it[LAST_ERROR] = message
    }

    suspend fun notifiedVersion(): Long = store.data.first()[NOTIFIED] ?: 0L
    suspend fun setNotifiedVersion(code: Long) = store.edit { it[NOTIFIED] = code }

    suspend fun setInstallError(message: String?) = store.edit {
        if (message == null) it.remove(INSTALL_ERROR) else it[INSTALL_ERROR] = message
    }

    private companion object {
        val AUTO_DOWNLOAD = booleanPreferencesKey("auto_download_wifi")
        val LAST_CHECK = longPreferencesKey("last_check_at")
        val LAST_RESULT = stringPreferencesKey("last_result")
        val LAST_ERROR = stringPreferencesKey("last_error")
        val LATEST = stringPreferencesKey("latest_json")
        val NOTIFIED = longPreferencesKey("notified_version")
        val INSTALL_ERROR = stringPreferencesKey("install_error")
    }
}
