package dev.tidebox.app.ui.update

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import dev.tidebox.app.R
import dev.tidebox.app.core.Format
import dev.tidebox.app.data.api.AppRelease
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.SettingsRoute
import dev.tidebox.app.update.UpdateInfo
import dev.tidebox.app.update.UpdatePhase
import dev.tidebox.app.update.updater

/**
 * "Update available" strip at the top of the app while a newer version is
 * published (hidden on the settings screen, which has the same controls).
 * The action downloads and installs; the close button hides it for this
 * version until the app is restarted.
 */
@Composable
fun UpdateBanner(nav: AppNavigator) {
    val graph = nav.graph
    val updates = graph.updater
    val info by updates.store.info.collectAsStateWithLifecycle(initialValue = UpdateInfo())
    val phase by updates.phase.collectAsStateWithLifecycle()
    val session by graph.sessions.session.collectAsStateWithLifecycle()
    val revoked by graph.sessions.revoked.collectAsStateWithLifecycle()
    var dismissed by rememberSaveable { mutableLongStateOf(0L) }
    val context = LocalContext.current

    val backStack by nav.navController.currentBackStackEntryAsState()
    val onSettings = backStack?.destination?.hasRoute(SettingsRoute::class) == true

    val release = info.latest?.takeIf { updates.isApplicable(it) }
    if (release == null || session == null || revoked || onSettings || dismissed == release.versionCode) return

    val text = bannerText(context, release, phase)
    val action: Pair<String, () -> Unit>? = when (phase) {
        is UpdatePhase.Downloading, UpdatePhase.Verifying, UpdatePhase.Installing, UpdatePhase.AwaitingConfirmation -> null
        UpdatePhase.NeedsPermission -> stringResource(R.string.update_action_allow) to {
            runCatching { context.startActivity(updates.installPermissionIntent()) }
            Unit
        }
        is UpdatePhase.Ready -> stringResource(R.string.update_action_install) to { updates.installFromUser() }
        is UpdatePhase.Failed -> stringResource(R.string.update_action_retry) to { updates.installFromUser() }
        else -> stringResource(R.string.update_action_update) to { updates.installFromUser() }
    }

    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().clickable { nav.navigateTop(SettingsRoute) },
    ) {
        Row(
            Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(
                text,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(vertical = 6.dp),
            )
            action?.let { (label, onClick) ->
                TextButton(onClick = onClick) { Text(label) }
            }
            IconButton(onClick = { dismissed = release.versionCode }) {
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.update_banner_later),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

/** One line about the update and what the updater is doing with it. */
fun bannerText(context: Context, release: AppRelease, phase: UpdatePhase): String = when (phase) {
    is UpdatePhase.Downloading -> context.getString(
        R.string.update_downloading,
        Format.size(context, phase.done),
        Format.size(context, phase.total),
    )
    UpdatePhase.Verifying -> context.getString(R.string.update_verifying)
    is UpdatePhase.Ready -> context.getString(R.string.update_ready_title, release.versionName)
    UpdatePhase.Installing -> context.getString(R.string.update_installing)
    UpdatePhase.AwaitingConfirmation -> context.getString(R.string.update_awaiting_confirmation)
    UpdatePhase.NeedsPermission -> context.getString(R.string.update_needs_permission)
    is UpdatePhase.Failed -> context.getString(R.string.update_failed_banner, phase.message)
    else -> context.getString(R.string.update_available_title, release.versionName)
}
