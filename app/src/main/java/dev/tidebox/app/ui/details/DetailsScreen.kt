package dev.tidebox.app.ui.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.Format
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.api.FileVersion
import dev.tidebox.app.data.api.VersionsResponse
import dev.tidebox.app.graph
import dev.tidebox.app.ui.browser.rememberItemActions
import dev.tidebox.app.ui.common.ConfirmDialog
import dev.tidebox.app.ui.common.ErrorBox
import dev.tidebox.app.ui.common.FileThumb
import dev.tidebox.app.ui.common.LoadingBox
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.GroupRow
import dev.tidebox.app.ui.design.ListGroup
import dev.tidebox.app.ui.design.rememberCollapsingBar
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.FileSharesRoute
import dev.tidebox.app.ui.viewer.SaveRequest
import dev.tidebox.app.ui.viewer.rememberSaveToDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class DetailsViewModel(private val graph: AppGraph, private val fileId: String) : ViewModel() {
    var item by mutableStateOf<FileItem?>(null)
        private set
    var location by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var versions by mutableStateOf<VersionsResponse?>(null)
        private set
    var versionsError by mutableStateOf<Throwable?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    fun load(withVersions: Boolean) {
        viewModelScope.launch {
            try {
                val api = graph.api()
                val loaded = apiCall { api.file(fileId) }.item
                item = loaded
                error = null
                location = try {
                    // The path ends with the item itself; the rest is where it is.
                    apiCall { api.path(fileId) }.path.dropLast(1).drop(1).mapNotNull { it.name }.joinToString(" / ")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (withVersions && !loaded.isFolder) loadVersions()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (item == null) error = e
            }
        }
    }

    private suspend fun loadVersions() {
        try {
            versions = apiCall { graph.api().versions(fileId) }
            versionsError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            versionsError = e
        }
    }

    fun restoreVersion(version: FileVersion, onDone: (Throwable?) -> Unit) {
        busy = true
        viewModelScope.launch {
            try {
                val r = apiCall { graph.api().restoreVersion(fileId, version.version) }
                r.item?.let { item = it }
                loadVersions()
                onDone(null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onDone(e)
                if (e is ApiException && e.code == "not_found") loadVersions()
            } finally {
                busy = false
            }
        }
    }
}

/** "report.pdf" + 2 -> "report (v2).pdf", like the server's attachment name. */
private fun versionFileName(name: String, version: Int): String {
    val dot = name.lastIndexOf('.')
    return if (dot > 0) "${name.substring(0, dot)} (v$version)${name.substring(dot)}" else "$name (v$version)"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailsScreen(nav: AppNavigator, fileId: String) {
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val graph = context.graph
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    val withVersions = serverState.has(Feature.VERSIONS)
    val vm: DetailsViewModel = viewModel(key = "details-$fileId") { DetailsViewModel(graph, fileId) }
    val actions = rememberItemActions(nav) { vm.load(withVersions) }
    val save = rememberSaveToDevice(nav)
    val pinned by remember { graph.offline.pinnedIds() }.collectAsState(initial = emptySet())
    val offlineIds by remember { graph.offline.offlineIds() }.collectAsState(initial = emptySet())
    var confirmRestore by remember { mutableStateOf<FileVersion?>(null) }
    val available = serverState.has(Feature.FILES)

    LaunchedEffect(available, withVersions) { if (available) vm.load(withVersions) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (available && vm.item != null) vm.load(withVersions) }

    val file = vm.item
    val bar = rememberCollapsingBar()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            // The name is the headline under the preview: the bar just says where we are.
            CollapsingTopBar(
                title = stringResource(R.string.action_details),
                scrollBehavior = bar,
                navigationIcon = { NavIcon(onBack = { nav.back() }) },
                actions = {
                    // Items another account shared with this one: no star, links, offline,
                    // move or delete here; rename and versions as the share allows.
                    if (file != null && !file.isTrashed && !file.isShared) {
                        IconButton(onClick = { actions.toggleStar(listOf(file)) }) {
                            Icon(
                                if (file.isStarred) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                                stringResource(if (file.isStarred) R.string.action_unstar else R.string.action_star),
                            )
                        }
                    }
                },
            )
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            RequireFeature(Feature.FILES) {
                when {
                    file == null && vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.load(withVersions) })
                    file == null -> LoadingBox()
                    else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                        item {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                FileThumb(file, 160.dp)
                                Spacer(Modifier.height(12.dp))
                                SelectionContainer {
                                    Text(
                                        file.name,
                                        style = MaterialTheme.typography.titleLarge,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                        if (!file.isTrashed) {
                            // The main actions, prominent.
                            item {
                                FlowRow(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                ) {
                                    FilledTonalButton(onClick = { nav.openFile(file) }) {
                                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(ButtonDefaults.IconSize))
                                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                        Text(stringResource(R.string.action_open))
                                    }
                                    if (!file.isFolder) {
                                        FilledTonalButton(onClick = { actions.save(file) }) {
                                            Icon(Icons.Outlined.FileDownload, null, Modifier.size(ButtonDefaults.IconSize))
                                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                            Text(stringResource(R.string.action_download))
                                        }
                                    }
                                    if (!file.isShared && serverState.has(Feature.SHARES)) {
                                        FilledTonalButton(onClick = { nav.navigate(FileSharesRoute(file.id)) }) {
                                            Icon(Icons.Outlined.Link, null, Modifier.size(ButtonDefaults.IconSize))
                                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                            Text(
                                                if (file.sharesCount > 0) {
                                                    pluralStringResource(R.plurals.details_links_count, file.sharesCount, file.sharesCount)
                                                } else stringResource(R.string.browser_share_link),
                                            )
                                        }
                                    }
                                }
                            }
                            // The rest, compact; Delete in the error colour.
                            item {
                                FlowRow(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                ) {
                                    val isPinned = file.id in pinned
                                    if (!file.isShared) {
                                        AssistChip(
                                            onClick = { actions.toggleOffline(listOf(file), pinned) },
                                            label = { Text(stringResource(if (isPinned) R.string.action_remove_offline else R.string.action_make_offline)) },
                                            leadingIcon = { Icon(Icons.Outlined.OfflinePin, null) },
                                        )
                                    }
                                    if (file.canRename) {
                                        AssistChip(
                                            onClick = { actions.rename(file) },
                                            label = { Text(stringResource(R.string.action_rename)) },
                                            leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
                                        )
                                    }
                                    if (!file.isShared) {
                                        AssistChip(
                                            onClick = { actions.move(listOf(file)) },
                                            label = { Text(stringResource(R.string.action_move)) },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null) },
                                        )
                                    }
                                    AssistChip(
                                        onClick = { actions.copy(listOf(file)) },
                                        label = { Text(stringResource(R.string.action_copy)) },
                                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                                    )
                                    val danger = MaterialTheme.colorScheme.error
                                    if (!file.isShared) {
                                        AssistChip(
                                            onClick = { actions.trash(listOf(file)); nav.back() },
                                            label = { Text(stringResource(R.string.action_delete)) },
                                            leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                            colors = AssistChipDefaults.assistChipColors(labelColor = danger, leadingIconContentColor = danger),
                                            border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = danger.copy(alpha = 0.5f)),
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            ListGroup(null, Modifier.padding(top = 8.dp)) {
                                val type = if (file.isFolder) stringResource(R.string.browser_type_folder) else file.mime
                                InfoRow(stringResource(R.string.details_type), type, Icons.Outlined.Description)
                                if (!file.isFolder) InfoRow(stringResource(R.string.details_size), Format.size(context, file.size), Icons.Outlined.Straighten)
                                InfoRow(
                                    stringResource(R.string.details_location),
                                    vm.location?.ifEmpty { null } ?: file.parentPath?.ifEmpty { null } ?: stringResource(R.string.root_folder),
                                    Icons.Outlined.Folder,
                                )
                                if (file.modifiedAt != null) InfoRow(stringResource(R.string.details_modified), Format.dateTime(file.modifiedAt), Icons.Outlined.Edit)
                                if (file.createdAt != null) InfoRow(stringResource(R.string.details_created), Format.dateTime(file.createdAt), Icons.Outlined.Schedule)
                                if (file.takenAt != null) InfoRow(stringResource(R.string.details_taken), Format.dateTime(file.takenAt), Icons.Outlined.PhotoCamera)
                                if (file.isTrashed) InfoRow(stringResource(R.string.details_trashed), Format.dateTime(file.trashedAt), Icons.Outlined.Delete)
                                if (file.id in offlineIds) InfoRow(stringResource(R.string.nav_offline), stringResource(R.string.details_offline_yes), Icons.Outlined.OfflinePin)
                                if (file.sha256 != null) InfoRow("SHA-256", file.sha256, Icons.Outlined.Fingerprint, mono = true)
                            }
                        }
                        if (!file.isFolder && withVersions && file.canEdit) {
                            item {
                                Row(
                                    Modifier.padding(start = 32.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(R.string.details_versions),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (vm.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                }
                            }
                            val v = vm.versions
                            when {
                                vm.versionsError != null -> item {
                                    Text(
                                        stringResource(R.string.details_versions_error),
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                                    )
                                }
                                v == null -> item { LoadingBox(Modifier.height(80.dp)) }
                                v.versions.isEmpty() -> item {
                                    Text(
                                        stringResource(R.string.details_no_versions),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                                    )
                                }
                                else -> item {
                                    val footer = listOfNotNull(
                                        v.keep?.let { keep -> pluralStringResource(R.plurals.details_versions_keep, keep, keep) },
                                        if (v.truncated) stringResource(R.string.details_versions_truncated) else null,
                                    ).joinToString("\n").ifEmpty { null }
                                    ListGroup(null, footer = footer) {
                                        v.versions.forEach { ver ->
                                            key(ver.id) {
                                                GroupRow(
                                                    title = stringResource(R.string.details_version_n, ver.version),
                                                    subtitle = listOf(Format.dateTime(ver.modifiedAt ?: ver.createdAt), Format.size(context, ver.size))
                                                        .filter { it.isNotEmpty() }.joinToString(" · "),
                                                    icon = Icons.Outlined.History,
                                                    trailing = {
                                                        Row {
                                                            IconButton(onClick = {
                                                                save(
                                                                    SaveRequest(
                                                                        versionFileName(file.name, ver.version),
                                                                        ver.mimeType ?: file.mime,
                                                                        "/api/v1/files/${file.id}/versions/${ver.version}/content",
                                                                    ),
                                                                )
                                                            }) { Icon(Icons.Outlined.FileDownload, stringResource(R.string.action_download)) }
                                                            if (!file.isTrashed) {
                                                                IconButton(onClick = { confirmRestore = ver }) {
                                                                    Icon(Icons.Outlined.Restore, stringResource(R.string.details_restore_version))
                                                                }
                                                            }
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    actions.Dialogs()
    confirmRestore?.let { ver ->
        ConfirmDialog(
            title = stringResource(R.string.details_restore_title, ver.version),
            text = stringResource(R.string.details_restore_text),
            confirmLabel = stringResource(R.string.action_restore),
            onConfirm = {
                vm.restoreVersion(ver) { e ->
                    if (e == null) nav.showMessage(contextRes.getString(R.string.details_restored, ver.version)) else nav.showError(e)
                }
            },
            onDismiss = { confirmRestore = null },
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String, icon: ImageVector, mono: Boolean = false) {
    SelectionContainer {
        GroupRow(
            title = label,
            subtitle = value,
            icon = icon,
            subtitleMaxLines = if (mono) 2 else 6,
            subtitleOverflow = if (mono) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
        )
    }
}
