package dev.tidebox.app.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.graph
import dev.tidebox.app.ui.common.MessageBox
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.nav.AppNavigator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Parameters of GET search. */
data class SearchParams(
    val q: String = "",
    val type: String? = null,
    val date: String? = null,
    val size: String? = null,
    val starred: Boolean = false,
    val sort: String = "name",
) {
    /** The API needs at least `q` or one filter; an empty search shows nothing. */
    val isEmpty: Boolean get() = q.isBlank() && type == null && date == null && size == null && !starred
}

class SearchViewModel(graph: AppGraph) : FileListViewModel(graph) {
    var params by mutableStateOf(SearchParams())
        private set
    /** The parameters of the shown results (cursors go with them). */
    private var active = SearchParams()
    private var debounce: Job? = null

    override suspend fun fetch(cursor: String?): Page<FileItem> {
        val p = active
        val page = apiCall {
            graph.api().search(
                q = p.q.trim().take(200).ifBlank { null },
                type = p.type,
                date = p.date,
                size = p.size,
                starred = if (p.starred) true else null,
                sort = p.sort,
                limit = 100,
                cursor = cursor,
                // Also inside folders other accounts shared with this one (by name).
                shared = if (graph.server.has(Feature.PEOPLE_SHARING) && p.q.isNotBlank() && !p.starred) 1 else null,
            )
        }
        return Page(page.items, page.nextCursor)
    }

    fun update(newParams: SearchParams, immediate: Boolean = false) {
        params = newParams
        debounce?.cancel()
        debounce = viewModelScope.launch {
            if (!immediate) delay(400)
            active = newParams
            if (newParams.isEmpty) {
                clear()
            } else {
                refresh()
            }
        }
    }

    private fun clear() {
        items = emptyList()
        clearSelection()
    }
}

private val DefaultTypes = listOf("folder", "image", "video", "audio", "pdf", "document", "archive", "text")
private val DefaultDates = listOf("today", "week", "month", "year")
private val DefaultSizes = listOf("small", "medium", "large", "huge")

@Composable
private fun typeLabel(v: String): String = when (v) {
    "folder" -> stringResource(R.string.browser_type_folders)
    "image" -> stringResource(R.string.browser_type_image)
    "video" -> stringResource(R.string.browser_type_video)
    "audio" -> stringResource(R.string.browser_type_audio)
    "pdf" -> stringResource(R.string.browser_type_pdf)
    "document" -> stringResource(R.string.browser_type_document)
    "archive" -> stringResource(R.string.browser_type_archive)
    "text" -> stringResource(R.string.browser_type_text)
    else -> v
}

@Composable
private fun dateLabel(v: String): String = when (v) {
    "today" -> stringResource(R.string.browser_date_today)
    "week" -> stringResource(R.string.browser_date_week)
    "month" -> stringResource(R.string.browser_date_month)
    "year" -> stringResource(R.string.browser_date_year)
    else -> v
}

@Composable
private fun sizeLabel(v: String): String = when (v) {
    "small" -> stringResource(R.string.browser_size_small)
    "medium" -> stringResource(R.string.browser_size_medium)
    "large" -> stringResource(R.string.browser_size_large)
    "huge" -> stringResource(R.string.browser_size_huge)
    else -> v
}

/**
 * A filter chip with a drop-down of values (and "any"); the current choice
 * has a check. [onOpen] runs before the menu opens (it drops the keyboard).
 */
@Composable
private fun DropdownChip(
    label: String,
    value: String?,
    values: List<String>,
    valueLabel: @Composable (String) -> String,
    onOpen: () -> Unit,
    onChange: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val check: @Composable () -> Unit = { Icon(Icons.Filled.Check, null) }
    Box {
        FilterChip(
            selected = value != null,
            onClick = { onOpen(); open = true },
            label = { Text(if (value != null) valueLabel(value) else label) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.browser_filter_any)) },
                trailingIcon = if (value == null) check else null,
                onClick = { open = false; onChange(null) },
            )
            values.forEach { v ->
                DropdownMenuItem(
                    text = { Text(valueLabel(v)) },
                    trailingIcon = if (v == value) check else null,
                    onClick = { open = false; onChange(v) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(nav: AppNavigator) {
    val graph = LocalContext.current.graph
    val vm: SearchViewModel = viewModel(key = "search") { SearchViewModel(graph) }
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    val viewMode by graph.settings.viewMode.collectAsStateWithLifecycle(initialValue = "list")
    val actions = rememberItemActions(nav) { if (!vm.params.isEmpty) vm.refresh() }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    // Picking a filter or an order ends typing: without the focus the
    // keyboard does not come back when the drop-down menu closes.
    val dropKeyboard: () -> Unit = {
        focusManager.clearFocus()
        keyboard?.hide()
    }
    val caps = serverState.caps
    val types = caps?.search?.types?.takeIf { it.isNotEmpty() } ?: DefaultTypes
    val dates = caps?.search?.dates?.takeIf { it.isNotEmpty() } ?: DefaultDates
    val sizes = caps?.search?.sizes?.takeIf { it.isNotEmpty() } ?: DefaultSizes
    val sorts = caps?.search?.sorts?.takeIf { it.isNotEmpty() } ?: SortOrders
    val p = vm.params

    LaunchedEffect(Unit) { if (p.isEmpty) runCatching { focus.requestFocus() } }
    LaunchedEffect(vm.errorEvent) { vm.errorEvent?.let { nav.showError(it); vm.errorEvent = null } }
    BackHandler(enabled = vm.selectionMode) { vm.clearSelection() }
    nav.ReportSelection(vm.selectionMode)

    Scaffold(
        topBar = {
            if (vm.selectionMode) {
                SelectionHeader(vm.selected.size, onClose = { vm.clearSelection() }, onSelectAll = { vm.selectAll() })
            } else {
                TopAppBar(
                    navigationIcon = { NavIcon(onBack = { nav.back() }) },
                    title = {
                        TextField(
                            value = p.q,
                            onValueChange = { vm.update(p.copy(q = it)) },
                            placeholder = { Text(stringResource(R.string.browser_search_hint)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                keyboard?.hide()
                                vm.update(p, immediate = true)
                            }),
                            trailingIcon = if (p.q.isNotEmpty()) {
                                {
                                    IconButton(onClick = { vm.update(p.copy(q = "")) }) {
                                        Icon(Icons.Filled.Clear, stringResource(R.string.browser_clear_search))
                                    }
                                }
                            } else null,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    },
                    actions = {
                        SortMenuButton(current = p.sort, orders = sorts) {
                            dropKeyboard()
                            vm.update(p.copy(sort = it), immediate = true)
                        }
                    },
                )
            }
        },
    ) { inner ->
        androidx.compose.foundation.layout.Box(Modifier.padding(inner).fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            RequireFeature(Feature.FILES) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DropdownChip(stringResource(R.string.browser_filter_type), p.type, types, { typeLabel(it) }, dropKeyboard) {
                        dropKeyboard()
                        vm.update(p.copy(type = it), immediate = true)
                    }
                    DropdownChip(stringResource(R.string.browser_filter_date), p.date, dates, { dateLabel(it) }, dropKeyboard) {
                        dropKeyboard()
                        vm.update(p.copy(date = it), immediate = true)
                    }
                    DropdownChip(stringResource(R.string.browser_filter_size), p.size, sizes, { sizeLabel(it) }, dropKeyboard) {
                        dropKeyboard()
                        vm.update(p.copy(size = it), immediate = true)
                    }
                    FilterChip(
                        selected = p.starred,
                        onClick = {
                            dropKeyboard()
                            vm.update(p.copy(starred = !p.starred), immediate = true)
                        },
                        label = { Text(stringResource(R.string.nav_starred)) },
                        leadingIcon = if (p.starred) {
                            { Icon(Icons.Filled.Star, null) }
                        } else null,
                    )
                }
                if (actions.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (p.isEmpty) {
                    // Centred in the space above the keyboard, so it stays visible while typing.
                    MessageBox(
                        icon = Icons.Outlined.Search,
                        title = stringResource(R.string.browser_search_start),
                        text = stringResource(R.string.browser_search_start_text),
                        modifier = Modifier.imePadding(),
                    )
                } else {
                    FileListBody(
                        vm = vm,
                        actions = actions,
                        grid = viewMode == "grid",
                        showLocation = true,
                        emptyIcon = Icons.Outlined.SearchOff,
                        emptyText = stringResource(R.string.browser_search_none),
                        onOpen = { item ->
                            if (item.isFolder) nav.openFolder(item) else nav.openFile(item, vm.items.filter { !it.isFolder })
                        },
                    )
                }
            }
        }
        SelectionToolbar(vm.selectionMode, vm, actions, Modifier.align(Alignment.BottomCenter))
        }
    }
    actions.Dialogs()
}
