package dev.tidebox.app.backup

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What a camera backup run is doing right now (shown live in the backup settings). */
enum class BackupPhase { IDLE, SCANNING, HASHING, CHECKING, UPLOADING }

/**
 * What the last run saw. Totals are about the photos and videos in scope
 * (chosen albums, cut-off applied); `uploaded` and `failed` are this run's.
 */
data class BackupRunStats(
    /** Photos and videos visible to the app in the chosen albums. */
    val found: Int = 0,
    /** Left out because they were already on the phone when the backup was turned on ("new photos only"). */
    val beforeStart: Int = 0,
    /** The server already has them (same content, anywhere in the account): not uploaded again. */
    val onServer: Int = 0,
    /** Uploaded by this phone, in this run or earlier. */
    val backedUp: Int = 0,
    /** Waiting to be uploaded when the upload step started. */
    val queued: Int = 0,
    /** Uploaded in this run. */
    val uploaded: Int = 0,
    /** Failed in this run (retried by the next runs). */
    val failed: Int = 0,
    /** Given up (too large, unreadable after several attempts...). */
    val skipped: Int = 0,
    /** Still to do after the run. */
    val pending: Int = 0,
    /** Why items failed or were skipped, with how many each. */
    val reasons: Map<String, Int> = emptyMap(),
    /** Only the photos the user selected are visible (Android 14+ partial access). */
    val partialAccess: Boolean = false,
    /** The run was stopped by the system before the end (it resumes next time). */
    val interrupted: Boolean = false,
)

/** The local record of the last camera backup run (shown in the backup settings). */
data class BackupRunStatus(
    val lastRunAt: Long = 0,
    val lastSuccessAt: Long = 0,
    val lastError: String? = null,
    val running: Boolean = false,
    val phase: BackupPhase = BackupPhase.IDLE,
    val done: Int = 0,
    val total: Int = 0,
    val stats: BackupRunStats? = null,
)

/** Kept in plain SharedPreferences: nothing secret, read by the settings screen. */
class BackupStatusStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("camera_backup_status", Context.MODE_PRIVATE)
    private val _status = MutableStateFlow(read())
    val status: StateFlow<BackupRunStatus> = _status.asStateFlow()

    private fun read() = BackupRunStatus(
        lastRunAt = prefs.getLong("last_run_at", 0),
        lastSuccessAt = prefs.getLong("last_success_at", 0),
        lastError = prefs.getString("last_error", null),
        stats = readStats(prefs),
    )

    fun setRunning(running: Boolean) {
        _status.value = _status.value.copy(running = running, phase = if (running) _status.value.phase else BackupPhase.IDLE)
    }

    /** Live progress of the running pass. */
    fun setPhase(phase: BackupPhase, done: Int = 0, total: Int = 0) {
        _status.value = _status.value.copy(running = true, phase = phase, done = done, total = total)
    }

    /** Saves what the run saw so far (also mid-run, so an interrupted run still shows its numbers). */
    fun saveStats(stats: BackupRunStats) {
        prefs.edit {
            putInt("s_found", stats.found)
            putInt("s_before_start", stats.beforeStart)
            putInt("s_on_server", stats.onServer)
            putInt("s_backed_up", stats.backedUp)
            putInt("s_queued", stats.queued)
            putInt("s_uploaded", stats.uploaded)
            putInt("s_failed", stats.failed)
            putInt("s_skipped", stats.skipped)
            putInt("s_pending", stats.pending)
            putString("s_reasons", stats.reasons.entries.joinToString(RS) { "${it.key.replace(RS, " ").replace(US, " ")}$US${it.value}" })
            putBoolean("s_partial", stats.partialAccess)
            putBoolean("s_interrupted", stats.interrupted)
            putBoolean("s_present", true)
        }
        _status.value = _status.value.copy(stats = stats)
    }

    fun finished(error: String?) {
        val now = System.currentTimeMillis()
        prefs.edit {
            putLong("last_run_at", now)
            if (error == null) {
                putLong("last_success_at", now)
                remove("last_error")
            } else {
                putString("last_error", error)
            }
        }
        _status.value = read().copy(running = false)
    }

    /** The "restore settings from the server" offer is made once per install. */
    var restoreOffered: Boolean
        get() = prefs.getBoolean("restore_offered", false)
        set(value) = prefs.edit { putBoolean("restore_offered", value) }

    fun clear() {
        prefs.edit { clear() }
        _status.value = BackupRunStatus()
    }

    companion object {
        private const val RS = "\u001E"
        private const val US = "\u001F"

        @Volatile private var instance: BackupStatusStore? = null

        fun get(context: Context): BackupStatusStore =
            instance ?: synchronized(this) {
                instance ?: BackupStatusStore(context.applicationContext).also { instance = it }
            }

        private fun readStats(prefs: SharedPreferences): BackupRunStats? {
            if (!prefs.getBoolean("s_present", false)) return null
            val reasons = (prefs.getString("s_reasons", null) ?: "").split(RS).mapNotNull { part ->
                val i = part.lastIndexOf(US)
                if (i <= 0) null else part.substring(0, i) to (part.substring(i + 1).toIntOrNull() ?: 0)
            }.toMap()
            return BackupRunStats(
                found = prefs.getInt("s_found", 0),
                beforeStart = prefs.getInt("s_before_start", 0),
                onServer = prefs.getInt("s_on_server", 0),
                backedUp = prefs.getInt("s_backed_up", 0),
                queued = prefs.getInt("s_queued", 0),
                uploaded = prefs.getInt("s_uploaded", 0),
                failed = prefs.getInt("s_failed", 0),
                skipped = prefs.getInt("s_skipped", 0),
                pending = prefs.getInt("s_pending", 0),
                reasons = reasons,
                partialAccess = prefs.getBoolean("s_partial", false),
                interrupted = prefs.getBoolean("s_interrupted", false),
            )
        }
    }
}
