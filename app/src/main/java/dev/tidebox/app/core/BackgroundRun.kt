package dev.tidebox.app.core

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import dev.tidebox.app.R

/**
 * Whether Tidebox may keep working with the screen off.
 *
 * Android 12+ refuses to turn work started in the background (a new photo,
 * the hourly backup pass, an upload queued before the screen went off) into
 * a foreground service, unless the app is exempt from battery
 * optimisation. Without the exemption such work runs as ordinary work:
 * stopped after about 10 minutes and, with the phone locked, put off for
 * hours (Doze, and on Samsung the "sleeping apps" list). With it, a long
 * backup or upload goes on to the end with its notification.
 *
 * The app asks for the exemption directly, which only the Play Store limits
 * to some kinds of apps; Tidebox is not published there.
 */
object BackgroundRun {
    private const val PREFS = "background_run"
    private const val KEY_NOTIFIED_AT = "limited_notified_at"
    private const val NOTIFY_EVERY_MS = 24L * 60 * 60 * 1000

    /** True when the app is exempt from battery optimisation ("Unrestricted" battery use). */
    fun unrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /** The system dialog that exempts this app; falls back to the app's system settings. */
    @SuppressLint("BatteryLife")
    fun requestIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())

    private fun appSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())

    /** Opens the exemption dialog (or the app's settings where the dialog does not exist). */
    fun request(context: Context) {
        try {
            context.startActivity(requestIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            runCatching { context.startActivity(appSettingsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /**
     * Called when a backup or upload was stopped by the system with work left:
     * says why and offers the fix, at most once a day, only while the app is
     * still restricted.
     */
    @SuppressLint("MissingPermission")
    fun notifyLimited(context: Context) {
        if (unrestricted(context) || !Notifications.canPost(context)) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_NOTIFIED_AT, 0L) < NOTIFY_EVERY_MS) return
        prefs.edit { putLong(KEY_NOTIFIED_AT, now) }
        val pending = PendingIntent.getActivity(
            context,
            Notifications.ID_BACKGROUND_LIMITED,
            requestIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, Notifications.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_tidebox)
            .setContentTitle(context.getString(R.string.background_limited_title))
            .setContentText(context.getString(R.string.background_limited_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.background_limited_text)))
            .setContentIntent(pending)
            .addAction(0, context.getString(R.string.background_limited_action), pending)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(Notifications.ID_BACKGROUND_LIMITED, notification)
        } catch (_: SecurityException) {
        }
    }
}
