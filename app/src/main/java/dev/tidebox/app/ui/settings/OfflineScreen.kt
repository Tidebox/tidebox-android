package dev.tidebox.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tidebox.app.R
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.Format
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.db.OfflineFileEntity
import dev.tidebox.app.data.db.OfflinePinEntity
import dev.tidebox.app.ui.common.ConfirmDialog
import dev.tidebox.app.ui.common.EmptyBox
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.nav.AppNavigator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

/** Everything kept "available offline", with storage used and the sync state. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OfflineScreen(nav: AppNavigator) {
    val graph = nav.graph
    val bar = dev.tidebox.app.ui.design.rememberCollapsingBar()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            dev.tidebox.app.ui.design.CollapsingTopBar(
                title = stringResource(R.string.nav_offline),
                scrollBehavior = bar,
                navigationIcon = { NavIcon(onBack = { nav.back() }) },
                actions = {
                    IconButton(onClick = {
                        graph.offline.syncNow()
                        nav.showMessage(nav.string(R.string.offline_sync_started))
                    }) { Icon(Icons.Outlined.Sync, stringResource(R.string.offline_sync_now)) }
                },
            )
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            RequireFeature(Feature.FILES) { OfflineContent(nav) }
        }
    }
}

@Composable
private fun OfflineContent(nav: AppNavigator) {
    val graph = nav.graph
    val context = LocalContext.current
    val dao = graph.db.offline()
    val pins by dao.observePins().collectAsState(initial = emptyList())
    val files by dao.observeAllFiles().collectAsState(initial = emptyList())
    val used by dao.observeStorageUsed().collectAsState(initial = 0L)
    val lastSync by graph.settings.lastOfflineSync.collectAsState(initial = 0L)
    val wifiOnly by graph.settings.offlineWifiOnly.collectAsState(initial = false)
    var removing by remember { mutableStateOf<OfflinePinEntity?>(null) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Card(Modifier.fillMaxWidth().padding(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        stringResource(R.string.offline_storage_used, Format.size(context, used)),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (lastSync > 0) {
                            stringResource(
                                R.string.offline_last_sync,
                                Format.relativeMillis(lastSync, context),
                            )
                        } else {
                            stringResource(R.string.offline_never_synced)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(R.string.offline_wifi_only), modifier = Modifier.weight(1f))
                        Switch(checked = wifiOnly, onCheckedChange = { v ->
                            nav.scope.launch {
                                graph.settings.setOfflineWifiOnly(v)
                                graph.offline.ensureScheduled()
                            }
                        })
                    }
                }
            }
        }
        if (pins.isEmpty()) {
            item {
                EmptyBox(
                    Icons.Outlined.OfflinePin,
                    stringResource(R.string.offline_empty),
                    Modifier.padding(top = 16.dp),
                    hint = stringResource(R.string.empty_offline_hint),
                    actionLabel = stringResource(R.string.empty_browse_files),
                    onAction = { nav.selectTab(dev.tidebox.app.ui.nav.Tab.Files) },
                )
            }
        }
        items(pins, key = { it.id }) { pin ->
            val root = files.firstOrNull { it.id == pin.id }
            val content = files.filter { it.pinId == pin.id && !it.isFolder }
            ListItem(
                headlineContent = { Text(pin.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(pinSummary(pin, root, content, context)) },
                leadingContent = {
                    Icon(
                        if (pin.isFolder) Icons.Outlined.Folder else Icons.AutoMirrored.Outlined.InsertDriveFile,
                        contentDescription = null,
                        tint = if (pin.isFolder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingContent = {
                    IconButton(onClick = { removing = pin }) {
                        Icon(Icons.Outlined.RemoveCircleOutline, stringResource(R.string.action_remove_offline))
                    }
                },
                modifier = Modifier.clickable { open(nav, pin, root) },
            )
        }
        item { Spacer(Modifier.width(1.dp).padding(bottom = 24.dp)) }
    }

    removing?.let { pin ->
        ConfirmDialog(
            title = stringResource(R.string.action_remove_offline),
            text = stringResource(R.string.offline_remove_confirm, pin.name),
            confirmLabel = stringResource(R.string.action_remove_offline),
            onConfirm = { nav.scope.launch { graph.offline.unpin(pin.id) } },
            onDismiss = { removing = null },
        )
    }
}

private fun pinSummary(
    pin: OfflinePinEntity,
    root: OfflineFileEntity?,
    content: List<OfflineFileEntity>,
    context: android.content.Context,
): String {
    val size = content.filter { it.localPath != null }.sumOf { it.size }
    val waiting = content.count { it.state == "pending" }
    val failed = content.count { it.state == "error" }
    val state = when {
        root?.state == "trashed" -> context.getString(R.string.offline_state_trashed)
        root == null || root.state == "pending" || root.state == "listing" || waiting > 0 ->
            context.getString(R.string.offline_state_pending)
        failed > 0 -> context.getString(R.string.offline_state_errors, failed)
        else -> context.getString(R.string.offline_state_ok)
    }
    return if (pin.isFolder) {
        context.resources.getQuantityString(R.plurals.offline_folder_files, content.size, content.size, Format.size(context, size)) + " · " + state
    } else {
        Format.size(context, size) + " · " + state
    }
}

private fun open(nav: AppNavigator, pin: OfflinePinEntity, root: OfflineFileEntity?) {
    if (pin.isFolder) {
        nav.openFolder(pin.id)
        return
    }
    val local = root?.localPath?.let { File(it) }
    if (root != null && local != null && local.isFile && root.etag != null) {
        // Works without the server: the opener finds the local copy by id and etag.
        nav.openFile(
            FileItem(
                id = root.id,
                parentId = root.parentId,
                name = root.name,
                type = "file",
                mimeType = root.mime,
                size = root.size,
                etag = root.etag,
                rev = root.rev,
            ),
        )
        return
    }
    nav.scope.launch {
        try {
            nav.openFile(apiCall { nav.graph.api().file(pin.id) }.item)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            nav.showError(e)
        }
    }
}
