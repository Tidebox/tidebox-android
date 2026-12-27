package dev.tidebox.app.ui.uploads

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tidebox.app.R
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.Format
import dev.tidebox.app.data.db.UploadEntity
import dev.tidebox.app.data.db.UploadState
import dev.tidebox.app.ui.common.EmptyBox
import dev.tidebox.app.ui.common.FolderPickerDialog
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.PickedFolder
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.ShareReceiveRoute
import dev.tidebox.app.ui.nav.UploadsRoute
import dev.tidebox.app.upload.UploadQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------------
// Upload queue screen
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadsScreen(nav: AppNavigator) {
    val graph = nav.graph
    val rows by graph.db.uploads().observeAll().collectAsState(initial = emptyList())
    val progress by UploadQueue.progress.collectAsStateWithLifecycle()
    val server by graph.server.state.collectAsStateWithLifecycle()
    var retryWith by remember { mutableStateOf<UploadEntity?>(null) }

    val bar = dev.tidebox.app.ui.design.rememberCollapsingBar()
    val pickers = rememberUploadPickers(nav, null, "")
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            dev.tidebox.app.ui.design.CollapsingTopBar(
                title = stringResource(R.string.nav_uploads),
                scrollBehavior = bar,
                navigationIcon = { NavIcon(onBack = { nav.back() }) },
                actions = {
                    if (rows.any { it.state == UploadState.DONE || it.state == UploadState.CANCELLED }) {
                        IconButton(onClick = { nav.scope.launch { graph.uploads.clearFinished() } }) {
                            Icon(Icons.Outlined.DeleteSweep, stringResource(R.string.upload_clear_finished))
                        }
                    }
                },
            )
        },
    ) { inner ->
        Column(Modifier.padding(inner).fillMaxSize()) {
            if ((server.loaded && !server.has(Feature.UPLOADS) && server.caps != null) || server.legacy) {
                Text(
                    stringResource(R.string.upload_server_unsupported),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
            if (rows.isEmpty()) {
                EmptyBox(
                    Icons.Outlined.CloudDone,
                    stringResource(R.string.upload_empty),
                    hint = stringResource(R.string.empty_uploads_hint),
                    actionLabel = if (server.has(Feature.UPLOADS)) stringResource(R.string.browser_upload_files) else null,
                    onAction = if (server.has(Feature.UPLOADS)) ({ pickers.pickFiles() }) else null,
                )
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(rows, key = { it.id }) { row ->
                        UploadRow(
                            row = row,
                            sent = progress?.takeIf { it.id == row.id }?.sent,
                            onCancel = { nav.scope.launch { graph.uploads.cancel(row.id) } },
                            onRetry = {
                                if (row.errorCode == "conflict" || row.errorCode == "type_conflict" || row.errorCode == "name_conflict") retryWith = row
                                else nav.scope.launch { graph.uploads.retry(row.id) }
                            },
                            onOpenFolder = { nav.openFolder(row.parentId) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    retryWith?.let { row ->
        AlertDialog(
            onDismissRequest = { retryWith = null },
            title = { Text(stringResource(R.string.upload_conflict_title)) },
            text = { Text(stringResource(R.string.upload_conflict_text, row.name)) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { retryWith = null; nav.scope.launch { graph.uploads.retry(row.id, "keep_both") } }) {
                        Text(stringResource(R.string.upload_policy_keep_both))
                    }
                    TextButton(onClick = { retryWith = null; nav.scope.launch { graph.uploads.retry(row.id, "replace") } }) {
                        Text(stringResource(R.string.upload_policy_replace))
                    }
                    TextButton(onClick = { retryWith = null; nav.scope.launch { graph.uploads.retry(row.id, "skip") } }) {
                        Text(stringResource(R.string.upload_policy_skip))
                    }
                    TextButton(onClick = { retryWith = null }) { Text(stringResource(R.string.action_cancel)) }
                }
            },
        )
    }
}

@Composable
private fun UploadRow(row: UploadEntity, sent: Long?, onCancel: () -> Unit, onRetry: () -> Unit, onOpenFolder: () -> Unit) {
    val context = LocalContext.current
    val destination = buildString {
        append(row.parentLabel?.takeIf { it.isNotBlank() } ?: stringResource(R.string.root_folder))
        row.relativePath?.takeIf { it.isNotBlank() }?.let { append(" / ").append(it.replace("/", " / ")) }
    }
    val (icon, tint) = when (row.state) {
        UploadState.DONE -> Icons.Outlined.CheckCircle to MaterialTheme.colorScheme.primary
        UploadState.FAILED -> Icons.Outlined.ErrorOutline to MaterialTheme.colorScheme.error
        UploadState.RUNNING -> Icons.Outlined.CloudUpload to MaterialTheme.colorScheme.primary
        UploadState.CANCELLED -> Icons.Filled.Close to MaterialTheme.colorScheme.onSurfaceVariant
        else -> Icons.Outlined.Schedule to MaterialTheme.colorScheme.onSurfaceVariant
    }
    ListItem(
        leadingContent = { Icon(icon, null, tint = tint) },
        headlineContent = { Text(row.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(destination, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                val status = when (row.state) {
                    UploadState.DONE -> when (row.outcome) {
                        "renamed" -> stringResource(R.string.upload_state_renamed)
                        "replaced" -> stringResource(R.string.upload_state_replaced)
                        "unchanged" -> stringResource(R.string.upload_state_unchanged)
                        "skipped" -> stringResource(R.string.upload_state_skipped)
                        else -> stringResource(R.string.upload_state_done)
                    }
                    UploadState.FAILED -> row.errorMessage ?: stringResource(R.string.upload_state_failed)
                    UploadState.CANCELLED -> stringResource(R.string.upload_state_cancelled)
                    UploadState.RUNNING -> stringResource(R.string.upload_state_running)
                    else -> if (row.errorMessage != null && row.attempts > 0) {
                        stringResource(R.string.upload_state_waiting_retry, row.errorMessage)
                    } else stringResource(R.string.upload_state_queued)
                }
                Text(
                    "${Format.size(context, row.size)} · $status",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (row.state == UploadState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (row.state == UploadState.RUNNING || (row.state == UploadState.QUEUED && row.offset > 0)) {
                    Spacer(Modifier.height(6.dp))
                    val done = sent ?: row.offset
                    if (row.size > 0) {
                        LinearProgressIndicator(progress = { (done.toFloat() / row.size).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        trailingContent = {
            Row {
                when (row.state) {
                    UploadState.FAILED, UploadState.CANCELLED -> IconButton(onClick = onRetry) {
                        Icon(Icons.Outlined.Refresh, stringResource(R.string.action_retry))
                    }
                    UploadState.DONE -> IconButton(onClick = onOpenFolder) {
                        Icon(Icons.Outlined.Folder, stringResource(R.string.upload_open_folder))
                    }
                    else -> {}
                }
                if (row.state == UploadState.QUEUED || row.state == UploadState.RUNNING || row.state == UploadState.FAILED) {
                    IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, stringResource(R.string.action_cancel)) }
                }
            }
        },
    )
}

// ---------------------------------------------------------------------------
// "Share to Tidebox"
// ---------------------------------------------------------------------------

private data class SharedEntry(val uri: Uri, val name: String, val size: Long?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareReceiveScreen(nav: AppNavigator) {
    val graph = nav.graph
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val uris by graph.pendingShare.collectAsStateWithLifecycle()
    var entries by remember { mutableStateOf<List<SharedEntry>>(emptyList()) }
    var target by remember { mutableStateOf(PickedFolder(null, "")) }
    var picking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val askNotifications = rememberNotificationPermissionAsker()
    val askLocation = rememberMediaLocationAsker(nav)
    val server by graph.server.state.collectAsStateWithLifecycle()

    LaunchedEffect(uris) {
        entries = withContext(Dispatchers.IO) { uris.map { describe(context, it) } }
    }
    LaunchedEffect(Unit) { askNotifications() }

    fun close() {
        graph.pendingShare.value = emptyList()
        nav.back()
    }

    val bar = dev.tidebox.app.ui.design.rememberCollapsingBar()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            dev.tidebox.app.ui.design.CollapsingTopBar(
                title = stringResource(R.string.upload_share_title),
                scrollBehavior = bar,
                navigationIcon = { IconButton(onClick = { close() }) { Icon(Icons.Filled.Close, stringResource(R.string.action_cancel)) } },
            )
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            RequireFeature(Feature.UPLOADS) {
                Column(Modifier.fillMaxSize()) {
                    if (uris.isEmpty()) {
                        EmptyBox(Icons.AutoMirrored.Outlined.InsertDriveFile, stringResource(R.string.upload_share_nothing), Modifier.weight(1f))
                    } else {
                        Text(
                            pluralStringResource(R.plurals.upload_share_count, uris.size, uris.size),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(16.dp),
                        )
                        LazyColumn(Modifier.weight(1f)) {
                            items(entries, key = { it.uri.toString() }) { e ->
                                ListItem(
                                    leadingContent = { Icon(Icons.AutoMirrored.Outlined.InsertDriveFile, null) },
                                    headlineContent = { Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = if (e.size != null) {
                                        { Text(Format.size(context, e.size)) }
                                    } else null,
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                    ListItem(
                        leadingContent = { Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                        overlineContent = { Text(stringResource(R.string.upload_destination)) },
                        headlineContent = { Text(target.label.ifBlank { stringResource(R.string.root_folder) }) },
                        trailingContent = {
                            TextButton(onClick = { picking = true }) { Text(stringResource(R.string.upload_change_destination)) }
                        },
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(24.dp))
                        OutlinedButton(onClick = { close() }, enabled = !busy) { Text(stringResource(R.string.action_cancel)) }
                        Button(
                            enabled = !busy && uris.isNotEmpty(),
                            onClick = {
                                busy = true
                                // Photos and videos: ask first for the permission that keeps their location.
                                askLocation.beforeUpload({ graph.uploads.hasVisualMedia(uris) }) {
                                    // nav.scope lives as long as the activity, which holds the URI grants.
                                    nav.scope.launch {
                                        val count = graph.uploads.enqueueUris(
                                            uris,
                                            target.folderId,
                                            target.label.ifBlank { null },
                                            origin = "share",
                                            copyToStaging = true,
                                        )
                                        busy = false
                                        graph.pendingShare.value = emptyList()
                                        if (count < uris.size) {
                                            nav.showMessage(contextRes.getString(R.string.upload_some_unreadable, uris.size - count), long = true)
                                        } else {
                                            nav.showMessage(context.resources.getQuantityString(R.plurals.upload_queued, count, count))
                                        }
                                        nav.navController.navigate(UploadsRoute) {
                                            popUpTo<ShareReceiveRoute> { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    }
                                }
                            },
                        ) { Text(stringResource(R.string.action_upload_here)) }
                    }
                }
            }
            if (server.loaded && !server.has(Feature.UPLOADS)) {
                // RequireFeature shows the explanation; offer a way out.
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.BottomCenter) {
                    OutlinedButton(onClick = { close() }) { Text(stringResource(R.string.action_close)) }
                }
            }
        }
    }

    if (picking) {
        FolderPickerDialog(
            title = stringResource(R.string.upload_destination),
            confirmLabel = stringResource(R.string.action_upload_here),
            onPicked = { target = it; picking = false },
            onDismiss = { picking = false },
        )
    }
}

private fun describe(context: Context, uri: Uri): SharedEntry {
    var name: String? = null
    var size: Long? = null
    try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                if (!c.isNull(0)) name = c.getString(0)
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
    } catch (_: Exception) {
    }
    return SharedEntry(uri, name ?: uri.lastPathSegment ?: uri.toString(), size)
}

// ---------------------------------------------------------------------------
// Pickers (used by the browser)
// ---------------------------------------------------------------------------

/** Launchers for picking files / a whole folder to upload into a destination folder. */
class UploadPickers(val pickFiles: () -> Unit, val pickFolder: () -> Unit)

@Composable
fun rememberUploadPickers(nav: AppNavigator, parentId: String?, parentLabel: String?): UploadPickers {
    val graph = nav.graph
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val askNotifications = rememberNotificationPermissionAsker()
    val askLocation = rememberMediaLocationAsker(nav)
    // The system file picker (ACTION_OPEN_DOCUMENT), not the photo picker: the photo
    // picker removes the location of photos unless the user allows it there each time.
    val filesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        askLocation.beforeUpload({ graph.uploads.hasVisualMedia(uris) }) {
            nav.scope.launch {
                val count = graph.uploads.enqueueUris(uris, parentId, parentLabel)
                showQueued(nav, context, count, uris.size)
            }
        }
    }
    val treeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree == null) return@rememberLauncherForActivityResult
        nav.scope.launch {
            val prepared = try {
                graph.uploads.prepareTree(tree, parentId, parentLabel)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                nav.showError(e)
                return@launch
            }
            askLocation.beforeUpload({ prepared.hasVisualMedia }) {
                nav.scope.launch {
                    val count = graph.uploads.commitTree(prepared)
                    if (count == 0) nav.showMessage(contextRes.getString(R.string.upload_folder_empty))
                    else showQueued(nav, context, count, count)
                }
            }
        }
    }
    return remember(parentId, parentLabel, filesLauncher, treeLauncher) {
        UploadPickers(
            pickFiles = {
                askNotifications()
                if (!graph.server.has(Feature.UPLOADS)) nav.showMessage(contextRes.getString(R.string.server_too_old_text), long = true)
                else filesLauncher.launch(arrayOf("*/*"))
            },
            pickFolder = {
                askNotifications()
                if (!graph.server.has(Feature.UPLOADS)) nav.showMessage(contextRes.getString(R.string.server_too_old_text), long = true)
                else treeLauncher.launch(null)
            },
        )
    }
}

private fun showQueued(nav: AppNavigator, context: Context, count: Int, requested: Int) {
    if (count < requested) {
        nav.showMessage(context.getString(R.string.upload_some_unreadable, requested - count), long = true)
    } else {
        nav.showMessage(context.resources.getQuantityString(R.plurals.upload_queued, count, count), context.getString(R.string.nav_uploads)) {
            nav.navigate(UploadsRoute)
        }
    }
}

/**
 * Returns a function that asks for the notification permission (Android 13+)
 * the first time it is called; later calls do nothing.
 */
@Composable
fun rememberNotificationPermissionAsker(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return remember(launcher) {
        {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                val prefs = context.getSharedPreferences("transfer_prefs", Context.MODE_PRIVATE)
                if (!prefs.getBoolean("asked_notifications", false)) {
                    prefs.edit { putBoolean("asked_notifications", true) }
                    launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }
}
