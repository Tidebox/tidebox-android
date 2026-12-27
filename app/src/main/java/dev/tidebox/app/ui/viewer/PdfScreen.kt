package dev.tidebox.app.ui.viewer

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.tidebox.app.R
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.ui.common.ErrorBox
import dev.tidebox.app.ui.common.MessageBox
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.rememberCollapsingBar
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.DetailsRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** An open PDF: [PdfRenderer] allows one page at a time, so every access goes through [mutex]. */
private class PdfDoc(file: File) {
    private val pfd: ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer: PdfRenderer = try {
        PdfRenderer(pfd)
    } catch (e: Exception) {
        pfd.close()
        throw e
    }
    private val mutex = Mutex()
    private var closed = false
    val pageCount: Int = renderer.pageCount

    /** Width / height of each page, read once. */
    val ratios: FloatArray = FloatArray(pageCount) { i ->
        renderer.openPage(i).use { p -> if (p.height > 0) p.width.toFloat() / p.height else 0.707f }
    }

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun render(index: Int, widthPx: Int): Bitmap? {
        val key = "$index@$widthPx"
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                if (closed) return@withLock null
                cache.get(key)?.let { return@withLock it }
                renderer.openPage(index).use { page ->
                    var w = widthPx.coerceIn(1, MAX_WIDTH)
                    val aspect = page.height.toDouble() / page.width.coerceAtLeast(1)
                    // Cap the bitmap at MAX_PIXELS (~32 MB): tall pages get a narrower render.
                    if (w * w * aspect > MAX_PIXELS) w = kotlin.math.sqrt(MAX_PIXELS / aspect).toInt().coerceAtLeast(1)
                    val h = (w * aspect).toInt().coerceIn(1, MAX_PIXELS / w)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    cache.put(key, bmp)
                    bmp
                }
            }
        }
    }

    suspend fun close() {
        mutex.withLock {
            if (closed) return
            closed = true
            cache.evictAll()
            runCatching { renderer.close() }
            runCatching { pfd.close() }
        }
    }

    companion object {
        const val MAX_WIDTH = 2400
        const val MAX_PIXELS = 8_000_000
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfScreen(nav: AppNavigator, fileId: String) {
    val graph = nav.graph
    var item by remember(fileId) { mutableStateOf<FileItem?>(FileOpener.known[fileId]) }
    var doc by remember { mutableStateOf<PdfDoc?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var cannotRender by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(fileId, attempt) {
        error = null
        try {
            val it = item ?: apiCall { graph.api().file(fileId) }.item.also { fetched ->
                FileOpener.known[fetched.id] = fetched
                item = fetched
            }
            val file = graph.downloader.localCopy(it) { done, total ->
                progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
            }
            doc = try {
                withContext(Dispatchers.IO) { PdfDoc(file) }
            } catch (e: Exception) {
                // Password-protected or damaged: let another app try.
                cannotRender = true
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
        }
    }
    DisposableEffect(doc) {
        val d = doc
        onDispose { if (d != null) graph.appScope.launch { d.close() } }
    }

    val listState = rememberLazyListState()
    // The page that fills most of the screen, not just the first one peeking at the top.
    val page by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val top = info.viewportStartOffset
            val bottom = info.viewportEndOffset
            val most = info.visibleItemsInfo.maxByOrNull { minOf(it.offset + it.size, bottom) - maxOf(it.offset, top) }
            (most?.index ?: listState.firstVisibleItemIndex) + 1
        }
    }
    val current = item
    val bar = rememberCollapsingBar()

    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            CollapsingTopBar(
                title = current?.name ?: "",
                scrollBehavior = bar,
                subtitle = doc?.let { d -> stringResource(R.string.viewer_page_of, page, d.pageCount) },
                reserveSubtitle = true,
                navigationIcon = {
                    IconButton(onClick = nav::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
                },
                actions = {
                    if (current != null) {
                        IconButton(onClick = { nav.opener.openWith(current) }) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.viewer_open_with))
                        }
                        IconButton(onClick = { nav.opener.saveToDevice(current) }) {
                            Icon(Icons.Outlined.Download, stringResource(R.string.action_download))
                        }
                        IconButton(onClick = { nav.navigate(DetailsRoute(current.id)) }) {
                            Icon(Icons.Outlined.Info, stringResource(R.string.action_details))
                        }
                    }
                },
            )
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            val d = doc
            val e = error
            when {
                e != null -> ErrorBox(e, onRetry = { attempt++ })
                cannotRender -> MessageBox(
                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                    title = stringResource(R.string.viewer_pdf_unreadable),
                    action = if (current != null) {
                        { Button(onClick = { nav.opener.openWith(current) }) { Text(stringResource(R.string.viewer_open_with)) } }
                    } else null,
                )
                d == null -> Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val p = progress
                    if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    else CircularProgressIndicator()
                }
                else -> PdfPages(d, listState)
            }
        }
    }
}

@Composable
private fun PdfPages(doc: PdfDoc, listState: androidx.compose.foundation.lazy.LazyListState) {
    var zoom by remember { mutableFloatStateOf(1f) }
    val hScroll = rememberScrollState()
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .pointerInput(Unit) {
                // Two-finger pinch only; one finger keeps scrolling the pages.
                awaitEachGesture {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.count { it.pressed }
                        if (pressed == 0) break
                        if (pressed >= 2) {
                            val z = event.calculateZoom()
                            if (z != 1f) zoom = (zoom * z).coerceIn(1f, 4f)
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            },
    ) {
        val viewport = maxWidth
        val density = LocalDensity.current
        val columnWidth = viewport * zoom
        // Re-render at a coarse resolution step, not on every pinch frame.
        val step = when {
            zoom < 1.5f -> 1f
            zoom < 2.5f -> 2f
            else -> 3f
        }
        val renderWidthPx = with(density) { (viewport * step).roundToPx() }.coerceAtMost(PdfDoc.MAX_WIDTH)
        Box(Modifier.fillMaxSize().horizontalScroll(hScroll)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.width(columnWidth).fillMaxHeight(),
                // Pages as sheets: a margin around them and a gap between them.
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(doc.pageCount) { index ->
                    val bitmap by produceState<Bitmap?>(null, index, renderWidthPx) {
                        value = doc.render(index, renderWidthPx)
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(doc.ratios[index].coerceIn(0.1f, 10f))
                            .shadow(2.dp, RoundedCornerShape(6.dp))
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        val b = bitmap
                        if (b != null) {
                            Image(
                                bitmap = b.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        }
    }
}
