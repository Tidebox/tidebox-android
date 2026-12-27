package dev.tidebox.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import androidx.core.content.IntentCompat
import dev.tidebox.app.graph
import kotlinx.coroutines.launch

/**
 * Status of an install session committed by [UpdateManager.install]. Not
 * exported: only the system's package installer reaches it, through the
 * PendingIntent of the session.
 */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val versionName = intent.getStringExtra(EXTRA_VERSION_NAME) ?: ""
        val confirmation = if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            null
        }
        val graph = context.graph
        val pending = goAsync()
        graph.appScope.launch {
            try {
                graph.updater.onInstallStatus(status, message, confirmation, versionName)
            } catch (e: Exception) {
                Log.w("TideboxUpdate", "Install status not handled", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION = "dev.tidebox.app.action.INSTALL_STATUS"
        const val EXTRA_VERSION_CODE = "dev.tidebox.app.extra.VERSION_CODE"
        const val EXTRA_VERSION_NAME = "dev.tidebox.app.extra.VERSION_NAME"
    }
}
