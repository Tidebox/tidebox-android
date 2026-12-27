package dev.tidebox.app.ui.photos

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tidebox.app.BuildConfig
import dev.tidebox.app.R
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.graph
import dev.tidebox.app.ui.common.ErrorBox
import dev.tidebox.app.ui.design.CloudLoading
import dev.tidebox.app.ui.design.EmptyState
import dev.tidebox.app.ui.nav.AppNavigator
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Overlay
import java.io.File
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/** A geotagged photo or video of GET /photos/map. */
data class MapPoint(val id: String, val lat: Double, val lng: Double, val thumbVersion: String?, val video: Boolean) {
    // Web Mercator, 0..1 on both axes: clustering works on these.
    val mx: Double = (lng + 180.0) / 360.0
    val my: Double = run {
        val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
        (1.0 - ln(tan(r) + 1.0 / kotlin.math.cos(r)) / PI) / 2.0
    }

    val thumbnailPath: String get() = "/api/v1/files/$id/thumbnail" + (thumbVersion?.let { "?v=$it" } ?: "")

    /** A minimal item for the viewer (it fetches the rest by id). */
    fun toItem(): FileItem = FileItem(
        id = id,
        mimeType = if (video) "video/mp4" else "image/jpeg",
        thumbnailUrl = thumbnailPath,
        previewUrl = if (video) null else "/api/v1/files/$id/preview",
        contentUrl = "/api/v1/files/$id/content",
    )
}

/** Rows of an unexpected shape are skipped; ids are unique (they key the cluster grid). */
private fun parsePoints(rows: List<kotlinx.serialization.json.JsonArray>): List<MapPoint> = rows.mapNotNull { row ->
    runCatching {
        if (row.size < 3) return@runCatching null
        val id = row[0].jsonPrimitive.contentOrNull ?: return@runCatching null
        val lat = row[1].jsonPrimitive.doubleOrNull ?: return@runCatching null
        val lng = row[2].jsonPrimitive.doubleOrNull ?: return@runCatching null
        if (lat.isNaN() || lng.isNaN() || lat !in -90.0..90.0 || lng !in -180.0..180.0) return@runCatching null
        val v = row.getOrNull(3)?.jsonPrimitive?.contentOrNull?.takeIf { it != "null" }
        val video = (row.getOrNull(4)?.jsonPrimitive?.intOrNull ?: 0) == 1
        MapPoint(id, lat, lng, v, video)
    }.getOrNull()
}.distinctBy { it.id }

/** The map of every geotagged photo: clustered thumbnails on OpenStreetMap. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoMapView(nav: AppNavigator) {
    val graph = LocalContext.current.graph
    val vm: LoadViewModel<List<MapPoint>> = viewModel(key = "photo-map") {
        LoadViewModel { parsePoints(apiCall { graph.api().photoMap() }.points) }
    }
    LaunchedEffect(Unit) { vm.ensure() }
    var cluster by remember { mutableStateOf<List<MapPoint>?>(null) }
    val data = vm.data
    when {
        data == null && vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.refresh() })
        data == null -> CloudLoading()
        data.isEmpty() -> EmptyState(
            icon = Icons.Outlined.Map,
            title = stringResource(R.string.map_empty),
            text = stringResource(R.string.map_empty_hint),
        )
        else -> Box(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp).clip(RoundedCornerShape(28.dp))) {
            ClusterMap(
                points = data,
                onOpen = { p -> nav.opener.openMedia(p.toItem(), listOf(p.toItem())) },
                onCluster = { cluster = it },
            )
        }
    }
    cluster?.let { pts ->
        ModalBottomSheet(onDismissRequest = { cluster = null }) {
            Text(
                pluralStringResource(R.plurals.map_cluster_title, pts.size, pts.size),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            val items = remember(pts) { pts.take(300).map { it.toItem() } }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(96.dp),
                contentPadding = PaddingValues(8.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(items, key = { it.id }) { item ->
                    MediaCell(
                        item = item,
                        selected = false,
                        selectionMode = false,
                        onClick = {
                            cluster = null
                            nav.opener.openMedia(item, items)
                        },
                        modifier = Modifier.aspectRatio(1f),
                        // A sheet is another window: no shared transition from here.
                        shared = false,
                    )
                }
            }
        }
    }
}

/** Sets osmdroid up once: identifying user agent (OSM tile policy) and a cache inside the app. */
private fun configureOsmdroid(context: Context) {
    val c = Configuration.getInstance()
    c.userAgentValue = "Tidebox-Android/${BuildConfig.VERSION_NAME}"
    val base = File(context.cacheDir, "osmdroid")
    val tiles = File(base, "tiles")
    tiles.mkdirs()
    c.osmdroidBasePath = base
    c.osmdroidTileCache = tiles
}

private fun newMapView(context: Context, dark: Boolean): MapView {
    configureOsmdroid(context)
    return MapView(context).apply {
        setTileSource(TileSourceFactory.MAPNIK)
        setMultiTouchControls(true)
        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        isTilesScaledToDpi = true
        minZoomLevel = 2.0
        maxZoomLevel = 19.0
        isVerticalMapRepetitionEnabled = false
        setScrollableAreaLimitLatitude(MapView.getTileSystem().maxLatitude, MapView.getTileSystem().minLatitude, 0)
        if (dark) overlayManager.tilesOverlay.setColorFilter(nightTiles())
        overlays.add(osmCredit(context, dark))
    }
}

/**
 * "© OpenStreetMap contributors", which their licence asks for: away from the
 * rounded corner that would cut it, and light on the night tiles.
 */
private fun osmCredit(context: Context, dark: Boolean) = CopyrightOverlay(context).apply {
    val dp = context.resources.displayMetrics.density
    setOffset((16 * dp).toInt(), (8 * dp).toInt())
    setTextColor(if (dark) android.graphics.Color.WHITE else android.graphics.Color.BLACK)
}

/** Inverts the brightness of the tiles but keeps their hues (water stays blue), a bit dimmed. */
private fun nightTiles(): android.graphics.ColorMatrixColorFilter {
    val invert = android.graphics.ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    val hue180 = android.graphics.ColorMatrix(
        floatArrayOf(
            -0.574f, 1.430f, 0.144f, 0f, 0f,
            0.426f, 0.430f, 0.144f, 0f, 0f,
            0.426f, 1.430f, -0.856f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    val m = android.graphics.ColorMatrix()
    m.setConcat(hue180, invert)
    m.postConcat(android.graphics.ColorMatrix().apply { setScale(0.85f, 0.85f, 0.88f, 1f) })
    return android.graphics.ColorMatrixColorFilter(m)
}

@Composable
private fun ClusterMap(points: List<MapPoint>, onOpen: (MapPoint) -> Unit, onCluster: (List<MapPoint>) -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    val onOpenState = rememberUpdatedState(onOpen)
    val onClusterState = rememberUpdatedState(onCluster)
    val primary = scheme.primary.toArgb()
    val onPrimary = scheme.onPrimary.toArgb()
    val session = context.graph.sessions.current
    val overlay = remember {
        ClusterOverlay(
            context = context,
            urlOf = { path -> session?.absolute(path) },
            colorBadge = primary,
            colorOnBadge = onPrimary,
            onOpen = { onOpenState.value(it) },
            onCluster = { onClusterState.value(it) },
        )
    }
    val map = remember {
        newMapView(context, dark).also { view ->
            overlay.setPoints(points)
            view.overlays.add(overlay)
            view.addOnFirstLayoutListener { v, _, _, _, _ ->
                val box = boundsOf(points)
                if (box != null) (v as MapView).zoomToBoundingBox(box, false, (48 * context.resources.displayMetrics.density).toInt())
            }
        }
    }
    // A reload (retry, new photos) reaches the overlay without rebuilding the map.
    LaunchedEffect(points) {
        overlay.setPoints(points)
        map.invalidate()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { map.onResume() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { map.onPause() }
    AndroidView(
        factory = { map },
        modifier = Modifier.fillMaxSize(),
        onRelease = { it.onDetach() },
    )
}

private fun boundsOf(points: List<MapPoint>): BoundingBox? {
    if (points.isEmpty()) return null
    var n = -90.0
    var s = 90.0
    var e = -180.0
    var w = 180.0
    points.forEach {
        n = maxOf(n, it.lat); s = minOf(s, it.lat); e = maxOf(e, it.lng); w = minOf(w, it.lng)
    }
    // A single place: open a neighbourhood around it, not the maximum zoom.
    if (n - s < 0.01) { n += 0.01; s -= 0.01 }
    if (e - w < 0.01) { e += 0.01; w -= 0.01 }
    return BoundingBox(n.coerceAtMost(85.0), e.coerceAtMost(180.0), s.coerceAtLeast(-85.0), w.coerceAtLeast(-180.0))
}

private class Cluster(val points: List<MapPoint>) {
    val lat = points.sumOf { it.lat } / points.size
    val lng = points.sumOf { it.lng } / points.size
    val cover: MapPoint get() = points.first()
}

/**
 * Draws the photos as rounded thumbnails, merged into clusters with a count
 * when they are close on screen. Clusters are computed once per zoom level on
 * Web Mercator coordinates, so panning stays cheap even with many points.
 */
private class ClusterOverlay(
    private val context: Context,
    private val urlOf: (String) -> String?,
    colorBadge: Int,
    colorOnBadge: Int,
    private val onOpen: (MapPoint) -> Unit,
    private val onCluster: (List<MapPoint>) -> Unit,
) : Overlay() {
    private val density = context.resources.displayMetrics.density
    private val size = 52f * density
    private val corner = 14f * density
    private var points: List<MapPoint> = emptyList()
    private val byZoom = HashMap<Int, List<Cluster>>()
    // Thumbnails of the clusters on screen, bounded: a long session around the map must not pile up bitmaps.
    private val thumbs = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount

        // An evicted thumbnail is fetched again (from Coil's caches) when its cluster is drawn.
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            if (evicted) requested.remove(key)
        }
    }
    private val requested = HashSet<String>()
    private val drawn = ArrayList<Pair<RectF, Cluster>>()
    private var view: MapView? = null

    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorBadge }
    private val badge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorBadge }
    private val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorOnBadge
        textSize = 12f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val point = Point()
    private val src = Rect()
    private val dst = RectF()

    fun setPoints(list: List<MapPoint>) {
        points = list
        byZoom.clear()
    }

    private fun clustersFor(zoom: Int): List<Cluster> = byZoom.getOrPut(zoom) {
        // Cell of about 64 dp at this zoom level, in Mercator units.
        val cell = (64.0 * density) / (256.0 * density * (1 shl zoom.coerceIn(0, 22)))
        val buckets = LinkedHashMap<Long, MutableList<MapPoint>>()
        for (p in points) {
            val cx = floor(p.mx / cell).toLong()
            val cy = floor(p.my / cell).toLong()
            buckets.getOrPut((cx shl 32) xor (cy and 0xffffffffL)) { ArrayList() }.add(p)
        }
        buckets.values.map { Cluster(it) }
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        view = mapView
        val projection = mapView.projection
        val box = mapView.boundingBox
        val clusters = clustersFor(floor(mapView.zoomLevelDouble).toInt())
        drawn.clear()
        val half = size / 2
        for (c in clusters) {
            if (c.lat > box.latNorth + 1 || c.lat < box.latSouth - 1) continue
            projection.toPixels(GeoPoint(c.lat, c.lng), point)
            if (point.x < -size || point.y < -size || point.x > canvas.width + size || point.y > canvas.height + size) continue
            dst.set(point.x - half, point.y - half, point.x + half, point.y + half)
            val rect = RectF(dst)
            drawn += rect to c
            // White frame, then the thumbnail (or the colour while it loads).
            canvas.drawRoundRect(rect.left - 2 * density, rect.top - 2 * density, rect.right + 2 * density, rect.bottom + 2 * density, corner + 2 * density, corner + 2 * density, frame)
            val bmp = thumbs.get(c.cover.id)
            if (bmp != null) {
                val side = minOf(bmp.width, bmp.height)
                src.set((bmp.width - side) / 2, (bmp.height - side) / 2, (bmp.width + side) / 2, (bmp.height + side) / 2)
                canvas.save()
                val path = android.graphics.Path().apply { addRoundRect(rect, corner, corner, android.graphics.Path.Direction.CW) }
                canvas.clipPath(path)
                canvas.drawBitmap(bmp, src, rect, bitmapPaint)
                canvas.restore()
            } else {
                canvas.drawRoundRect(rect, corner, corner, fill)
                request(c.cover)
            }
            if (c.points.size > 1) {
                val label = if (c.points.size > 999) "999+" else c.points.size.toString()
                val r = 11f * density + (label.length - 1) * 3f * density
                val bx = rect.right - 2 * density
                val by = rect.top + 2 * density
                canvas.drawCircle(bx, by, r + 2 * density, frame)
                canvas.drawCircle(bx, by, r, badge)
                canvas.drawText(label, bx, by - (badgeText.descent() + badgeText.ascent()) / 2, badgeText)
            }
        }
    }

    private fun request(p: MapPoint) {
        if (!requested.add(p.id)) return
        val url = urlOf(p.thumbnailPath) ?: return
        val request = ImageRequest.Builder(context)
            .data(url)
            .memoryCacheKey(p.thumbnailPath)
            .diskCacheKey(p.thumbnailPath)
            .size(256)
            .allowHardware(false)
            .target(
                onSuccess = { image ->
                    thumbs.put(p.id, image.toBitmap())
                    view?.postInvalidate()
                },
                // Evicted or failed thumbnails can be asked for again.
                onError = { requested.remove(p.id) },
            )
            .build()
        SingletonImageLoader.get(context).enqueue(request)
    }

    override fun onDetach(mapView: MapView?) {
        thumbs.evictAll()
        requested.clear()
        view = null
        super.onDetach(mapView)
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val hit = drawn.lastOrNull { (rect, _) -> rect.contains(e.x, e.y) }?.second ?: return false
        if (hit.points.size == 1) {
            onOpen(hit.points.first())
            return true
        }
        val bounds = boundsOf(hit.points)
        val spread = bounds != null && (bounds.latNorth - bounds.latSouth > 0.0205 || bounds.lonEast - bounds.lonWest > 0.0205)
        if (spread && mapView.zoomLevelDouble < mapView.maxZoomLevel - 1) {
            mapView.zoomToBoundingBox(bounds, true, (64 * density).toInt())
        } else {
            onCluster(hit.points)
        }
        return true
    }
}

/** A small, still map with a dot on one place (photo details). */
@Composable
fun MiniMap(lat: Double, lng: Double, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    val color = scheme.primary.toArgb()
    // AndroidView calls its factory once: new coordinates need a new view.
    key(lat, lng) { MiniMapView(lat, lng, dark, color, modifier) }
}

@Composable
private fun MiniMapView(lat: Double, lng: Double, dark: Boolean, color: Int, modifier: Modifier) {
    val context = LocalContext.current
    val map = remember {
        newMapView(context, dark).apply {
            setMultiTouchControls(false)
            controller.setZoom(13.5)
            controller.setCenter(GeoPoint(lat, lng))
            overlays.add(DotOverlay(GeoPoint(lat, lng), color, context.resources.displayMetrics.density))
            // Still: the sheet keeps the gestures.
            setOnTouchListener { v, e ->
                if (e.action == MotionEvent.ACTION_UP) v.performClick()
                true
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { map.onResume() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { map.onPause() }
    AndroidView(factory = { map }, modifier = modifier, onRelease = { it.onDetach() })
}

private class DotOverlay(private val at: GeoPoint, color: Int, private val density: Float) : Overlay() {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = android.graphics.Color.WHITE }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val p = Point()

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        mapView.projection.toPixels(at, p)
        canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), 11f * density, ring)
        canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), 8f * density, dot)
    }
}
