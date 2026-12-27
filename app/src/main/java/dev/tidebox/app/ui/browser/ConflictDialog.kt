package dev.tidebox.app.ui.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tidebox.app.R
import dev.tidebox.app.core.Format
import dev.tidebox.app.data.api.MoveConflict

/** The policies that make sense for one clash (folder on folder, file on file, mixed). */
private fun optionsFor(c: MoveConflict): List<String> {
    val existingType = c.existing?.type ?: c.type
    return when {
        c.type == "folder" && existingType == "folder" -> listOf("keep_both", "merge", "skip")
        c.type == "file" && existingType == "file" -> listOf("keep_both", "replace", "skip")
        else -> listOf("keep_both", "skip")
    }
}

@Composable
private fun policyLabel(policy: String): String = stringResource(
    when (policy) {
        "replace" -> R.string.browser_conflict_replace
        "merge" -> R.string.browser_conflict_merge
        "skip" -> R.string.browser_conflict_skip
        else -> R.string.browser_conflict_keep_both
    },
)

/**
 * The name clashes of a move or copy: per item (or for all) keep both,
 * replace (file on file), merge (folder on folder) or skip.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConflictDialog(
    pending: PendingTransfer,
    onConfirm: (resolutions: Map<String, String>, onFileConflict: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val conflicts = pending.conflicts
    val choices = remember(pending) { mutableStateMapOf<String, String>().apply { conflicts.forEach { put(it.id, "keep_both") } } }
    var applyAll by remember { mutableStateOf(conflicts.size > 1) }
    var allPolicy by remember { mutableStateOf("keep_both") }
    var fileInMerge by remember { mutableStateOf("keep_both") }
    val anyFolderMerge = conflicts.any { c ->
        val p = if (applyAll) allPolicy else choices[c.id]
        p == "merge" && c.type == "folder" && (c.existing?.type ?: "folder") == "folder"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.browser_conflict_title, conflicts.size, conflicts.size)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (pending.copy) R.string.browser_conflict_text_copy else R.string.browser_conflict_text_move))
                if (conflicts.size > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = applyAll, onCheckedChange = { applyAll = it })
                        Text(stringResource(R.string.browser_conflict_apply_all))
                    }
                }
                if (applyAll) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("keep_both", "replace", "merge", "skip").forEach { p ->
                            FilterChip(selected = allPolicy == p, onClick = { allPolicy = p }, label = { Text(policyLabel(p)) })
                        }
                    }
                    Text(
                        stringResource(R.string.browser_conflict_all_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(conflicts, key = { it.id }) { c ->
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Text(c.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                            val existing = c.existing
                            val yours = listOf(Format.size(context, c.size), Format.dateTime(c.modifiedAt)).filter { it.isNotEmpty() }.joinToString(" · ")
                            val theirs = listOf(Format.size(context, existing?.size), Format.dateTime(existing?.modifiedAt)).filter { it.isNotEmpty() }.joinToString(" · ")
                            if (yours.isNotEmpty()) {
                                Text(stringResource(R.string.browser_conflict_this, yours), style = MaterialTheme.typography.bodySmall)
                            }
                            if (theirs.isNotEmpty()) {
                                Text(stringResource(R.string.browser_conflict_existing, theirs), style = MaterialTheme.typography.bodySmall)
                            }
                            if (!applyAll) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    optionsFor(c).forEach { p ->
                                        FilterChip(
                                            selected = choices[c.id] == p,
                                            onClick = { choices[c.id] = p },
                                            label = { Text(policyLabel(p)) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (anyFolderMerge) {
                    HorizontalDivider()
                    Text(stringResource(R.string.browser_conflict_files_in_merge), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("keep_both", "replace", "skip").forEach { p ->
                            FilterChip(selected = fileInMerge == p, onClick = { fileInMerge = p }, label = { Text(policyLabel(p)) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val resolutions = conflicts.associate { c ->
                    val chosen = if (applyAll) allPolicy else choices[c.id] ?: "keep_both"
                    // A policy that does not fit the pair means keep_both on the server; send what fits.
                    c.id to (if (chosen in optionsFor(c)) chosen else "keep_both")
                }
                onConfirm(resolutions, fileInMerge)
            }) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
