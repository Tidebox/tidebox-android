package dev.tidebox.app.ui.design

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import dev.tidebox.app.graph

private const val LOADING = 0
private const val LOADED = 1
private const val FAILED = 2

/**
 * An authenticated server image (thumbnail or preview path of the API) with a
 * shimmer while it loads and [fallback] when there is none or it fails.
 * [cacheKey] defaults to the path, which carries the `v` version parameter.
 */
@Composable
fun RemoteImage(
    path: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cacheKey: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    fallback: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val session by context.graph.sessions.session.collectAsStateWithLifecycle()
    val s = session
    if (path == null || s == null) {
        Box(modifier) { fallback() }
        return
    }
    val url = s.absolute(path)
    val key = cacheKey ?: path
    val request = remember(url, key) {
        ImageRequest.Builder(context).data(url).memoryCacheKey(key).diskCacheKey(key).build()
    }
    var state by remember(url) { mutableIntStateOf(LOADING) }
    Box(modifier) {
        if (state == LOADING) ShimmerBox(Modifier.matchParentSize())
        if (state == FAILED) Box(Modifier.matchParentSize()) { fallback() }
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = Modifier.matchParentSize(),
            onState = {
                state = when (it) {
                    is AsyncImagePainter.State.Success -> LOADED
                    is AsyncImagePainter.State.Error -> FAILED
                    else -> if (state == LOADED) LOADED else LOADING
                }
            },
        )
    }
}
