package dev.tidebox.app.ui.nav

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.tidebox.app.ui.theme.LocalReduceMotion

/** The [SharedTransitionScope] around the navigation host (null outside it). */
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/** The animated scope of the navigation destination being composed. */
val LocalNavAnimatedScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Whether the image viewer takes part in the current navigation (it is being
 * opened, shown or closed). Thumbnails share their element only then, so a
 * photo shown on two other screens (Files and Photos tabs, an album and the
 * gallery) does not fly from one to the other when switching between them.
 */
@Stable
class SharedMediaGate {
    var viewerInvolved by mutableStateOf(false)
}

val LocalSharedMediaGate = compositionLocalOf<SharedMediaGate?> { null }

/** Key of the shared element that links a thumbnail to the full-screen photo. */
fun mediaKey(fileId: String) = "media-$fileId"

/**
 * Marks a thumbnail or a full-screen image as the same element, so opening a
 * photo grows it from its place in the grid (and Back puts it back). Does
 * nothing outside the navigation host or with animations removed.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedMedia(fileId: String, enabled: Boolean = true): Modifier {
    val shared = LocalSharedTransitionScope.current
    val animated = LocalNavAnimatedScope.current
    if (!enabled || shared == null || animated == null || LocalReduceMotion.current) return this
    val gate = LocalSharedMediaGate.current
    val config = remember(gate) {
        object : SharedTransitionScope.SharedContentConfig {
            override val SharedTransitionScope.SharedContentState.isEnabled: Boolean
                get() = gate?.viewerInvolved ?: true
        }
    }
    return with(shared) {
        this@sharedMedia.sharedElement(
            sharedContentState = rememberSharedContentState(key = mediaKey(fileId), config = config),
            animatedVisibilityScope = animated,
        )
    }
}
