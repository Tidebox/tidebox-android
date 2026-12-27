package dev.tidebox.app

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dev.tidebox.app.core.Notifications
import okio.Path.Companion.toOkioPath

class TideboxApp : Application(), SingletonImageLoader.Factory {

    /** Created lazily: content providers run before [onCreate]. */
    val graph: AppGraph by lazy { AppGraph(this) }

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        dev.tidebox.app.ui.lock.AppLock.install(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                // Shares the authenticated client: thumbnails need the bearer token.
                add(OkHttpNetworkFetcherFactory(callFactory = { graph.apiProvider.okHttp }))
            }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("thumbnails").toOkioPath())
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
}

/** The app's dependency graph from any context. */
val Context.graph: AppGraph get() = (applicationContext as TideboxApp).graph
