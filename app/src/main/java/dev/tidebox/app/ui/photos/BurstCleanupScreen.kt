package dev.tidebox.app.ui.photos

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.BurstMode
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tidebox.app.AppGraph
import dev.tidebox.app.ItemChange
import dev.tidebox.app.R
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.AppJson
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.BurstGroupRaw
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.api.ShotExtras
import dev.tidebox.app.graph
import dev.tidebox.app.ui.common.ConfirmDialog
import dev.tidebox.app.ui.common.ErrorBox
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.design.CloudLoading
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.EmptyState
import dev.tidebox.app.ui.design.RemoteImage
import dev.tidebox.app.ui.design.rememberCollapsingBar
import dev.tidebox.app.ui.design.rememberHaptics
import dev.tidebox.app.ui.nav.AppNavigator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

// Burst cleanup (server capability "photo_cleanup", docs/mobile-api.md):
// one burst at a time, the server's best shot kept, the rest to the trash.

/** One shot of a burst: the photo item and what the server says about it. */
data class Shot(val item: FileItem, val extras: ShotExtras)

data class BurstGroup(
    val key: String,
    val suggested: String?,
    val reasons: List<String>,
    val shots: List<Shot>,
)

private fun BurstGroupRaw.decode(): BurstGroup = BurstGroup(
    key = key,
    suggested = suggested,
    reasons = reasons,
    shots = items.mapNotNull { obj ->
        try {
            Shot(AppJson.decodeFromJsonElement(FileItem.serializer(), obj), AppJson.decodeFromJsonElement(ShotExtras.serializer(), obj))
        } catch (e: Exception) {
            null
        }
    }.filter { it.item.id.isNotEmpty() },
)

private const val TIER = "bursts"

class BurstCleanupViewModel(private val graph: AppGraph) : ViewModel() {
    var groups by mutableStateOf<List<BurstGroup>>(emptyList())
        private set
    var index by mutableStateOf(0)
        private set
    var total by mutableStateOf(0)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var busy by mutableStateOf(false)
    private var cursor: String? = null
    private var started = false
    private var exhausted = false

    /** The shots kept in the burst on screen (by file id). */
    var keep by mutableStateOf<Set<String>>(emptySet())
    /** The shot shown large. */
    var focus by mutableStateOf<String?>(null)

    val current: BurstGroup? get() = groups.getOrNull(index)
    val done: Boolean get() = started && !loading && error == null && current == null && exhausted

    fun ensure() {
        if (!started) load(reset = true)
    }

    fun load(reset: Boolean = false) {
        if (loading) return
        started = true
        if (reset) {
            cursor = null
            exhausted = false
        }
        loading = true
        error = null
        viewModelScope.launch {
            try {
                val page = apiCall { graph.api().bursts(tier = TIER, limit = 20, cursor = cursor) }
                val fresh = page.groups.map { it.decode() }.filter { it.shots.size >= 2 }
                if (reset) {
                    groups = fresh
                    index = 0
                    total = page.total
                } else {
                    // Pages are not a snapshot: skip groups already seen.
                    val seen = groups.mapTo(HashSet()) { it.key }
                    groups = groups + fresh.filter { it.key !in seen }
                }
                cursor = page.nextCursor
                exhausted = page.nextCursor == null
                select()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
            } finally {
                loading = false
            }
            // A page with nothing new (groups already seen or too small): ask for the next one.
            if (error == null && current == null && !exhausted) load()
        }
    }

    private fun select() {
        val group = current
        if (group == null) {
            keep = emptySet()
            focus = null
            return
        }
        val best = group.suggested?.takeIf { id -> group.shots.any { it.item.id == id } } ?: group.shots.first().item.id
        keep = setOf(best)
        focus = best
    }

    /** Moves to the next burst, loading the next page when needed. */
    fun next() {
        index += 1
        if (current == null && !exhausted) {
            keep = emptySet()
            focus = null
            load()
        } else {
            select()
        }
    }

    /** Toggles [id] in the kept set; false when it was the last one kept. */
    fun toggle(id: String): Boolean {
        focus = id
        if (id in keep) {
            if (keep.size == 1) return false
            keep = keep - id
        } else {
            keep = keep + id
        }
        return true
    }

    fun dismissBody(ids: Collection<String>): JsonObject = buildJsonObject {
        put("tier", TIER)
        putJsonArray("ids") { ids.forEach { add(it) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BurstCleanupScreen(nav: AppNavigator) {
    val graph = LocalContext.current.graph
    val vm: BurstCleanupViewModel = viewModel(key = "burst-cleanup") { BurstCleanupViewModel(graph) }
    val haptics = rememberHaptics()
    var confirmShared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.ensure() }

    /** Keeps every shot: the burst is dismissed and not proposed again. */
    fun keepAll(group: BurstGroup) {
        vm.busy = true
        nav.scope.launch {
            try {
                apiCall { graph.api().dismissBurst(vm.dismissBody(group.shots.map { it.item.id })) }
                nav.showMessage(nav.string(R.string.bursts_kept))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // group_changed: the burst is not what it was any more; move on anyway.
                if ((e as? ApiException)?.code != "group_changed") nav.showError(e)
            } finally {
                vm.busy = false
            }
            vm.next()
        }
    }

    /** Trashes the shots not kept; several kept shots are dismissed as a group. */
    fun trashRest(group: BurstGroup) {
        val kept = group.shots.map { it.item.id }.filter { it in vm.keep }
        val rest = group.shots.map { it.item.id }.filter { it !in vm.keep }
        if (rest.isEmpty()) return keepAll(group)
        vm.busy = true
        nav.scope.launch {
            try {
                val api = graph.api()
                val trashed = apiCall { api.trash(buildJsonObject { putJsonArray("ids") { rest.forEach { add(it) } } }) }.trashed
                graph.itemChanges.tryEmit(ItemChange.Trashed(trashed.toSet()))
                var signature: String? = null
                if (kept.size >= 2) {
                    signature = try {
                        apiCall { api.dismissBurst(vm.dismissBody(kept)) }.signature.ifEmpty { null }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
                haptics.confirm()
                if (trashed.isNotEmpty()) {
                    nav.showMessage(
                        nav.context.resources.getQuantityString(R.plurals.browser_trashed, trashed.size, trashed.size),
                        nav.string(R.string.browser_undo),
                    ) {
                        nav.scope.launch {
                            try {
                                apiCall { api.restore(buildJsonObject { putJsonArray("ids") { trashed.forEach { add(it) } } }) }
                                if (signature != null) {
                                    apiCall {
                                        api.undismissBurst(buildJsonObject {
                                            put("tier", TIER)
                                            put("signature", signature)
                                        })
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                nav.showError(e)
                            }
                        }
                    }
                }
                vm.next()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nav.showError(e)
            } finally {
                vm.busy = false
            }
        }
    }

    val group = vm.current
    val bar = rememberCollapsingBar()
    Scaffold(
        topBar = {
            CollapsingTopBar(
                title = if (group != null && vm.total > 0) {
                    stringResource(R.string.bursts_title, (vm.index + 1).coerceAtMost(vm.total), vm.total)
                } else {
                    stringResource(R.string.bursts_title_short)
                },
                scrollBehavior = bar,
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) { Icon(Icons.Outlined.Close, stringResource(R.string.action_close)) }
                },
                actions = {
                    if (group != null) {
                        TextButton(onClick = { vm.next() }, enabled = !vm.busy) {
                            Text(stringResource(R.string.bursts_skip))
                        }
                    }
                },
            )
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            RequireFeature(Feature.PHOTO_CLEANUP) {
                when {
                    group == null && vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.load(reset = vm.groups.isEmpty()) })
                    vm.done -> EmptyState(
                        icon = Icons.Outlined.TaskAlt,
                        title = stringResource(R.string.bursts_done_title),
                        text = stringResource(R.string.bursts_done_text),
                        actionLabel = stringResource(R.string.action_close),
                        onAction = { nav.back() },
                    )
                    group == null -> CloudLoading()
                    else -> AnimatedContent(
                        targetState = group,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        contentKey = { it.key },
                        label = "burst",
                    ) { g ->
                        BurstReview(
                            group = g,
                            keep = vm.keep,
                            focus = vm.focus,
                            busy = vm.busy,
                            onTap = { id ->
                                if (vm.toggle(id)) haptics.toggle(id in vm.keep) else nav.showMessage(nav.string(R.string.bursts_keep_one))
                            },
                            onKeepAll = { keepAll(g) },
                            onTrash = {
                                val shared = g.shots.any { it.item.id !in vm.keep && it.extras.shared }
                                if (shared) confirmShared = true else trashRest(g)
                            },
                        )
                    }
                }
            }
        }
    }

    if (confirmShared) {
        val g = group
        ConfirmDialog(
            title = stringResource(R.string.bursts_shared_title),
            text = stringResource(R.string.bursts_shared_text),
            confirmLabel = (g?.shots?.count { it.item.id !in vm.keep } ?: 0).let { n -> pluralStringResource(R.plurals.bursts_trash, n, n) },
            destructive = true,
            onConfirm = {
                confirmShared = false
                if (g != null) trashRest(g)
            },
            onDismiss = { confirmShared = false },
        )
    }
}

@Composable
private fun BurstReview(
    group: BurstGroup,
    keep: Set<String>,
    focus: String?,
    busy: Boolean,
    onTap: (String) -> Unit,
    onKeepAll: () -> Unit,
    onTrash: () -> Unit,
) {
    val shown = group.shots.firstOrNull { it.item.id == focus } ?: group.shots.first()
    val trashCount = group.shots.count { it.item.id !in keep }
    Column(Modifier.fillMaxSize()) {
        // The shot in focus, large: the card takes the shape of the photo
        // (when the server knows its size) instead of a tall grey frame.
        val w = shown.item.width
        val h = shown.item.height
        val ratio = if (w != null && h != null && w > 0 && h > 0) w.toFloat() / h else null
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                (if (ratio != null) Modifier.aspectRatio(ratio) else Modifier.fillMaxSize())
                    .clip(RoundedCornerShape(28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                RemoteImage(
                    path = shown.item.previewUrl ?: shown.item.thumbnailUrl,
                    contentDescription = shown.item.name,
                    modifier = Modifier.fillMaxSize(),
                    cacheKey = shown.item.id + "-preview",
                    contentScale = ContentScale.Fit,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(48.dp))
                    }
                }
                Row(Modifier.align(Alignment.TopStart).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (shown.item.id == group.suggested) {
                        Badge(Icons.Filled.Star, stringResource(R.string.bursts_best), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
                    }
                    if (shown.extras.shared) {
                        Badge(Icons.Outlined.Link, stringResource(R.string.bursts_shared_badge), MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                }
            }
        }

        // Why the best shot is the best, and what is wrong with the one in focus.
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
            val reasons = group.reasons.mapNotNull { reasonLabel(it) }.map { stringResource(it) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.BurstMode, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                Text(
                    pluralStringResource(R.plurals.bursts_shots, group.shots.size, group.shots.size) +
                        if (reasons.isNotEmpty()) " · " + stringResource(R.string.bursts_kept_because, reasons.joinToString(", ")) else "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            val notes = shown.extras.notes.mapNotNull { noteLabel(it) }
            if (notes.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    notes.forEach { AssistChip(onClick = {}, label = { Text(stringResource(it)) }) }
                }
            }
        }

        // Every shot: tap to keep or let go.
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(group.shots, key = { it.item.id }) { shot ->
                ShotThumb(
                    shot = shot,
                    kept = shot.item.id in keep,
                    focused = shot.item.id == shown.item.id,
                    onClick = { onTap(shot.item.id) },
                )
            }
        }
        Text(
            stringResource(R.string.bursts_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )

        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(onClick = onKeepAll, enabled = !busy, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.bursts_keep_all))
            }
            Button(onClick = onTrash, enabled = !busy && trashCount > 0, modifier = Modifier.weight(1f)) {
                Text(pluralStringResource(R.plurals.bursts_trash, trashCount, trashCount))
            }
        }
    }
}

@Composable
private fun ShotThumb(shot: Shot, kept: Boolean, focused: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(84.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (focused) Modifier.border(3.dp, scheme.primary, RoundedCornerShape(16.dp)) else Modifier)
            .clickable(onClick = onClick),
    ) {
        RemoteImage(
            path = shot.item.thumbnailUrl,
            contentDescription = shot.item.name,
            modifier = Modifier.fillMaxSize().padding(if (focused) 3.dp else 0.dp).clip(RoundedCornerShape(13.dp)),
            cacheKey = shot.item.id,
        ) {
            Box(Modifier.fillMaxSize().background(scheme.surfaceContainerHigh))
        }
        if (!kept) {
            // Dimmed: this one goes to the trash.
            Box(Modifier.fillMaxSize().background(scheme.scrim.copy(alpha = 0.45f)))
        }
        if (kept) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp).background(scheme.surface, CircleShape),
            )
        }
    }
}

@Composable
private fun Badge(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, container: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color) {
    Surface(shape = RoundedCornerShape(50), color = container, contentColor = content) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(6.dp))
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun reasonLabel(code: String): Int? = when (code) {
    "shared" -> R.string.burst_reason_shared
    "starred" -> R.string.burst_reason_starred
    "resolution" -> R.string.burst_reason_resolution
    "original" -> R.string.burst_reason_original
    "sharpest" -> R.string.burst_reason_sharpest
    "exposure" -> R.string.burst_reason_exposure
    "best_quality" -> R.string.burst_reason_best_quality
    "camera" -> R.string.burst_reason_camera
    "location" -> R.string.burst_reason_location
    "quality" -> R.string.burst_reason_quality
    "oldest" -> R.string.burst_reason_oldest
    else -> null
}

private fun noteLabel(code: String): Int? = when (code) {
    "blurry" -> R.string.burst_note_blurry
    "less_sharp" -> R.string.burst_note_less_sharp
    "dark" -> R.string.burst_note_dark
    "bright" -> R.string.burst_note_bright
    "lower_resolution" -> R.string.burst_note_lower_resolution
    "recompressed" -> R.string.burst_note_recompressed
    "messaging" -> R.string.burst_note_messaging
    "copy_name" -> R.string.burst_note_copy_name
    "no_location" -> R.string.burst_note_no_location
    else -> null
}
