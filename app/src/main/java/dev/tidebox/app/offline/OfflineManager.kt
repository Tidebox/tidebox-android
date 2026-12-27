package dev.tidebox.app.offline

import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dev.tidebox.app.AppGraph
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.db.OfflineFileEntity
import dev.tidebox.app.data.db.OfflinePinEntity
import dev.tidebox.app.data.files.LocalPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray
import java.io.File
import java.util.concurrent.TimeUnit

/** "Available offline": pins, local copies and the periodic sync through the changes feed. */
class OfflineManager(private val graph: AppGraph) {
    private val dao get() = graph.db.offline()
    private val workManager get() = WorkManager.getInstance(graph.context)

    /** Schedules the periodic sync (every 15 minutes) when something is pinned. */
    fun ensureScheduled() {
        graph.appScope.launch { schedule() }
    }

    private suspend fun schedule() {
        val pins = dao.pins()
        if (pins.isEmpty() || !graph.sessions.isPaired) {
            workManager.cancelUniqueWork(PERIODIC_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<OfflineSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        // UPDATE keeps the schedule but applies a changed "Wi-Fi only" setting.
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    private suspend fun constraints(): Constraints {
        val wifiOnly = graph.settings.offlineWifiOnly.first()
        return Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
    }

    /** Runs a sync now (one-time work), after any sync already running. */
    fun syncNow() {
        graph.appScope.launch {
            if (dao.pins().isEmpty()) return@launch
            val request = OneTimeWorkRequestBuilder<OfflineSyncWorker>()
                .setConstraints(constraints())
                .setInputData(workDataOf(OfflineSyncWorker.KEY_FORCE to true))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            workManager.enqueueUniqueWork(ONE_TIME_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }

    suspend fun pin(item: FileItem) {
        if (!LocalPaths.isSafeId(item.id)) return
        dao.insertPin(OfflinePinEntity(id = item.id, name = item.name, isFolder = item.isFolder))
        val existing = dao.file(item.id)
        // The root row starts "pending": the sync lists (folder) or downloads (file) it in full.
        dao.upsert(
            OfflineFileEntity(
                id = item.id,
                parentId = item.parentId,
                pinId = item.id,
                name = item.name,
                isFolder = item.isFolder,
                mime = item.mimeType,
                size = item.size ?: 0,
                etag = existing?.etag,
                rev = item.rev,
                localPath = existing?.localPath,
                state = "pending",
            ),
        )
        mirrorToServer()
        schedule()
        syncNow()
    }

    suspend fun unpin(id: String) {
        val remainingPins = dao.pins().map { it.id }.filter { it != id }.toSet()
        withContext(Dispatchers.IO) {
            for (row in dao.filesOfPin(id)) {
                // A file or folder pinned on its own stays (it belongs to its own pin).
                if (row.id != id && row.id in remainingPins) continue
                deleteLocalCopy(row)
                dao.deleteFile(row.id)
            }
            dao.deleteFile(id)
            dao.deletePin(id)
        }
        mirrorToServer()
        schedule()
        // Items of a nested pin may have been re-attributed to the removed pin: let the sync re-check.
        if (remainingPins.isNotEmpty()) syncNow()
    }

    /** Ids of the pinned items. */
    fun pinnedIds(): Flow<Set<String>> = dao.observePinIds().map { it.toSet() }

    /** Ids of every item kept offline (pins and their content). */
    fun offlineIds(): Flow<Set<String>> =
        combine(dao.observePinIds(), dao.observeFileIds()) { pins, files -> pins.toSet() + files }

    /** Removes every pin and local copy. */
    suspend fun clearAll() {
        workManager.cancelUniqueWork(PERIODIC_WORK)
        workManager.cancelUniqueWork(ONE_TIME_WORK)
        withContext(Dispatchers.IO) {
            dao.deleteAllFiles()
            dao.deleteAllPins()
            graph.offlineDir().listFiles()?.forEach { it.deleteRecursively() }
        }
        graph.settings.setChangesCursor(null)
        mirrorToServer()
    }

    /** Deletes the local copy of [row] (only ever inside the offline directory). */
    fun deleteLocalCopy(row: OfflineFileEntity) {
        if (!LocalPaths.isSafeId(row.id)) return
        val dir = runCatching { LocalPaths.itemDir(graph.offlineDir(), row.id) }.getOrNull() ?: return
        dir.deleteRecursively()
        row.localPath?.let { path ->
            val f = File(path)
            val base = graph.offlineDir().canonicalPath + File.separator
            if (runCatching { f.canonicalPath.startsWith(base) }.getOrDefault(false)) f.delete()
        }
    }

    /** Tells the web app which folders this phone keeps offline (informational). */
    private fun mirrorToServer() {
        graph.appScope.launch {
            if (!graph.sessions.isPaired || !graph.server.has(Feature.DEVICE_SETTINGS)) return@launch
            try {
                val folders = dao.pins().filter { it.isFolder }.map { it.id }.take(500)
                val body = buildJsonObject { putJsonArray("offline_folders") { folders.forEach { add(it) } } }
                apiCall { graph.api().patchDeviceSettings(body) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i(TAG, "offline_folders not mirrored: ${e.message}")
            }
        }
    }

    companion object {
        const val PERIODIC_WORK = "offline-sync"
        const val ONE_TIME_WORK = "offline-sync-now"
        private const val TAG = "OfflineManager"
    }
}
