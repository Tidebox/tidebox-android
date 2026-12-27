package dev.tidebox.app.ui.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.tidebox.app.R
import dev.tidebox.app.core.Format
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.api.PhotoExposure
import dev.tidebox.app.ui.design.FileName
import dev.tidebox.app.ui.design.RowIcon
import dev.tidebox.app.ui.design.formatDuration
import dev.tidebox.app.ui.photos.MiniMap
import java.util.Locale
import kotlin.math.roundToInt

/** "4.2 mm", "f/1.8", "1/125 s", "ISO 100", "Flash": the exposure as short chips. */
private fun exposureChips(e: PhotoExposure?, flash: String): List<String> {
    if (e == null) return emptyList()
    fun num(v: Double) = if (v == v.roundToInt().toDouble()) v.roundToInt().toString() else String.format(Locale.getDefault(), "%.1f", v)
    return listOfNotNull(
        e.aperture?.let { "f/${num(it)}" },
        e.exposureTime?.let { t -> if (t < 1.0 && t > 0) "1/${(1.0 / t).roundToInt()} s" else "${num(t)} s" },
        e.iso?.let { "ISO $it" },
        e.focalLengthMm?.let { "${num(it)} mm" },
        if (e.flash == true) flash else null,
    )
}

/** The details of a photo: when, with what, where (with a small map), and the file. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PhotoInfoSheet(item: FileItem, onDetails: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column {
                Text(
                    Format.dateTime(item.takenAt ?: item.modifiedAt),
                    style = MaterialTheme.typography.headlineSmall,
                )
                FileName(item.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            val cam = item.camera
            val camLine = listOfNotNull(cam?.make, cam?.model).joinToString(" ").ifBlank { null }
            val chips = exposureChips(item.exposure, stringResource(R.string.viewer_flash))
            if (camLine != null || chips.isNotEmpty()) {
                InfoRow(Icons.Outlined.CameraAlt, camLine ?: stringResource(R.string.viewer_camera), cam?.lens) {
                    if (chips.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            chips.forEach { SuggestionChip(onClick = {}, label = { Text(it) }) }
                        }
                    }
                }
            }

            val w = item.width
            val h = item.height
            val dims = if (w != null && h != null && w > 0 && h > 0) {
                val mp = w.toLong() * h / 1_000_000.0
                listOf(
                    if (mp >= 0.95) stringResource(R.string.viewer_megapixels, String.format(locale, "%.0f", mp)) else null,
                    "$w × $h",
                ).filterNotNull().joinToString(" • ")
            } else null
            val fileLine = listOfNotNull(dims, Format.size(context, item.size).ifEmpty { null }, item.duration?.let { formatDuration(it) })
                .joinToString(" • ")
            if (fileLine.isNotEmpty()) InfoRow(Icons.Outlined.Image, fileLine, null)

            item.parentPath?.let { p ->
                InfoRow(Icons.Outlined.Folder, p.ifEmpty { stringResource(R.string.root_folder) }, null)
            }

            val place = item.place
            val gps = item.gps?.takeIf { it.isValid }
            val gpsLat = gps?.lat
            val gpsLng = gps?.lng
            if (place != null || gps != null) {
                val title = listOfNotNull(place?.city, place?.country).joinToString(", ").ifBlank { null }
                    ?: if (gpsLat != null && gpsLng != null) String.format(Locale.ROOT, "%.5f, %.5f", gpsLat, gpsLng) else ""
                InfoRow(Icons.Outlined.Place, title, place?.region)
                if (gpsLat != null && gpsLng != null) {
                    MiniMap(
                        lat = gpsLat,
                        lng = gpsLng,
                        modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(24.dp)),
                    )
                }
            }

            if (item.camera == null && item.exposure == null && item.gps == null && item.mediaKind == null) {
                Text(
                    stringResource(R.string.viewer_no_metadata),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            FilledTonalButton(onClick = onDetails, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.viewer_details_versions))
            }
        }
    }
}

@Composable
private fun InfoRow(icon: ImageVector, title: String, subtitle: String?, extra: (@Composable () -> Unit)? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        RowIcon(icon)
        Column(Modifier.weight(1f).padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            extra?.invoke()
        }
    }
}
