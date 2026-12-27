package dev.tidebox.app.ui.photos

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BurstMode
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.Album
import dev.tidebox.app.data.api.AutoAlbum
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.api.PhotoCover
import dev.tidebox.app.data.api.PlacesResponse
import dev.tidebox.app.graph
import dev.tidebox.app.ui.browser.FileListViewModel
import dev.tidebox.app.ui.browser.LoadMoreFooter
import dev.tidebox.app.ui.browser.Page
import dev.tidebox.app.ui.browser.SelectionHeader
import dev.tidebox.app.ui.browser.SelectionToolbar
import dev.tidebox.app.ui.browser.rememberItemActions
import dev.tidebox.app.ui.common.ErrorBox
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.design.CloudLoading
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.EmptyState
import dev.tidebox.app.ui.design.RefreshBox
import dev.tidebox.app.ui.design.RemoteImage
import dev.tidebox.app.ui.design.ShimmerBox
import dev.tidebox.app.ui.design.rememberCollapsingBar
import dev.tidebox.app.ui.design.rememberHaptics
import dev.tidebox.app.ui.nav.AlbumRoute
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.AutoAlbumRoute
import dev.tidebox.app.ui.nav.BackupSettingsRoute
import dev.tidebox.app.ui.nav.BurstsRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The gallery: every photo and video with a capture date (GET /photos). */
class PhotosViewModel(graph: AppGraph) : FileListViewModel(graph) {
    var kind by mutableStateOf("all")
        private set
    var undated by mutableStateOf(0)
        private set

    init {
        followViewerChanges()
    }

    override suspend fun fetch(cursor: String?): Page<FileItem> {
        val withKind = kind != "all" && graph.server.has(Feature.PHOTO_METADATA)
        val page = apiCall { graph.api().photos(kind = if (withKind) kind else null, limit = 500, cursor = cursor) }
        if (cursor == null) undated = page.undated ?: 0
        return Page(page.items, page.nextCursor)
    }

    fun applyKind(newKind: String) {
        if (newKind == kind) return
        kind = newKind
        items = emptyList()
        refresh()
    }
}

/** Photos of a manual album (id) or of an automatic one (key). */
class AlbumItemsViewModel(graph: AppGraph, private val albumId: String?, private val autoKey: String?) : FileListViewModel(graph) {
    init {
        followViewerChanges()
    }

    override suspend fun fetch(cursor: String?): Page<FileItem> {
        val api = graph.api()
        val page = if (albumId != null) {
            apiCall { api.albumItems(albumId, limit = 500, cursor = cursor) }
        } else {
            apiCall { api.autoAlbumItems(autoKey ?: "", limit = 500, cursor = cursor) }
        }
        return Page(page.items, page.nextCursor)
    }
}

/** A one-shot list (places, albums, automatic albums) with reload. */
class LoadViewModel<T>(private val load: suspend () -> T) : ViewModel() {
    var data by mutableStateOf<T?>(null)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var refreshing by mutableStateOf(false)
        private set
    private var started = false

    fun ensure() {
        if (!started) refresh()
    }

    fun refresh(pull: Boolean = false) {
        started = true
        if (pull) refreshing = true
        viewModelScope.launch {
            try {
                data = load()
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (data == null) error = e
            } finally {
                refreshing = false
            }
        }
    }
}

private enum class PhotoView(val label: Int, val icon: ImageVector, val feature: String) {
    Timeline(R.string.photos_view_timeline, Icons.Outlined.CalendarMonth, Feature.PHOTOS),
    Map(R.string.photos_view_map, Icons.Outlined.Map, Feature.PHOTO_METADATA),
    Places(R.string.photos_view_places, Icons.Outlined.Place, Feature.PHOTO_METADATA),
    Auto(R.string.photos_view_auto, Icons.Outlined.AutoAwesome, Feature.PHOTO_METADATA),
    Albums(R.string.photos_view_albums, Icons.Outlined.PhotoAlbum, Feature.ALBUMS),
    People(R.string.photos_view_people, Icons.Outlined.People, Feature.PEOPLE),
}

private val kinds = listOf(
    "all" to R.string.photos_kind_all,
    "photo" to R.string.photos_kind_photo,
    "video" to R.string.photos_kind_video,
    "screenshot" to R.string.photos_kind_screenshot,
    "selfie" to R.string.photos_kind_selfie,
    "panorama" to R.string.photos_kind_panorama,
    "raw" to R.string.photos_kind_raw,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotosScreen(nav: AppNavigator) {
    RequireFeature(Feature.PHOTOS) { PhotosContent(nav) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
private fun PhotosContent(nav: AppNavigator) {
    val graph = LocalContext.current.graph
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    val vm: PhotosViewModel = viewModel(key = "photos") { PhotosViewModel(graph) }
    val actions = rememberItemActions(nav) { vm.refresh() }
    val views = PhotoView.entries.filter { serverState.has(it.feature) }
    var viewName by rememberSaveable { mutableStateOf(PhotoView.Timeline.name) }
    val view = views.firstOrNull { it.name == viewName } ?: PhotoView.Timeline
    val bar = rememberCollapsingBar()
    val haptics = rememberHaptics()
    val timelineState = rememberLazyGridState()

    LaunchedEffect(Unit) { if (!vm.loaded) vm.refresh() }
    LaunchedEffect(vm.errorEvent) { vm.errorEvent?.let { nav.showError(it); vm.errorEvent = null } }
    BackHandler(enabled = vm.selectionMode) { vm.clearSelection() }
    nav.ReportSelection(vm.selectionMode)

    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            if (vm.selectionMode) {
                SelectionHeader(vm.selected.size, onClose = { vm.clearSelection() }, onSelectAll = { vm.selectAll() })
            } else {
                Column {
                    CollapsingTopBar(
                        title = stringResource(R.string.nav_photos),
                        scrollBehavior = bar,
                        subtitle = if (view == PhotoView.Timeline && vm.loaded && vm.items.isNotEmpty()) {
                            if (vm.cursor != null) stringResource(R.string.browser_item_count_more, vm.items.size) else pluralStringResource(R.plurals.photos_count, vm.items.size, vm.items.size)
                        } else null,
                        // Same height in every view: the chip row below does not jump.
                        reserveSubtitle = true,
                        actions = {
                            if (view == PhotoView.Timeline && serverState.has(Feature.PHOTO_METADATA)) {
                                KindMenu(vm.kind) { vm.applyKind(it) }
                            }
                            if (serverState.has(Feature.PHOTO_CLEANUP)) {
                                IconButton(onClick = { nav.navigate(BurstsRoute) }) {
                                    Icon(Icons.Outlined.BurstMode, stringResource(R.string.bursts_action))
                                }
                            }
                        },
                    )
                    if (views.size > 1) {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            views.forEach { v ->
                                val checked = v == view
                                // Scrolls the row so the selected chip is fully visible.
                                val requester = remember { BringIntoViewRequester() }
                                LaunchedEffect(checked) {
                                    if (checked) {
                                        withFrameNanos { }
                                        requester.bringIntoView()
                                    }
                                }
                                ToggleButton(
                                    checked = checked,
                                    onCheckedChange = {
                                        if (v != view) haptics.tick()
                                        viewName = v.name
                                    },
                                    modifier = Modifier.bringIntoViewRequester(requester),
                                ) {
                                    Icon(v.icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                                    Text(stringResource(v.label), modifier = Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            AnimatedContent(
                targetState = view,
                // A quick cross-fade, like the bottom bar tabs.
                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) },
                label = "photo-view",
            ) { v ->
                when (v) {
                    PhotoView.Timeline -> TimelineView(nav, vm, timelineState)
                    PhotoView.Map -> PhotoMapView(nav)
                    PhotoView.Places -> PlacesView(nav)
                    PhotoView.Auto -> AutoAlbumsView(nav)
                    PhotoView.Albums -> AlbumsView(nav)
                    PhotoView.People -> PeopleView(nav)
                }
            }
            SelectionToolbar(
                visible = vm.selectionMode,
                vm = vm,
                actions = actions,
                modifier = Modifier.align(Alignment.BottomCenter),
                moveTrash = true,
            )
        }
    }
    actions.Dialogs()
}

@Composable
private fun KindMenu(current: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.FilterList, stringResource(R.string.photos_filter)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            kinds.forEach { (k, label) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    trailingIcon = if (k == current) {
                        { Icon(Icons.Filled.Check, null) }
                    } else null,
                    onClick = {
                        open = false
                        onSelect(k)
                    },
                )
            }
        }
    }
}

@Composable
private fun TimelineView(nav: AppNavigator, vm: PhotosViewModel, state: LazyGridState) {
    RefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
        when {
            vm.loading || (!vm.loaded && vm.error == null) -> SkeletonGrid()
            vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.refresh() })
            vm.items.isEmpty() -> EmptyState(
                icon = Icons.Outlined.PhotoLibrary,
                title = stringResource(R.string.photos_empty),
                text = stringResource(R.string.photos_empty_hint),
                actionLabel = stringResource(R.string.photos_empty_action),
                onAction = { nav.navigateTop(BackupSettingsRoute) },
            )
            else -> MediaTimeline(
                items = vm.items,
                state = state,
                selection = vm.selected,
                onSelectionChange = { vm.selected = it },
                onOpen = { item -> nav.opener.openMedia(item, vm.items) },
                contentPadding = PaddingValues(bottom = 96.dp),
                onNearEnd = { vm.loadMore() },
                footer = {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            LoadMoreFooter(vm)
                            if (vm.cursor == null && vm.undated > 0) {
                                Text(
                                    pluralStringResource(R.plurals.photos_undated_count, vm.undated, vm.undated),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(24.dp),
                                )
                            }
                        }
                    }
                },
            )
        }
    }
}

/** Placeholder of a photo grid while the first page loads. */
@Composable
fun SkeletonGrid(columns: Int = 4) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        userScrollEnabled = false,
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "h") {
            ShimmerBox(Modifier.padding(16.dp).width(160.dp).aspectRatio(6f), RoundedCornerShape(8.dp))
        }
        items(48, key = { it }) { ShimmerBox(Modifier.aspectRatio(1f)) }
    }
}

// ---------------------------------------------------------------------------
// Places
// ---------------------------------------------------------------------------

/** Flag emoji of an ISO 3166 country code ("IT" -> the Italian flag). */
fun flagOf(code: String): String {
    if (code.length != 2 || !code.all { it.isLetter() }) return ""
    return code.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
}

@Composable
private fun PlacesView(nav: AppNavigator) {
    val graph = LocalContext.current.graph
    val vm: LoadViewModel<PlacesResponse> = viewModel(key = "places") { LoadViewModel { apiCall { graph.api().photoPlaces() } } }
    LaunchedEffect(Unit) { vm.ensure() }
    val data = vm.data
    RefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
        when {
            data == null && vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.refresh() })
            data == null -> CloudLoading()
            data.countries.isEmpty() -> EmptyState(
                icon = Icons.Outlined.Place,
                title = stringResource(R.string.places_empty),
                text = stringResource(R.string.places_empty_hint),
            )
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                data.countries.forEachIndexed { ci, country ->
                    item(key = "c-$ci-${country.code}", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { nav.navigate(AutoAlbumRoute(country.albumKey, country.name)) }
                                .padding(top = 16.dp, bottom = 4.dp, start = 4.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(flagOf(country.code), style = MaterialTheme.typography.headlineSmall)
                            Text(
                                country.name,
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.padding(start = 12.dp).weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                pluralStringResource(R.plurals.photos_count, country.count, country.count),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    itemsIndexed(country.cities, key = { i, city -> "p-$ci-$i-${city.id}" }) { _, city ->
                        CoverCard(
                            title = city.name,
                            subtitle = listOfNotNull(city.region, pluralStringResource(R.plurals.photos_count, city.count, city.count)).joinToString(" • "),
                            cover = city.cover,
                            onClick = { nav.navigate(AutoAlbumRoute(city.albumKey, city.name)) },
                        )
                    }
                }
                item(key = "geonames", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(R.string.places_source),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
        }
    }
}

/** A square cover with rounded corners and its caption below. */
@Composable
fun CoverCard(title: String, subtitle: String?, cover: PhotoCover?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick)) {
        RemoteImage(
            path = cover?.thumbnailUrl,
            contentDescription = title,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp)),
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PhotoLibrary, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(40.dp))
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp).padding(bottom = 4.dp),
            )
        }
    }
}

/** A tall card with the title on the photo: memories and trips. */
@Composable
private fun StoryCard(album: AutoAlbum, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(28.dp)).clickable(onClick = onClick)) {
        RemoteImage(path = album.cover?.thumbnailUrl, contentDescription = album.title, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.tertiaryContainer))
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.72f)),
            ),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            Text(album.title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                pluralStringResource(R.plurals.photos_count, album.count, album.count),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = 0.85f),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Automatic albums
// ---------------------------------------------------------------------------

private val sectionOrder = listOf("memories", "trips", "events", "places", "years", "kinds", "cameras")

@Composable
private fun sectionLabel(section: String): String = stringResource(
    when (section) {
        "memories" -> R.string.auto_section_memories
        "trips" -> R.string.auto_section_trips
        "events" -> R.string.auto_section_events
        "places" -> R.string.auto_section_places
        "years" -> R.string.auto_section_years
        "kinds" -> R.string.auto_section_kinds
        "cameras" -> R.string.auto_section_cameras
        else -> R.string.photos_view_auto
    },
)

@Composable
private fun AutoAlbumsView(nav: AppNavigator) {
    val graph = LocalContext.current.graph
    val vm: LoadViewModel<List<AutoAlbum>> = viewModel(key = "auto-albums") {
        LoadViewModel { apiCall { graph.api().autoAlbums() }.albums }
    }
    LaunchedEffect(Unit) { vm.ensure() }
    val data = vm.data
    RefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
        when {
            data == null && vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.refresh() })
            data == null -> CloudLoading()
            data.isEmpty() -> EmptyState(
                icon = Icons.Outlined.AutoAwesome,
                title = stringResource(R.string.auto_empty),
                text = stringResource(R.string.auto_empty_hint),
            )
            else -> {
                val sections = data.groupBy { it.section }.toList()
                    .sortedBy { (s, _) -> sectionOrder.indexOf(s).let { if (it < 0) 99 else it } }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                    sections.forEach { (section, albums) ->
                        item(key = "s-$section") {
                            Text(
                                sectionLabel(section),
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp),
                            )
                        }
                        item(key = "r-$section") {
                            val story = section == "memories" || section == "trips" || section == "events"
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(albums, key = { i, album -> "$i-${album.key}" }) { _, album ->
                                    val open = { nav.navigate(AutoAlbumRoute(album.key, album.title)) }
                                    if (story) {
                                        StoryCard(album, onClick = open, modifier = Modifier.width(200.dp).aspectRatio(0.75f))
                                    } else {
                                        CoverCard(
                                            title = album.title,
                                            subtitle = pluralStringResource(R.plurals.photos_count, album.count, album.count),
                                            cover = album.cover,
                                            onClick = open,
                                            modifier = Modifier.width(140.dp),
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

// ---------------------------------------------------------------------------
// Albums
// ---------------------------------------------------------------------------

@Composable
private fun AlbumsView(nav: AppNavigator) {
    val graph = LocalContext.current.graph
    val vm: LoadViewModel<List<Album>> = viewModel(key = "albums") { LoadViewModel { apiCall { graph.api().albums() }.albums } }
    LaunchedEffect(Unit) { vm.ensure() }
    val data = vm.data
    RefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
        when {
            data == null && vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.refresh() })
            data == null -> CloudLoading()
            data.isEmpty() -> EmptyState(
                icon = Icons.Outlined.PhotoAlbum,
                title = stringResource(R.string.albums_empty),
                text = stringResource(R.string.albums_empty_hint),
            )
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(data, key = { it.id }) { album ->
                    CoverCard(
                        title = album.name,
                        subtitle = pluralStringResource(R.plurals.photos_count, album.count, album.count),
                        cover = album.cover,
                        onClick = { nav.navigate(AlbumRoute(album.id, album.name)) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}
