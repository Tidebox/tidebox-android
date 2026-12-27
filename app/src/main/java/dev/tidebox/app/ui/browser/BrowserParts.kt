package dev.tidebox.app.ui.browser

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.tidebox.app.R

/** The sort orders of the API (`sort` of children and search). */
val SortOrders = listOf("name", "newest", "oldest", "largest")

@Composable
fun sortLabel(sort: String): String = stringResource(
    when (sort) {
        "newest" -> R.string.browser_sort_newest
        "oldest" -> R.string.browser_sort_oldest
        "largest" -> R.string.browser_sort_largest
        else -> R.string.browser_sort_name
    },
)

/** A "sort" icon button with its menu. */
@Composable
fun SortMenuButton(current: String, orders: List<String> = SortOrders, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Filled.Sort, stringResource(R.string.action_sort)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            orders.forEach { s ->
                DropdownMenuItem(
                    text = { Text(sortLabel(s)) },
                    trailingIcon = if (s == current) {
                        { Icon(Icons.Filled.Check, null) }
                    } else null,
                    onClick = {
                        open = false
                        onSelect(s)
                    },
                )
            }
        }
    }
}

/** A "more" icon button opening a menu. */
@Composable
fun OverflowButton(content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.browser_more_actions)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            content { open = false }
        }
    }
}
