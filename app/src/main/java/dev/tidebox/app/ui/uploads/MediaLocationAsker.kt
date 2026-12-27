package dev.tidebox.app.ui.uploads

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import dev.tidebox.app.R
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.upload.MediaLocation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Asks for the media location permission before the first upload of photos
 * or videos (when "Keep the location of photos" is on), so they are uploaded
 * with their original location. Never blocks the upload: if the permission is
 * refused the files are uploaded anyway and a notice says, once, that the
 * location will be missing.
 */
class MediaLocationAsker internal constructor(
    private val start: (hasVisualMedia: suspend () -> Boolean, then: () -> Unit) -> Unit,
) {
    /** Runs [then] (on the main thread) after asking, when needed and not done before. */
    fun beforeUpload(hasVisualMedia: suspend () -> Boolean, then: () -> Unit) = start(hasVisualMedia, then)
}

private const val PREFS = "transfer_prefs"
private const val KEY_ASKED = "asked_media_location"
private const val KEY_NOTICE = "media_location_notice_shown"

/** Forgets that the permission was asked and the notice shown (the setting was turned on again). */
fun resetMediaLocationPrompt(context: Context) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
        remove(KEY_ASKED)
        remove(KEY_NOTICE)
    }
}

@Composable
fun rememberMediaLocationAsker(nav: AppNavigator): MediaLocationAsker {
    val context = LocalContext.current
    val resources = LocalResources.current
    val graph = nav.graph
    // The upload waiting for the answer (lost only if the activity is recreated meanwhile).
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var rationale by remember { mutableStateOf(false) }
    val prefs = remember(context) { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    fun noticeOnce() {
        if (prefs.getBoolean(KEY_NOTICE, false)) return
        prefs.edit { putBoolean(KEY_NOTICE, true) }
        nav.showMessage(resources.getString(R.string.media_location_missing_notice), long = true)
    }

    fun proceed() {
        val action = pending
        pending = null
        action?.invoke()
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (MediaLocation.hasPermission(context)) {
            prefs.edit { remove(KEY_NOTICE) }
        } else {
            noticeOnce()
        }
        proceed()
    }

    if (rationale) {
        fun notNow() {
            rationale = false
            noticeOnce()
            proceed()
        }
        AlertDialog(
            onDismissRequest = { notNow() },
            title = { Text(stringResource(R.string.media_location_title)) },
            text = { Text(stringResource(R.string.media_location_rationale)) },
            confirmButton = {
                TextButton(onClick = {
                    rationale = false
                    try {
                        launcher.launch(MediaLocation.permissionsToRequest())
                    } catch (_: Exception) {
                        proceed()
                    }
                }) { Text(stringResource(R.string.media_location_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { notNow() }) { Text(stringResource(R.string.media_location_not_now)) }
            },
        )
    }

    return remember(nav, launcher) {
        MediaLocationAsker { hasVisualMedia, then ->
            nav.scope.launch {
                val needed = graph.settings.keepPhotoLocation.first() &&
                    !MediaLocation.hasPermission(context) &&
                    runCatching { hasVisualMedia() }.getOrDefault(false)
                when {
                    !needed -> then()
                    !prefs.getBoolean(KEY_ASKED, false) -> {
                        prefs.edit { putBoolean(KEY_ASKED, true) }
                        pending = then
                        rationale = true
                    }
                    else -> {
                        noticeOnce()
                        then()
                    }
                }
            }
        }
    }
}
