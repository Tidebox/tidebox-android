package dev.tidebox.app.ui.common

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
import androidx.compose.ui.res.stringResource
import dev.tidebox.app.R
import dev.tidebox.app.core.LocalNetwork
import kotlinx.coroutines.CompletableDeferred

/** Asks for the local network when a server needs it (see [LocalNetwork]). */
class LocalNetworkAccess internal constructor(private val context: Context) {
    internal var question by mutableStateOf<CompletableDeferred<Boolean>?>(null)

    /**
     * Returns true at once when nothing stands between the app and the server
     * at [url]. Otherwise explains and asks, and returns the answer.
     */
    suspend fun ensure(url: String): Boolean {
        if (!LocalNetwork.isMissingFor(context, url)) return true
        question?.let { return it.await() } // Already on screen.
        val answer = CompletableDeferred<Boolean>()
        question = answer
        return try {
            answer.await()
        } finally {
            question = null
            answer.cancel()
        }
    }
}

/** [visible] is false while something must stay above the question, such as the lock screen. */
@Composable
fun rememberLocalNetworkAccess(visible: Boolean = true): LocalNetworkAccess {
    val context = LocalContext.current
    val access = remember(context) { LocalNetworkAccess(context) }
    // A second request while Android is still asking would be answered with a no.
    var asking by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        asking = false
        access.question?.complete(granted)
    }
    if (access.question != null && visible) {
        AlertDialog(
            onDismissRequest = { if (!asking) access.question?.complete(false) },
            title = { Text(stringResource(R.string.local_network_title)) },
            text = { Text(stringResource(R.string.local_network_text)) },
            confirmButton = {
                TextButton(
                    enabled = !asking,
                    onClick = {
                        asking = true
                        launcher.launch(LocalNetwork.PERMISSION)
                    },
                ) { Text(stringResource(R.string.local_network_continue)) }
            },
            dismissButton = {
                TextButton(enabled = !asking, onClick = { access.question?.complete(false) }) { Text(stringResource(R.string.local_network_not_now)) }
            },
        )
    }
    return access
}
