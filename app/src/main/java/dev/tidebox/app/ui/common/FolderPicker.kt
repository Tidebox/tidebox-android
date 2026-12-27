package dev.tidebox.app.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.tidebox.app.R
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.AppJson
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.graph
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.rememberCollapsingBar
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A picked destination: [folderId] null is the root; [label] is the path for display. */
data class PickedFolder(val folderId: String?, val label: String)

/**
 * Full-screen folder picker (move, copy, upload destination, backup folder).
 * [excludeIds]: folders that cannot be entered or chosen (a folder being moved).
 * [rootId]/[rootName]: start in that folder and never go above it (a move
 * inside a folder another account shared with this one); by default the
 * account's own root.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderPickerDialog(
    title: String,
    confirmLabel: String,
    excludeIds: Set<String> = emptySet(),
    rootId: String? = null,
    rootName: String? = null,
    onPicked: (PickedFolder) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val rootLabel = stringResource(R.string.root_folder)
    // Trail of (id, name); the first entry is the root (or the given folder).
    val trail = remember { mutableStateListOf<Pair<String?, String>>(rootId to (rootName ?: rootLabel)) }
    var folders by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    val current = trail.last()

    LaunchedEffect(current.first, reload) {
        loading = true
        error = null
        try {
            val api = graph.api()
            val all = mutableListOf<FileItem>()
            var cursor: String? = null
            do {
                val page = apiCall { api.children(current.first ?: "root", sort = "name", type = "folder", limit = 500, cursor = cursor) }
                all += page.items
                cursor = page.nextCursor
            } while (cursor != null && all.size < 5000)
            folders = all.distinctBy { it.id }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = e
        }
        loading = false
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            val bar = rememberCollapsingBar()
            Scaffold(
                modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
                topBar = {
                    CollapsingTopBar(
                        title = title,
                        scrollBehavior = bar,
                        navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.action_cancel)) } },
                        actions = {
                            IconButton(onClick = { creating = true }) {
                                Icon(Icons.Outlined.CreateNewFolder, stringResource(R.string.action_new_folder))
                            }
                        },
                    )
                },
                bottomBar = {
                    Surface(tonalElevation = 3.dp) {
                        Row(
                            Modifier.fillMaxWidth().padding(16.dp),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
                            Button(
                                enabled = current.first == null || current.first !in excludeIds,
                                onClick = {
                                    val label = (if (rootId != null) trail else trail.drop(1)).joinToString(" / ") { it.second }
                                    onPicked(PickedFolder(current.first, label))
                                },
                            ) { Text(confirmLabel) }
                        }
                    }
                },
            ) { inner ->
                Column(Modifier.padding(inner).fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                        trail.forEachIndexed { index, (_, name) ->
                            if (index > 0) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.align(Alignment.CenterVertically))
                            TextButton(onClick = { while (trail.size > index + 1) trail.removeAt(trail.lastIndex) }) {
                                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    HorizontalDivider()
                    Box(Modifier.weight(1f)) {
                        when {
                            loading -> LoadingBox()
                            error != null -> ErrorBox(error!!, onRetry = { reload++ })
                            folders.isEmpty() -> EmptyBox(Icons.Outlined.FolderOff, stringResource(R.string.picker_no_subfolders))
                            else -> LazyColumn(Modifier.fillMaxSize()) {
                                items(folders, key = { it.id }) { f ->
                                    val excluded = f.id in excludeIds
                                    ListItem(
                                        headlineContent = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        leadingContent = {
                                            Icon(
                                                Icons.Outlined.Folder,
                                                null,
                                                tint = if (excluded) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                                            )
                                        },
                                        trailingContent = if (f.hasChildren == true && !excluded) {
                                            { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) }
                                        } else null,
                                        modifier = Modifier.clickable(enabled = !excluded) { trail.add(f.id to f.name) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        TextInputDialog(
            title = stringResource(R.string.action_new_folder),
            label = stringResource(R.string.field_name),
            confirmLabel = stringResource(R.string.action_create),
            onConfirm = { name ->
                scope.launch {
                    try {
                        val body = buildJsonObject {
                            put("parent_id", current.first)
                            put("name", name)
                        }
                        val created = try {
                            apiCall { graph.api().createFolder(body) }.item
                        } catch (e: ApiException) {
                            // A retried create answers name_conflict with the folder made by the first try.
                            val existing = e.body?.get("existing")
                                ?.let { runCatching { AppJson.decodeFromJsonElement(FileItem.serializer(), it) }.getOrNull() }
                            if (e.code == "name_conflict" && existing?.isFolder == true) existing else throw e
                        }
                        trail.add(created.id to created.name)
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        android.widget.Toast.makeText(context, e.userMessage(context), android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            },
            onDismiss = { creating = false },
        )
    }
}
