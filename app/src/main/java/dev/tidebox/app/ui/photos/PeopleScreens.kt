package dev.tidebox.app.ui.photos

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.BurstMode
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.BurstsPage
import dev.tidebox.app.data.api.Face
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.api.PeopleResponse
import dev.tidebox.app.data.api.Person
import dev.tidebox.app.graph
import dev.tidebox.app.ui.browser.FileListViewModel
import dev.tidebox.app.ui.browser.LoadMoreFooter
import dev.tidebox.app.ui.browser.Page
import dev.tidebox.app.ui.browser.SelectionHeader
import dev.tidebox.app.ui.browser.SelectionToolbar
import dev.tidebox.app.ui.browser.rememberItemActions
import dev.tidebox.app.ui.common.ConfirmDialog
import dev.tidebox.app.ui.common.ErrorBox
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.common.TextInputDialog
import dev.tidebox.app.ui.design.CloudLoading
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.EmptyState
import dev.tidebox.app.ui.design.RefreshBox
import dev.tidebox.app.ui.design.RemoteImage
import dev.tidebox.app.ui.design.rememberCollapsingBar
import dev.tidebox.app.ui.design.rememberHaptics
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.BurstsRoute
import dev.tidebox.app.ui.nav.PersonRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

// People (server capability "people", docs/mobile-api.md): the faces the
// server found in the photos, grouped by person, and the owner's fixes.

/** The round picture of a person or of one face. */
@Composable
fun FaceAvatar(url: String?, contentDescription: String?, modifier: Modifier = Modifier) {
    RemoteImage(path = url, contentDescription = contentDescription, modifier = modifier.clip(CircleShape)) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Outlined.Person,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.fillMaxSize(0.5f),
            )
        }
    }
}

@Composable
private fun personName(person: Person?, fallback: String? = null): String =
    person?.name ?: fallback ?: stringResource(R.string.people_unnamed)

/** "214 items · 2019 – 2026" */
@Composable
private fun personSubtitle(person: Person): String {
    val count = pluralStringResource(R.plurals.photos_count, person.photos, person.photos)
    val from = person.from?.take(4)
    val to = person.to?.take(4)
    val years = when {
        from == null || to == null -> null
        from == to -> from
        else -> "$from – $to"
    }
    return listOfNotNull(count, years).joinToString(" · ")
}

/** The People view of Photos: a grid of round faces, hidden people on request. */
@Composable
internal fun PeopleView(nav: AppNavigator) {
    val graph = LocalContext.current.graph
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    val cleanup = serverState.has(Feature.PHOTO_CLEANUP)
    val vm: LoadViewModel<PeopleResponse> = viewModel(key = "people") { LoadViewModel { apiCall { graph.api().people() } } }
    val bursts: LoadViewModel<BurstsPage> = viewModel(key = "bursts-count") {
        LoadViewModel { apiCall { graph.api().bursts(limit = 1) } }
    }
    // Reload on every visit: names, merges and hidden people change on the person page.
    LaunchedEffect(Unit) {
        vm.refresh()
        if (cleanup) bursts.refresh()
    }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    val data = vm.data
    RefreshBox(
        isRefreshing = vm.refreshing,
        onRefresh = {
            vm.refresh(pull = true)
            if (cleanup) bursts.refresh()
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        when {
            data == null && vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.refresh() })
            data == null -> CloudLoading()
            data.state != "ok" -> EmptyState(
                icon = Icons.Outlined.People,
                title = stringResource(R.string.people_off_title),
                text = stringResource(R.string.people_off_hint),
            )
            else -> {
                val visible = data.people.filter { !it.hidden }
                val hidden = data.people.filter { it.hidden }
                val burstCount = if (cleanup) bursts.data?.total ?: 0 else 0
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(100.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (burstCount > 0) {
                        item(key = "bursts", span = { GridItemSpan(maxLineSpan) }) {
                            BurstsCard(burstCount) { nav.navigate(BurstsRoute) }
                        }
                    }
                    if (visible.isEmpty() && hidden.isEmpty()) {
                        item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                                EmptyState(
                                    icon = Icons.Outlined.Face,
                                    title = stringResource(R.string.people_empty),
                                    text = stringResource(R.string.people_empty_hint),
                                )
                            }
                        }
                    }
                    items(visible, key = { it.id }) { person ->
                        PersonTile(person, onClick = { nav.navigate(PersonRoute(person.id, person.name)) }, modifier = Modifier.animateItem())
                    }
                    if (hidden.isNotEmpty()) {
                        item(key = "hidden", span = { GridItemSpan(maxLineSpan) }) {
                            TextButton(onClick = { showHidden = !showHidden }) {
                                Text(stringResource(R.string.people_hidden_toggle, hidden.size))
                                Icon(
                                    if (showHidden) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    contentDescription = null,
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                            }
                        }
                        if (showHidden) {
                            items(hidden, key = { "h-${it.id}" }) { person ->
                                PersonTile(person, onClick = { nav.navigate(PersonRoute(person.id, person.name)) }, modifier = Modifier.animateItem())
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonTile(person: Person, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val name = personName(person)
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FaceAvatar(person.coverUrl, contentDescription = name, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
        Text(
            name,
            style = MaterialTheme.typography.titleSmall,
            color = if (person.name == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            pluralStringResource(R.plurals.photos_count, person.photos, person.photos),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** "12 bursts to review" with a button to the cleanup. */
@Composable
internal fun BurstsCard(count: Int, onReview: () -> Unit) {
    Surface(
        onClick = onReview,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.BurstMode, contentDescription = null)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(pluralStringResource(R.plurals.bursts_card, count, count), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.bursts_card_text), style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = onReview) { Text(stringResource(R.string.bursts_card_review)) }
        }
    }
}

// ---------------------------------------------------------------------------
// One person
// ---------------------------------------------------------------------------

/** The photos of a person, newest first; the person itself comes with every page. */
class PersonPhotosViewModel(graph: AppGraph, private val personId: Long) : FileListViewModel(graph) {
    var person by mutableStateOf<Person?>(null)

    init {
        followViewerChanges()
    }

    override suspend fun fetch(cursor: String?): Page<FileItem> {
        val page = apiCall { graph.api().personPhotos(personId, limit = 500, cursor = cursor) }
        page.person?.let { person = it }
        return Page(page.items, page.nextCursor)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PersonScreen(nav: AppNavigator, personId: Long, name: String?) {
    val graph = LocalContext.current.graph
    val vm: PersonPhotosViewModel = viewModel(key = "person-$personId") { PersonPhotosViewModel(graph, personId) }
    val faces: LoadViewModel<List<Face>> = viewModel(key = "person-faces-$personId") {
        LoadViewModel { apiCall { graph.api().personFaces(personId) }.faces }
    }
    val others: LoadViewModel<List<Person>> = viewModel(key = "person-others-$personId") {
        LoadViewModel { apiCall { graph.api().people() }.people.filter { it.id != personId } }
    }
    val actions = rememberItemActions(nav) { vm.refresh() }
    val bar = rememberCollapsingBar()
    val haptics = rememberHaptics()
    var tab by rememberSaveable { mutableStateOf(0) }
    var faceSelection by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<PickFor?>(null) }
    var mergeWith by remember { mutableStateOf<Person?>(null) }
    val person = vm.person
    val title = personName(person, name)

    LaunchedEffect(Unit) { if (!vm.loaded) vm.refresh() }
    LaunchedEffect(tab) { if (tab == 1) faces.ensure() }
    LaunchedEffect(vm.errorEvent) { vm.errorEvent?.let { nav.showError(it); vm.errorEvent = null } }
    BackHandler(enabled = vm.selectionMode) { vm.clearSelection() }
    BackHandler(enabled = faceSelection.isNotEmpty()) { faceSelection = emptySet() }
    nav.ReportSelection(vm.selectionMode || faceSelection.isNotEmpty())

    /** Runs a change on the server, then [after] with its answer; errors become a message. */
    fun <T> change(call: suspend () -> T, after: (T) -> Unit) {
        nav.scope.launch {
            try {
                after(call())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nav.showError(e)
            }
        }
    }

    fun update(body: kotlinx.serialization.json.JsonObject, done: (Person?) -> Unit = {}) =
        change({ apiCall { graph.api().updatePerson(personId, body) }.person }) { p ->
            if (p != null) vm.person = p
            done(p)
        }

    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            if (vm.selectionMode) {
                SelectionHeader(vm.selected.size, onClose = { vm.clearSelection() }, onSelectAll = { vm.selectAll() })
            } else {
                CollapsingTopBar(
                    title = title,
                    scrollBehavior = bar,
                    subtitle = person?.let { personSubtitle(it) },
                    navigationIcon = { NavIcon(onBack = { nav.back() }) },
                    actions = {
                        IconButton(onClick = { renaming = true }) { Icon(Icons.Outlined.Edit, stringResource(R.string.person_rename)) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.person_more)) }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.person_merge)) },
                                    leadingIcon = { Icon(Icons.Outlined.People, null) },
                                    onClick = {
                                        menu = false
                                        others.refresh()
                                        picking = PickFor.Merge
                                    },
                                )
                                val hidden = person?.hidden == true
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (hidden) R.string.person_unhide else R.string.person_hide)) },
                                    leadingIcon = { Icon(if (hidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, null) },
                                    onClick = {
                                        menu = false
                                        update(buildJsonObject { put("hidden", !hidden) }) {
                                            if (!hidden) {
                                                nav.showMessage(nav.string(R.string.person_hidden_done))
                                                nav.back()
                                            }
                                        }
                                    },
                                )
                                if (person?.name != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.person_remove_name)) },
                                        leadingIcon = { Icon(Icons.Outlined.Close, null) },
                                        onClick = {
                                            menu = false
                                            update(buildJsonObject { put("name", JsonNull) })
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
    ) { inner ->
        Column(Modifier.padding(inner).fillMaxSize()) {
            RequireFeature(Feature.PEOPLE) {
                Column(Modifier.fillMaxSize()) {
                    // Connected toggle buttons, like the list/grid switch of Files.
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    ) {
                        listOf(R.string.person_tab_photos, R.string.person_tab_faces).forEachIndexed { i, label ->
                            ToggleButton(
                                checked = tab == i,
                                onCheckedChange = {
                                    if (tab != i) haptics.tick()
                                    tab = i
                                    vm.clearSelection()
                                    faceSelection = emptySet()
                                },
                                shapes = if (i == 0) ButtonGroupDefaults.connectedLeadingButtonShapes() else ButtonGroupDefaults.connectedTrailingButtonShapes(),
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(label)) }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (tab == 0) {
                            RefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
                                when {
                                    vm.loading || (!vm.loaded && vm.error == null) -> SkeletonGrid()
                                    vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.refresh() })
                                    vm.items.isEmpty() -> EmptyState(icon = Icons.Outlined.PhotoLibrary, title = stringResource(R.string.album_empty))
                                    else -> MediaTimeline(
                                        items = vm.items,
                                        selection = vm.selected,
                                        onSelectionChange = { vm.selected = it },
                                        onOpen = { item -> nav.opener.openMedia(item, vm.items) },
                                        contentPadding = PaddingValues(bottom = 96.dp),
                                        onNearEnd = { vm.loadMore() },
                                        footer = {
                                            item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LoadMoreFooter(vm) }
                                            }
                                        },
                                    )
                                }
                            }
                            SelectionToolbar(
                                visible = vm.selectionMode,
                                vm = vm,
                                actions = actions,
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        } else {
                            FacesGrid(
                                vm = faces,
                                selection = faceSelection,
                                onToggle = { id ->
                                    haptics.tick()
                                    faceSelection = if (id in faceSelection) faceSelection - id else faceSelection + id
                                },
                            )
                            if (faceSelection.isNotEmpty()) {
                                FaceActions(
                                    count = faceSelection.size,
                                    onClose = { faceSelection = emptySet() },
                                    onMove = {
                                        others.refresh()
                                        picking = PickFor.Move
                                    },
                                    onCover = if (faceSelection.size == 1) {
                                        {
                                            update(buildJsonObject { put("cover_face_id", faceSelection.first()) }) {
                                                faceSelection = emptySet()
                                                nav.showMessage(nav.string(R.string.faces_cover_done))
                                            }
                                        }
                                    } else null,
                                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    actions.Dialogs()

    if (renaming) {
        TextInputDialog(
            title = stringResource(R.string.person_rename_title),
            label = stringResource(R.string.person_name_label),
            initial = person?.name ?: "",
            confirmLabel = stringResource(R.string.action_save),
            onConfirm = { update(buildJsonObject { put("name", it) }) },
            onDismiss = { renaming = false },
        )
    }

    picking?.let { purpose ->
        PersonPickerDialog(
            title = if (purpose == PickFor.Merge) {
                stringResource(R.string.person_merge_title)
            } else {
                pluralStringResource(R.plurals.faces_move_title, faceSelection.size, faceSelection.size)
            },
            people = others.data,
            error = others.error,
            allowNew = purpose == PickFor.Move,
            onPick = { target ->
                picking = null
                if (purpose == PickFor.Merge) {
                    mergeWith = target
                } else {
                    val moved = faceSelection
                    change({
                        apiCall {
                            graph.api().moveFaces(personId, buildJsonObject {
                                putJsonArray("faces") { moved.forEach { add(it) } }
                                if (target == null) put("to", JsonNull) else put("to", target.id)
                            })
                        }
                    }) { result ->
                        faceSelection = emptySet()
                        nav.showMessage(nav.context.resources.getQuantityString(R.plurals.faces_moved, moved.size, moved.size))
                        if (result.source == null) {
                            nav.back()
                        } else {
                            vm.person = result.source
                            faces.refresh()
                            vm.refresh()
                        }
                    }
                }
            },
            onDismiss = { picking = null },
        )
    }

    mergeWith?.let { other ->
        ConfirmDialog(
            title = stringResource(R.string.person_merge_title),
            text = stringResource(R.string.person_merge_text, title, personName(other)),
            confirmLabel = stringResource(R.string.person_merge_confirm),
            onConfirm = {
                mergeWith = null
                change({
                    apiCall {
                        graph.api().mergePeople(buildJsonObject {
                            put("into", personId)
                            putJsonArray("people") { add(other.id) }
                        })
                    }.person
                }) { merged ->
                    if (merged != null) vm.person = merged
                    nav.showMessage(nav.string(R.string.person_merged))
                    faces.refresh()
                    vm.refresh()
                }
            },
            onDismiss = { mergeWith = null },
        )
    }
}

private enum class PickFor { Merge, Move }

/** The faces of the person; a tap selects. */
@Composable
private fun FacesGrid(vm: LoadViewModel<List<Face>>, selection: Set<Long>, onToggle: (Long) -> Unit) {
    val data = vm.data
    RefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
        when {
            data == null && vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.refresh() })
            data == null -> CloudLoading()
            data.isEmpty() -> EmptyState(icon = Icons.Outlined.Face, title = stringResource(R.string.faces_empty))
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(84.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "hint", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(R.string.faces_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(data, key = { it.id }) { face ->
                    val selected = face.id in selection
                    Box(Modifier.aspectRatio(1f).clip(CircleShape).clickable { onToggle(face.id) }) {
                        FaceAvatar(
                            face.pictureUrl,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (selected) Modifier.padding(6.dp).border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), CircleShape) else Modifier,
                                ),
                        )
                        if (selected) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(24.dp)
                                    .background(MaterialTheme.colorScheme.surface, CircleShape),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FaceActions(count: Int, onClose: () -> Unit, onMove: () -> Unit, onCover: (() -> Unit)?, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, stringResource(R.string.action_cancel)) }
            Text("$count", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 8.dp))
            if (onCover != null) {
                TextButton(onClick = onCover) { Text(stringResource(R.string.faces_cover)) }
            }
            FilledTonalButton(onClick = onMove) { Text(stringResource(R.string.faces_move)) }
        }
    }
}

/** Picks another person; with [allowNew], "New person" (null) first. */
@Composable
private fun PersonPickerDialog(
    title: String,
    people: List<Person>?,
    error: Throwable?,
    allowNew: Boolean,
    onPick: (Person?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            when {
                people == null && error != null -> ErrorBox(error, onRetry = null)
                people == null -> Box(Modifier.fillMaxWidth().heightIn(min = 120.dp), contentAlignment = Alignment.Center) { CloudLoading() }
                else -> LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    if (allowNew) {
                        item(key = "new") {
                            PickerRow(onClick = { onPick(null) }, leading = {
                                Box(
                                    Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Outlined.PersonAdd, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                            }, title = stringResource(R.string.faces_new_person), subtitle = null)
                        }
                    }
                    items(people.sortedWith(compareBy<Person>({ it.hidden }, { it.name == null }, { -it.photos })), key = { it.id }) { p ->
                        PickerRow(
                            onClick = { onPick(p) },
                            leading = { FaceAvatar(p.coverUrl, null, Modifier.size(40.dp)) },
                            title = personName(p),
                            subtitle = pluralStringResource(R.plurals.photos_count, p.photos, p.photos),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun PickerRow(onClick: () -> Unit, leading: @Composable () -> Unit, title: String, subtitle: String?) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
