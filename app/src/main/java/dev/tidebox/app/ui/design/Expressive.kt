package dev.tidebox.app.ui.design

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import dev.tidebox.app.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

// ---------------------------------------------------------------------------
// Haptics
// ---------------------------------------------------------------------------

/** The haptic vocabulary of the app, so every screen uses the same feedback. */
@Stable
class Haptics(private val feedback: HapticFeedback) {
    /** A long press that starts something (selection, a drag). */
    fun longPress() = feedback.performHapticFeedback(HapticFeedbackType.LongPress)

    /** One more item selected or deselected, a column step of a pinch. */
    fun tick() = feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)

    /** A gesture crossed its threshold (pull-to-refresh, swipe to dismiss). */
    fun threshold() = feedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)

    /** A confirmed action, including destructive ones. */
    fun confirm() = feedback.performHapticFeedback(HapticFeedbackType.Confirm)

    fun reject() = feedback.performHapticFeedback(HapticFeedbackType.Reject)

    fun toggle(on: Boolean) = feedback.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
}

@Composable
fun rememberHaptics(): Haptics {
    val feedback = LocalHapticFeedback.current
    return remember(feedback) { Haptics(feedback) }
}

// ---------------------------------------------------------------------------
// Loading
// ---------------------------------------------------------------------------

/** The expressive morphing loading indicator, centred. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CloudLoading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        LoadingIndicator(Modifier.size(64.dp))
    }
}

/** A grey block with a soft light sweeping across it: placeholder of a thumbnail or a row. */
@Composable
fun ShimmerBox(modifier: Modifier = Modifier, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(0.dp)) {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest
    if (LocalReduceMotion.current) {
        Box(modifier.clip(shape).background(base))
        return
    }
    val transition = rememberInfiniteTransition(label = "shimmer")
    val x by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmer-x",
    )
    Canvas(modifier.clip(shape)) {
        drawRect(base)
        val w = size.width.coerceAtLeast(1f)
        drawRect(
            Brush.linearGradient(
                colors = listOf(Color.Transparent, highlight, Color.Transparent),
                start = Offset(w * x - w * 0.6f, 0f),
                end = Offset(w * x, size.height),
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Entrance animations
// ---------------------------------------------------------------------------

/**
 * Lets the items of a list animate in only for a short moment after the first
 * content arrived, so scrolling later does not replay the entrance.
 */
class EntranceGate {
    private var start = -1L
    fun arm() {
        if (start < 0) start = SystemClock.uptimeMillis()
    }
    val open: Boolean get() = start >= 0 && SystemClock.uptimeMillis() - start < 650
}

/**
 * Progress 0 to 1 of the staggered entrance of the item at [index]; read it
 * inside a graphicsLayer block (see [entranceLayer]).
 */
@Composable
fun entranceProgress(index: Int, gate: EntranceGate?): State<Float> {
    val reduce = LocalReduceMotion.current
    val animate = remember { gate?.open == true && !reduce }
    val progress = remember { Animatable(if (animate) 0f else 1f) }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    if (animate) {
        LaunchedEffect(Unit) {
            delay(index.coerceAtMost(14) * 28L)
            progress.animateTo(1f, spec)
        }
    }
    return progress.asState()
}

/** Fade, rise and grow driven by [entranceProgress]. */
fun Modifier.entranceLayer(progress: State<Float>, rise: Float = 48f): Modifier = graphicsLayer {
    val p = progress.value
    alpha = p.coerceIn(0f, 1f)
    translationY = (1f - p) * rise
    val s = 0.92f + 0.08f * p
    scaleX = s
    scaleY = s
}

// ---------------------------------------------------------------------------
// Empty and error states
// ---------------------------------------------------------------------------

/**
 * The illustration of empty states: a soft shape, with a small accent
 * shape, behind the icon of the section. It does not move.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MorphIllustration(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    diameter: Dp = 148.dp,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    content: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    accent: Color = illustrationAccent(),
) {
    // Still on purpose: no morphing, turning or
    // floating, the shapes are drawn once.
    val morph = remember { Morph(MaterialShapes.Cookie9Sided, MaterialShapes.Clover8Leaf) }
    val accentMorph = remember { Morph(MaterialShapes.Sunny, MaterialShapes.Cookie6Sided) }
    val path = remember { Path() }
    val accentPath = remember { Path() }
    Box(modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            // A small accent shape peeking out behind the main one.
            val a = size.width * 0.38f
            val accentTopLeft = Offset(size.width - a * 0.95f, size.height * 0.02f)
            accentMorph.toPath(1f, accentPath)
            translate(accentTopLeft.x, accentTopLeft.y) {
                scale(a, a, pivot = Offset.Zero) { drawPath(accentPath, accent) }
            }
            val m = size.width * 0.82f
            val topLeft = Offset((size.width - m) / 2, (size.height - m) / 2 + size.height * 0.04f)
            morph.toPath(0f, path)
            translate(topLeft.x, topLeft.y) {
                scale(m, m, pivot = Offset.Zero) { drawPath(path, container) }
            }
        }
        Icon(
            icon,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(diameter * 0.34f),
        )
    }
}

/**
 * The accent shape of [MorphIllustration]: the pale amber container in light
 * mode; in dark mode that container is a muddy brown, so the bright amber
 * (tertiary) softened a little is used instead.
 */
@Composable
private fun illustrationAccent(): Color {
    val scheme = MaterialTheme.colorScheme
    return if (scheme.surface.luminance() < 0.5f) scheme.tertiary.copy(alpha = 0.8f) else scheme.tertiaryContainer
}

/**
 * An empty (or error) screen: illustration, a short title, one line of help
 * and the action that fills the screen.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    error: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    // Scrollable when it has a bounded height (so pull-to-refresh works on an
    // empty list); inside a lazy list or a scrolling column it just wraps.
    BoxWithConstraints(modifier.fillMaxWidth()) {
    val bounded = constraints.hasBoundedHeight
    Column(
        (if (bounded) Modifier.fillMaxSize().verticalScroll(rememberScrollState()) else Modifier.fillMaxWidth())
            .padding(horizontal = 32.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MorphIllustration(
            icon = icon,
            container = if (error) scheme.errorContainer else scheme.primaryContainer,
            content = if (error) scheme.onErrorContainer else scheme.onPrimaryContainer,
            accent = if (error) scheme.surfaceContainerHighest else illustrationAccent(),
        )
        Spacer(Modifier.height(28.dp))
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp),
        )
        if (text != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 360.dp),
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(24.dp))
            Button(onClick = onAction, modifier = Modifier.heightIn(min = 52.dp)) { Text(actionLabel) }
        }
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onSecondary) { Text(secondaryLabel) }
        }
    }
    }
}

// ---------------------------------------------------------------------------
// Pull to refresh
// ---------------------------------------------------------------------------

/** Pull-to-refresh with the expressive indicator and a tick when the pull is far enough. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    val haptics = rememberHaptics()
    LaunchedEffect(state) {
        snapshotFlow { state.distanceFraction >= 1f }
            .distinctUntilChanged()
            .filter { it }
            .collect { haptics.threshold() }
    }
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        state = state,
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                state = state,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
        content = content,
    )
}

// ---------------------------------------------------------------------------
// Top bar
// ---------------------------------------------------------------------------

/** Scroll behaviour of the top bars: pinned, the bar stays on the surface colour. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberCollapsingBar(): TopAppBarScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

/**
 * The top bar of the screens: the title (and the subtitle under it) on the
 * same row as the navigation icon and the actions, so the content starts
 * right below the status bar instead of under an empty row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollapsingTopBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior,
    subtitle: String? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    // Keeps the height of a bar with a subtitle even when [subtitle] is null,
    // for screens whose subtitle comes and goes (no jump of the content).
    reserveSubtitle: Boolean = false,
) {
    TopAppBar(
        title = {
            Column {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        navigationIcon = navigationIcon,
        actions = actions,
        expandedHeight = if (subtitle != null || reserveSubtitle) 88.dp else 72.dp,
        scrollBehavior = scrollBehavior,
        // Same colour when scrolled: the rows under the bar (breadcrumbs,
        // sort, chips) stay on the surface, so the header stays one tone.
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surface,
        ),
    )
}

// ---------------------------------------------------------------------------
// Grouped lists (settings, "More")
// ---------------------------------------------------------------------------

/**
 * A group of rows on one rounded card; the rows are separated by thin gaps
 * of the page colour, so the group reads as one segmented block.
 */
@Composable
fun ListGroup(
    title: String?,
    modifier: Modifier = Modifier,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
            )
        }
        Column(
            Modifier.clip(RoundedCornerShape(24.dp)),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
        if (footer != null) {
            Text(
                footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            )
        }
    }
}

/** Leading icon of a grouped row: a tinted circle. */
@Composable
fun RowIcon(icon: ImageVector, container: Color = MaterialTheme.colorScheme.secondaryContainer, content: Color = MaterialTheme.colorScheme.onSecondaryContainer) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
    }
}

/** One row of a [ListGroup]. */
@Composable
fun GroupRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    subtitleMaxLines: Int = 3,
    subtitleOverflow: TextOverflow = TextOverflow.Ellipsis,
    enabled: Boolean = true,
    titleColor: Color = Color.Unspecified,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val clickable = if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier
    Row(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .then(clickable)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when {
            leading != null -> leading()
            icon != null -> RowIcon(icon)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = subtitleColor,
                    maxLines = subtitleMaxLines,
                    overflow = subtitleOverflow,
                )
            }
        }
        trailing?.invoke()
    }
}
