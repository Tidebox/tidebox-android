package dev.tidebox.app.ui.update

import android.os.Build
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tidebox.app.R
import dev.tidebox.app.core.Format
import dev.tidebox.app.ui.design.GroupRow
import dev.tidebox.app.ui.design.InfoRow
import dev.tidebox.app.ui.design.ListGroup
import dev.tidebox.app.ui.design.SwitchRow
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.settings.VersionCard
import dev.tidebox.app.update.CheckResult
import dev.tidebox.app.update.UpdateInfo
import dev.tidebox.app.update.UpdatePhase
import dev.tidebox.app.update.updater
import kotlinx.coroutines.launch

/**
 * Settings > Updates: installed version, last check and its result, "check
 * now", the newest version with its notes and the download / install
 * button, and "download automatically on Wi-Fi".
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdatesSection(nav: AppNavigator) {
    val context = LocalContext.current
    val graph = nav.graph
    val updates = graph.updater
    val scope = rememberCoroutineScope()
    val info by updates.store.info.collectAsStateWithLifecycle(initialValue = UpdateInfo())
    val phase by updates.phase.collectAsStateWithLifecycle()
    var canInstall by remember { mutableStateOf(updates.canInstall()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { canInstall = updates.canInstall() }

    val checking = phase == UpdatePhase.Checking
    val whenText = if (info.lastCheckAt > 0) Format.dateTimeMillis(info.lastCheckAt) else null
    val result = when {
        checking -> stringResource(R.string.update_checking)
        info.lastResult == CheckResult.NEVER -> stringResource(R.string.update_result_never)
        info.lastResult == CheckResult.UNSUPPORTED -> stringResource(R.string.update_result_unsupported)
        info.lastResult == CheckResult.ERROR -> stringResource(R.string.update_result_error, info.lastError ?: "")
        updates.isApplicable(info.latest) -> stringResource(R.string.update_result_available, info.latest!!.versionName)
        info.latest == null -> stringResource(R.string.update_result_nothing)
        info.latest!!.minSdk > Build.VERSION.SDK_INT -> stringResource(R.string.update_result_needs_android, info.latest!!.versionName)
        else -> stringResource(R.string.update_result_current)
    }
    VersionCard(listOfNotNull(result, whenText?.let { stringResource(R.string.update_checked_at, it) }).joinToString("\n")) {
        FilledTonalButton(
            enabled = !checking,
            onClick = { updates.checkNow() },
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.6f)),
            modifier = Modifier.padding(top = 6.dp),
        ) {
            Text(stringResource(R.string.update_check_now))
        }
    }

    val release = info.latest?.takeIf { updates.isApplicable(it) }
    ListGroup(null, Modifier.padding(top = 8.dp)) {
        if (release != null) {
            val busy = phase is UpdatePhase.Downloading || phase == UpdatePhase.Verifying ||
                phase == UpdatePhase.Installing || phase == UpdatePhase.AwaitingConfirmation
            GroupRow(
                title = stringResource(R.string.update_available_title, release.versionName),
                icon = Icons.Outlined.NewReleases,
                subtitle = if (phase == UpdatePhase.Idle || phase == UpdatePhase.Checking) {
                    stringResource(R.string.update_size, Format.size(context, release.size))
                } else {
                    bannerText(context, release, phase)
                },
                trailing = {
                    Button(enabled = !busy, onClick = { updates.installFromUser() }) {
                        Text(
                            stringResource(
                                when (phase) {
                                    is UpdatePhase.Ready -> R.string.update_action_install
                                    is UpdatePhase.Failed -> R.string.update_action_retry
                                    else -> R.string.update_action_update
                                },
                            ),
                        )
                    }
                },
            )
            val progress = phase as? UpdatePhase.Downloading
            if (progress != null && progress.total > 0) {
                Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) {
                    LinearWavyProgressIndicator(
                        progress = { (progress.done.toFloat() / progress.total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (!canInstall || phase == UpdatePhase.NeedsPermission) {
                GroupRow(
                    title = stringResource(R.string.update_permission_title),
                    subtitle = stringResource(R.string.update_permission_text),
                    icon = Icons.Outlined.Security,
                    subtitleMaxLines = 6,
                    trailing = {
                        TextButton(onClick = { runCatching { context.startActivity(updates.installPermissionIntent()) } }) {
                            Text(stringResource(R.string.update_action_allow))
                        }
                    },
                )
            }
        }

        info.latest?.let { latest ->
            val notes = latest.notesFor(LocalConfiguration.current.locales[0]?.language ?: "en")
            if (notes.isNotBlank()) {
                var expanded by remember { mutableStateOf(false) }
                GroupRow(
                    title = stringResource(R.string.update_notes_title, latest.versionName),
                    // Markdown list items ("- ", "* ") shown as bullets.
                    subtitle = remember(notes) {
                        notes.lines().joinToString("\n") { line ->
                            val t = line.trimStart()
                            if (t.startsWith("- ") || t.startsWith("* ")) "• " + t.substring(2).trimStart() else line
                        }
                    },
                    icon = Icons.Outlined.Description,
                    subtitleMaxLines = if (expanded) Int.MAX_VALUE else 3,
                    trailing = {
                        Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
                    },
                    onClick = { expanded = !expanded },
                    modifier = Modifier.animateContentSize(),
                )
            }
        }

        info.lastInstallError?.takeIf { release != null && phase !is UpdatePhase.Failed }?.let { error ->
            InfoRow(stringResource(R.string.update_last_install_error), error, Icons.Outlined.ErrorOutline)
        }

        SwitchRow(
            title = stringResource(R.string.update_auto_wifi),
            summary = stringResource(R.string.update_auto_wifi_summary),
            checked = info.autoDownloadWifi,
            icon = Icons.Outlined.Wifi,
        ) { v -> scope.launch { updates.setAutoDownloadWifi(v) } }
    }
}
