package dev.tidebox.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tidebox.app.core.UriSafety
import dev.tidebox.app.ui.AppRoot
import dev.tidebox.app.ui.theme.TideboxTheme
import dev.tidebox.app.ui.theme.isDarkTheme

/**
 * The single activity. A [FragmentActivity] because the biometric prompt of the
 * app lock needs one. Deep links and shares are handed to the UI through
 * [AppGraph.pendingLink] / [AppGraph.pendingShare].
 */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val mode by graph.theme.mode.collectAsStateWithLifecycle()
            val dark = isDarkTheme(mode)
            // The bar icons follow the app's theme, which can differ from the phone's.
            // Transparent scrims: on API 29+ "auto" styles let the system keep the contrast.
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            TideboxTheme(dark) {
                AppRoot(graph)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null || graph.updates.handleIntent(this, intent)) return
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { graph.pendingLink.value = it }
            Intent.ACTION_SEND -> {
                val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                if (uri != null) graph.pendingShare.value = UriSafety.filterForeign(this, listOf(uri))
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: intent.clipData?.let { clip -> (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } }
                if (!uris.isNullOrEmpty()) graph.pendingShare.value = UriSafety.filterForeign(this, uris.toList())
            }
        }
    }
}
