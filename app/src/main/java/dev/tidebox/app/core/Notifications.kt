package dev.tidebox.app.core

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dev.tidebox.app.R

object Notifications {
    /** Upload / download progress (foreground work). */
    const val CHANNEL_TRANSFERS = "transfers"
    /** Camera backup progress. */
    const val CHANNEL_BACKUP = "backup"
    /** Offline sync progress. */
    const val CHANNEL_SYNC = "sync"
    /** Things the user should act on (failed uploads, backup paused, sign-in requests). */
    const val CHANNEL_ALERTS = "alerts"

    const val ID_UPLOADS = 1001
    const val ID_BACKUP = 1002
    const val ID_SYNC = 1003
    const val ID_UPLOADS_DONE = 1004
    const val ID_BACKUP_ALERT = 1005
    const val ID_LOGIN_REQUEST = 1006
    const val ID_UPDATE = 1007
    const val ID_BACKGROUND_LIMITED = 1008

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_TRANSFERS, context.getString(R.string.channel_transfers), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CHANNEL_BACKUP, context.getString(R.string.channel_backup), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CHANNEL_SYNC, context.getString(R.string.channel_sync), NotificationManager.IMPORTANCE_MIN),
                NotificationChannel(CHANNEL_ALERTS, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    /** Android 13+: whether we may post notifications. */
    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}
