package dev.tidebox.app.backup

import android.provider.MediaStore
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import dev.tidebox.app.AppGraph
import dev.tidebox.app.core.BackupConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** Camera backup scheduling (off by default). */
class CameraBackupManager(private val graph: AppGraph) {
    private val workManager get() = WorkManager.getInstance(graph.context)

    /**
     * (Re)schedules or cancels the backup work after a settings change. With
     * [keepRun] (nothing changed: the app was opened or updated) a pass that is
     * running goes on.
     */
    fun reschedule(keepRun: Boolean = false) {
        graph.appScope.launch { apply(keepRun) }
    }

    /**
     * Runs a backup pass now. A pass already running is left alone (replacing
     * it would cancel it halfway, before it reports anything).
     */
    fun runNow() {
        graph.appScope.launch {
            val config = graph.settings.backupConfig()
            if (!isActive(config)) return@launch
            if (ALL_WORK.any { isRunning(it) }) return@launch
            val builder = OneTimeWorkRequestBuilder<CameraBackupWorker>()
                .setInputData(workDataOf(CameraBackupWorker.KEY_MANUAL to true))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            // Asked for by the user: start at once. Expedited work accepts only a
            // network constraint, so "only while charging" keeps the ordinary path.
            val request = if (config.chargingOnly) {
                builder.setConstraints(constraints(config, withTriggers = false)).build()
            } else {
                builder.setConstraints(networkOnly(config))
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()
            }
            workManager.enqueueUniqueWork(NOW_WORK, ExistingWorkPolicy.REPLACE, request)
        }
    }

    private fun isActive(config: BackupConfig): Boolean =
        config.enabled && config.folderId != null && config.pausedReason == null &&
            graph.sessions.isPaired && MediaSource.hasAccess(graph.context)

    private suspend fun isRunning(name: String): Boolean =
        workManager.getWorkInfosForUniqueWorkFlow(name).first().any { it.state == WorkInfo.State.RUNNING }

    private suspend fun apply(keepRun: Boolean) {
        val config = graph.settings.backupConfig()
        if (!isActive(config)) {
            cancelAll()
            return
        }
        val periodic = PeriodicWorkRequestBuilder<CameraBackupWorker>(1, TimeUnit.HOURS)
            .setConstraints(constraints(config, withTriggers = false))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, periodic)
        // Replacing a trigger run would cancel it halfway; it arms the next trigger itself when it ends.
        if (keepRun && isRunning(TRIGGER_WORK)) return
        armTrigger(config)
    }

    /**
     * One-time work started by a change in MediaStore (a new photo). Re-armed at
     * the end of every run; REPLACE also refreshes changed constraints.
     */
    fun armTrigger(config: BackupConfig, fromRunningWork: Boolean = false, fromTriggerRun: Boolean = false) {
        if (!isActive(config)) return
        val request = OneTimeWorkRequestBuilder<CameraBackupWorker>()
            .addTag(TRIGGER_TAG)
            .setConstraints(constraints(config, withTriggers = true))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        // From inside a trigger run, REPLACE would cancel that very run: append after it instead.
        // From the settings/app start, REPLACE refreshes the constraints and keeps one pending trigger.
        // From another run (periodic, "now"), KEEP leaves a pending trigger alone.
        val policy = when {
            fromTriggerRun -> ExistingWorkPolicy.APPEND_OR_REPLACE
            fromRunningWork -> ExistingWorkPolicy.KEEP
            else -> ExistingWorkPolicy.REPLACE
        }
        workManager.enqueueUniqueWork(TRIGGER_WORK, policy, request)
    }

    fun cancelAll() {
        workManager.cancelUniqueWork(PERIODIC_WORK)
        workManager.cancelUniqueWork(TRIGGER_WORK)
        workManager.cancelUniqueWork(NOW_WORK)
    }

    private fun networkOnly(config: BackupConfig): Constraints = Constraints.Builder()
        .setRequiredNetworkType(if (config.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .build()

    private fun constraints(config: BackupConfig, withTriggers: Boolean): Constraints {
        val builder = Constraints.Builder()
            .setRequiredNetworkType(if (config.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(config.chargingOnly)
            .setRequiresBatteryNotLow(true)
        if (withTriggers) {
            builder.addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
            if (config.includeVideos) builder.addContentUriTrigger(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
            builder.setTriggerContentUpdateDelay(30, TimeUnit.SECONDS)
            builder.setTriggerContentMaxDelay(5, TimeUnit.MINUTES)
        }
        return builder.build()
    }

    companion object {
        const val PERIODIC_WORK = "camera-backup"
        const val TRIGGER_WORK = "camera-backup-trigger"
        const val NOW_WORK = "camera-backup-now"
        const val TRIGGER_TAG = "camera-backup-trigger"
        val ALL_WORK = listOf(PERIODIC_WORK, TRIGGER_WORK, NOW_WORK)
    }
}
