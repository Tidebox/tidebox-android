package dev.tidebox.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tidebox.app.R
import dev.tidebox.app.ui.design.CloudLoading
import dev.tidebox.app.ui.design.EmptyState
import dev.tidebox.app.ui.design.RemoteImage
import dev.tidebox.app.ui.design.TypeTile
import dev.tidebox.app.ui.design.rememberHaptics
import dev.tidebox.app.ui.design.typeIcon
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Shape
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.graph
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest

/** Icon for a file or folder by its type. */
fun fileIcon(item: FileItem): ImageVector = item.typeIcon()

/**
 * Thumbnail of an item (authenticated, cached for good thanks to the `v`
 * parameter of `thumbnail_url`), or its family-tinted type tile. While the
 * image loads a shimmer stands in for it.
 */
@Composable
fun FileThumb(
    item: FileItem,
    size: Dp,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
    shape: Shape = RoundedCornerShape(10.dp),
    contentScale: ContentScale = ContentScale.Crop,
) {
    val boxModifier = (if (fill) modifier else modifier.size(size)).clip(shape)
    val iconSize = if (fill) 44.dp else size * 0.55f
    RemoteImage(
        path = item.thumbnailUrl,
        contentDescription = item.name,
        modifier = boxModifier,
        contentScale = contentScale,
    ) { TypeTile(item, Modifier.fillMaxSize(), iconSize = iconSize) }
}

/** The back button of a top bar ([onBack] null: none, as on the tabs). */
@Composable
fun NavIcon(onBack: (() -> Unit)?) {
    if (onBack != null) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    CloudLoading(modifier)
}

@Composable
fun MessageBox(
    icon: ImageVector,
    title: String,
    text: String? = null,
    modifier: Modifier = Modifier,
    error: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    if (action == null) {
        EmptyState(icon = icon, title = title, text = text, modifier = modifier, error = error)
        return
    }
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        EmptyState(icon = icon, title = title, text = text, modifier = Modifier.weight(1f, fill = false), error = error)
        action()
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
fun ErrorBox(error: Throwable, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val offline = error is java.io.IOException
    EmptyState(
        icon = if (offline) Icons.Outlined.CloudOff else Icons.Outlined.ErrorOutline,
        title = stringResource(if (offline) R.string.error_offline_title else R.string.error_title),
        text = error.userMessage(context),
        modifier = modifier,
        actionLabel = onRetry?.let { stringResource(R.string.action_retry) },
        onAction = onRetry,
        error = !offline,
    )
}

/** An empty list: illustration, title, optional help and the action that fills it. */
@Composable
fun EmptyBox(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    EmptyState(icon = icon, title = text, text = hint, modifier = modifier, actionLabel = actionLabel, onAction = onAction)
}

/** Shown instead of a screen whose feature the server does not offer (yet). */
@Composable
fun ServerTooOldBox(modifier: Modifier = Modifier) {
    EmptyState(
        icon = Icons.Outlined.Update,
        title = stringResource(R.string.server_too_old_title),
        text = stringResource(R.string.server_too_old_text),
        modifier = modifier,
    )
}

/**
 * Runs [content] only when the paired server offers [feature]; shows the
 * "server too old" state otherwise (after the capabilities were loaded).
 */
@Composable
fun RequireFeature(feature: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val state by context.graph.server.state.collectAsStateWithLifecycle()
    when {
        state.has(feature) -> content()
        !state.loaded -> LoadingBox(modifier)
        else -> ServerTooOldBox(modifier)
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String?,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    val haptics = rememberHaptics()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = text?.let { { Text(it) } },
        confirmButton = {
            TextButton(onClick = {
                if (destructive) haptics.confirm()
                onDismiss()
                onConfirm()
            }) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** A one-field dialog (new folder, rename). The extension is not selected on rename. */
@Composable
fun TextInputDialog(
    title: String,
    label: String,
    initial: String = "",
    confirmLabel: String,
    selectBaseName: Boolean = false,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val end = if (selectBaseName && initial.lastIndexOf('.') > 0) initial.lastIndexOf('.') else initial.length
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, end))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val valid = value.text.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = {
                    if (valid) { onDismiss(); onConfirm(value.text.trim()) }
                }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onDismiss(); onConfirm(value.text.trim()) }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** A blocking progress dialog (downloads before opening, long operations). */
@Composable
fun ProgressDialog(title: String, progress: Float?, onCancel: (() -> Unit)?) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(title) },
        text = {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                if (progress == null) CircularProgressIndicator()
                else androidx.compose.material3.LinearProgressIndicator(progress = { progress })
            }
        },
        confirmButton = {},
        dismissButton = onCancel?.let { { TextButton(onClick = it) { Text(stringResource(R.string.action_cancel)) } } },
    )
}
