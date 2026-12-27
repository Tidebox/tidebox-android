package dev.tidebox.app.update

import android.app.Activity
import android.content.Intent
import kotlinx.coroutines.flow.StateFlow

/**
 * What the app needs from its updater. The app is built in two ways with the
 * same id and the same key (README, "Two builds"):
 *
 * - `direct` updates itself from the paired server;
 * - `store` has no updater and cannot install anything: the store that
 *   installed it brings the updates.
 *
 * Each build has its own `createAppUpdates`, `UpdateBanner` and
 * `UpdatesSection`, in `src/direct` and `src/store`.
 */
interface AppUpdates {
    /** An update notification was tapped: the UI opens the settings, then calls [settingsOpened]. */
    val openSettings: StateFlow<Boolean>
    fun settingsOpened()

    /** The daily check in the background. */
    fun schedule()

    /** The app came to the foreground: look for an update when the last check is old enough. */
    fun checkIfDue()

    /** Back from a system screen that may have allowed the app to install updates. */
    fun resumeAfterPermission()

    /** Whether [intent] came from an update notification; if so it is dealt with here. */
    fun handleIntent(activity: Activity, intent: Intent): Boolean

    /** This version just replaced another one, installed in whatever way. */
    suspend fun onPackageReplaced()

    /** Delete the downloads (the phone was unpaired). */
    fun wipe()

    /**
     * What the updater of the `direct` build leaves on the phone. The `store`
     * build knows the names too, to remove it all when it replaces that build.
     */
    companion object {
        const val PERIODIC_WORK = "update-check"
        const val DOWNLOAD_WORK = "update-download"

        /** Private folder of downloaded APKs (`filesDir/updates`). */
        const val DIR = "updates"

        /** Name of the preferences DataStore. */
        const val STORE = "updates"

        /** Notification channel. */
        const val CHANNEL = "updates"
    }
}
