package dev.tidebox.app.ui.design

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow

// Rows of the settings, on top of [GroupRow].

/** A name and its value. */
@Composable
fun InfoRow(title: String, value: String, icon: ImageVector? = null, oneLine: Boolean = false) {
    GroupRow(
        title = title,
        subtitle = value,
        icon = icon,
        subtitleMaxLines = if (oneLine) 1 else 6,
        subtitleOverflow = if (oneLine) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
    )
}

/** A switch with a check in its thumb; toggling gives a haptic tick. */
@Composable
fun CloudSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    Switch(
        checked = checked,
        onCheckedChange = {
            haptics.toggle(it)
            onChange(it)
        },
        thumbContent = if (checked) {
            { Icon(Icons.Filled.Check, null, Modifier.size(SwitchDefaults.IconSize)) }
        } else null,
    )
}

/** A setting that is on or off: the whole row toggles it. */
@Composable
fun SwitchRow(title: String, summary: String?, checked: Boolean, icon: ImageVector? = null, onChange: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    GroupRow(
        title = title,
        subtitle = summary,
        icon = icon,
        subtitleMaxLines = 6,
        trailing = { CloudSwitch(checked, onChange) },
        onClick = {
            haptics.toggle(!checked)
            onChange(!checked)
        },
    )
}
