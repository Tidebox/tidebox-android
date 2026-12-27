package dev.tidebox.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.ui.lock.AppLockGate
import dev.tidebox.app.ui.nav.MainShell
import dev.tidebox.app.ui.onboarding.OnboardingScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Chooses between onboarding, the "device removed" state, the "account disabled" state and the app. */
@Composable
fun AppRoot(graph: AppGraph) {
    val session by graph.sessions.session.collectAsStateWithLifecycle()
    val revoked by graph.sessions.revoked.collectAsStateWithLifecycle()
    val disabled by graph.sessions.accountDisabled.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when {
            session == null -> OnboardingScreen(graph)
            revoked -> RevokedScreen(graph)
            disabled -> AccountDisabledScreen(graph)
            else -> AppLockGate(graph) { MainShell(graph) }
        }
    }
}

/**
 * An admin disabled the account (403 account_disabled). Unlike a removed device
 * nothing is wiped: while the screen is visible it asks the server again every
 * minute (and on "Try again"); the first call that works brings the app back,
 * and the shell restarts uploads, sync and camera backup.
 */
@Composable
private fun AccountDisabledScreen(graph: AppGraph) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    // The outcome of the last try: still disabled, or why the server could not be asked.
    var problem by remember { mutableStateOf<Throwable?>(null) }
    suspend fun probe() {
        busy = true
        try {
            // A 2xx clears the flag in the interceptor; a 403 keeps it.
            apiCall { graph.api().me() }
            problem = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = e
        } finally {
            busy = false
        }
    }
    // Only while the app is on screen: no polling in the background.
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(60_000)
                probe()
            }
        }
    }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.PersonOff, contentDescription = null, tint = MaterialTheme.colorScheme.error)
        Text(stringResource(R.string.account_disabled_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(stringResource(R.string.account_disabled_text), textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.account_disabled_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        problem?.let { e ->
            Text(
                // A network error says so, like everywhere else; not "still disabled".
                if (e is ApiException && e.isAccountDisabled) stringResource(R.string.account_disabled_still) else e.userMessage(context),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        OutlinedButton(enabled = !busy, onClick = { scope.launch { probe() } }) {
            Text(stringResource(R.string.action_retry))
        }
    }
}

@Composable
private fun RevokedScreen(graph: AppGraph) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.LinkOff, contentDescription = null, tint = MaterialTheme.colorScheme.error)
        Text(stringResource(R.string.revoked_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(stringResource(R.string.revoked_text), textAlign = TextAlign.Center)
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch { graph.wipeLocalData() }
        }) { Text(stringResource(R.string.revoked_pair_again)) }
    }
}
