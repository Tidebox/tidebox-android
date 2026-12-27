package dev.tidebox.app.ui.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tidebox.app.ItemChange
import dev.tidebox.app.R
import dev.tidebox.app.core.Format
import dev.tidebox.app.core.Session
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.ui.browser.MenuEntry
import dev.tidebox.app.ui.browser.rememberItemActions
import dev.tidebox.app.ui.common.ErrorBox
import dev.tidebox.app.ui.common.LoadingBox
import dev.tidebox.app.ui.design.RemoteImage
import dev.tidebox.app.ui.design.rememberHaptics
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.DetailsRoute
import dev.tidebox.app.ui.nav.PlayerRoute
import dev.tidebox.app.ui.nav.sharedMedia
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full-screen photos and videos: swipe between the items of the folder or
 * gallery, pinch and double-tap zoom, drag down to close (the photo follows
 * the finger and flies back into its thumbnail), drag up or tap Info for
 * the details sheet. Opening and closing share the element with the grid.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageViewerScreen(nav: AppNavigator, fileId: String) {
    val graph = nav.graph
    val initial = remember(fileId) {
        graph.viewerItems.value.filter { it.isImage || it.isVideo }.distinctBy { it.id }.takeIf { list -> list.any { it.id == fileId } }
            ?: FileOpener.known[fileId]?.let { listOf(it) }
            ?: emptyList()
    }
    var items by remember(fileId) { mutableStateOf(initial) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    LaunchedEffect(fileId) {
        if (items.isEmpty()) {
            try {
                items = listOf(apiCall { graph.api().file(fileId) }.item)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                error = e
            }
        }
    }
    val session by graph.sessions.session.collectAsStateWithLifecycle()

    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val e = error
            if (e != null) ErrorBox(e, onRetry = null) else LoadingBox()
            IconButton(onClick = nav::back, modifier = Modifier.statusBarsPadding().padding(8.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = Color.White)
            }
        }
        return
    }

    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val actions = rememberItemActions(nav) {}
    var chrome by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    val start = items.indexOfFirst { it.id == fileId }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = start) { items.size }
    val current = items.getOrElse(pager.currentPage) { items.first() }
    LaunchedEffect(pager.currentPage) { zoomed = false }

    // Items that came from the map only have an id: fetch name, size and date.
    LaunchedEffect(current.id) {
        if (current.name.isEmpty()) {
            try {
                val full = apiCall { graph.api().file(current.id) }.item
                FileOpener.known[full.id] = full
                items = items.map { if (it.id == full.id) full.copy(thumbnailUrl = it.thumbnailUrl ?: full.thumbnailUrl) else it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // the photo still shows; the title stays empty
            }
        }
    }

    // Drag to dismiss: vertical offset of the photo and how far it went.
    val dismiss = remember { Animatable(0f) }
    var height by remember { mutableFloatStateOf(1f) }
    val dismissFraction = (abs(dismiss.value) / height).coerceIn(0f, 1f)
    val settle = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { height = it.height.toFloat().coerceAtLeast(1f) }
            .background(Color.Black.copy(alpha = (1f - dismissFraction * 2.2f).coerceIn(0f, 1f))),
    ) {
        HorizontalPager(
            state = pager,
            userScrollEnabled = !zoomed && dismiss.value == 0f,
            beyondViewportPageCount = 1,
            key = { items[it].id },
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, dismiss.value.roundToInt()) }
                .graphicsLayer {
                    val s = 1f - dismissFraction * 0.35f
                    scaleX = s
                    scaleY = s
                }
                .pointerInput(zoomed) {
                    if (zoomed) return@pointerInput
                    var passed = false
                    detectVerticalDragGestures(
                        onDragStart = { passed = false },
                        onDragEnd = {
                            val y = dismiss.value
                            when {
                                y > height * 0.14f -> {
                                    haptics.threshold()
                                    nav.back()
                                }
                                y < -height * 0.1f -> {
                                    showInfo = true
                                    scope.launch { dismiss.animateTo(0f, settle) }
                                }
                                else -> scope.launch { dismiss.animateTo(0f, settle) }
                            }
                        },
                        onDragCancel = { scope.launch { dismiss.animateTo(0f, settle) } },
                    ) { change, dy ->
                        change.consume()
                        val next = dismiss.value + dy
                        // Upwards it only moves a little: it is a "pull for info" gesture.
                        val clamped = if (next < 0) maxOf(next, -height * 0.18f) else next
                        if (!passed && abs(clamped) > height * 0.12f) {
                            passed = true
                            haptics.threshold()
                        }
                        scope.launch { dismiss.snapTo(clamped) }
                    }
                },
        ) { page ->
            val item = items[page]
            if (item.isVideo) {
                VideoPage(item, isCurrent = page == pager.currentPage, onTap = { chrome = !chrome }) {
                    FileOpener.known[item.id] = item
                    nav.navigate(PlayerRoute(item.id))
                }
            } else {
                ZoomableImage(
                    item = item,
                    session = session,
                    isCurrent = page == pager.currentPage,
                    onTap = { chrome = !chrome },
                    onZoomChanged = { z -> if (page == pager.currentPage) zoomed = z },
                )
            }
        }

        val chromeVisible = chrome && dismiss.value == 0f
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    // Strong and tall enough that the title and the back arrow
                    // stay readable on bright photos.
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.85f),
                            0.55f to Color.Black.copy(alpha = 0.55f),
                            1f to Color.Transparent,
                        ),
                    )
                    .statusBarsPadding()
                    .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = nav::back) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = Color.White)
                }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(
                        Format.dateTime(current.takenAt ?: current.modifiedAt).ifEmpty { current.name },
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val sub = listOfNotNull(
                        current.place?.city ?: current.place?.country,
                        if (items.size > 1) "${pager.currentPage + 1} / ${items.size}" else null,
                    ).joinToString(" • ")
                    if (sub.isNotEmpty()) {
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.45f to Color.Black.copy(alpha = 0.55f),
                            1f to Color.Black.copy(alpha = 0.85f),
                        ),
                    )
                    .navigationBarsPadding()
                    .padding(top = 48.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { nav.opener.share(current) }) {
                    Icon(Icons.Outlined.Share, stringResource(R.string.action_share), tint = Color.White)
                }
                // A photo another account shared: no star; delete from the folder's list
                // (it asks first, the item goes to the owner's trash).
                if (!current.isShared) {
                    IconButton(onClick = {
                        haptics.toggle(!current.isStarred)
                        actions.toggleStar(listOf(current))
                        items = items.map { if (it.id == current.id) it.copy(isStarred = !it.isStarred) else it }
                        graph.itemChanges.tryEmit(ItemChange.Starred(current.id, !current.isStarred))
                    }) {
                        Icon(
                            if (current.isStarred) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            stringResource(if (current.isStarred) R.string.action_unstar else R.string.action_star),
                            tint = Color.White,
                        )
                    }
                }
                IconButton(onClick = { showInfo = true }) {
                    Icon(Icons.Outlined.Info, stringResource(R.string.viewer_info), tint = Color.White)
                }
                if (!current.isShared) {
                    IconButton(onClick = {
                        haptics.confirm()
                        actions.trash(listOf(current))
                        graph.itemChanges.tryEmit(ItemChange.Trashed(setOf(current.id)))
                        val remaining = items.filter { it.id != current.id }
                        if (remaining.isEmpty()) nav.back() else items = remaining
                    }) {
                        Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete), tint = Color.White)
                    }
                }
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, stringResource(R.string.browser_more_actions), tint = Color.White)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        MenuEntry(R.string.viewer_open_with, Icons.AutoMirrored.Outlined.OpenInNew, { menu = false }) { nav.opener.openWith(current) }
                        MenuEntry(R.string.action_download, Icons.Outlined.Download, { menu = false }) { nav.opener.saveToDevice(current) }
                        MenuEntry(R.string.action_details, Icons.Outlined.Info, { menu = false }) { nav.navigate(DetailsRoute(current.id)) }
                    }
                }
            }
        }
    }

    if (showInfo) {
        PhotoInfoSheet(
            item = current,
            onDetails = {
                showInfo = false
                nav.navigate(DetailsRoute(current.id))
            },
            onDismiss = { showInfo = false },
        )
    }
    actions.Dialogs()
}

/** A video in the gallery: its poster and a big play button that opens the player. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VideoPage(item: FileItem, isCurrent: Boolean, onTap: () -> Unit, onPlay: () -> Unit) {
    Box(
        Modifier.fillMaxSize().pointerInput(item.id) { detectTapGestures(onTap = { onTap() }) },
        contentAlignment = Alignment.Center,
    ) {
        RemoteImage(
            path = item.previewUrl ?: item.thumbnailUrl,
            contentDescription = item.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().sharedMedia(item.id, enabled = isCurrent),
        ) {}
        Box(
            Modifier
                .size(88.dp)
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(MaterialTheme.colorScheme.primaryContainer)
                .clickable(onClick = onPlay),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                stringResource(R.string.viewer_play),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(44.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ZoomableImage(
    item: FileItem,
    session: Session?,
    isCurrent: Boolean,
    onTap: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    // Shape of the photo: from the metadata, else from the decoded image.
    var aspect by remember(item.id) {
        mutableStateOf(
            if ((item.width ?: 0) > 0 && (item.height ?: 0) > 0) item.width!!.toFloat() / item.height!! else null,
        )
    }
    var state by remember(item.id) { mutableStateOf(0) }

    LaunchedEffect(isCurrent) {
        if (!isCurrent) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    fun clamp(o: Offset, s: Float): Offset {
        val maxX = size.width * (s - 1f) / 2f
        val maxY = size.height * (s - 1f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    val transform = rememberTransformableState { zoomChange, panChange, _ ->
        val newScale = (scale * zoomChange).coerceIn(1f, 6f)
        scale = newScale
        offset = if (newScale <= 1f) Offset.Zero else clamp(offset + panChange, newScale)
        onZoomChanged(newScale > 1.01f)
    }

    val path = item.previewUrl ?: item.contentUrl ?: "/api/v1/files/${item.id}/content"
    val url = session?.absolute(path)
    val cacheKey = path + "#" + (item.etag ?: item.rev.toString())
    val request = remember(url, item.thumbnailUrl) {
        ImageRequest.Builder(context)
            .data(url)
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            // The grid's thumbnail shows at once while the large image loads.
            .placeholderMemoryCacheKey(item.thumbnailUrl)
            .build()
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { point ->
                        if (scale > 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                            onZoomChanged(false)
                        } else {
                            val target = 2.5f
                            val center = Offset(size.width / 2f, size.height / 2f)
                            scale = target
                            offset = clamp((center - point) * (target - 1f), target)
                            onZoomChanged(true)
                        }
                    },
                )
            }
            .transformable(state = transform, canPan = { scale > 1.01f }),
        contentAlignment = Alignment.Center,
    ) {
        val boxAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 1f
        val a = aspect
        val shape = if (a != null) Modifier.aspectRatio(a, matchHeightConstraintsFirst = a < boxAspect) else Modifier.fillMaxSize()
        AsyncImage(
            model = request,
            contentDescription = item.name,
            contentScale = if (a != null) ContentScale.Crop else ContentScale.Fit,
            onState = {
                state = when (it) {
                    is AsyncImagePainter.State.Success -> {
                        val s = it.painter.intrinsicSize
                        if (aspect == null && s.width > 0 && s.height > 0) aspect = s.width / s.height
                        1
                    }
                    is AsyncImagePainter.State.Error -> 2
                    else -> state
                }
            },
            modifier = shape
                .sharedMedia(item.id, enabled = isCurrent)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
        if (state == 0 && item.thumbnailUrl == null) LoadingIndicator(color = Color.White)
        if (state == 2) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.BrokenImage, null, tint = Color.White, modifier = Modifier.size(64.dp))
                Text(stringResource(R.string.viewer_image_error), color = Color.White)
            }
        }
    }
}
