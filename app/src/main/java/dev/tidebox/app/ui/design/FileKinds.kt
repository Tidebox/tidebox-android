package dev.tidebox.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InstallDesktop
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tidebox.app.data.api.FileItem
import java.util.Locale

/** The families a file belongs to; each has an icon and a colour pair. */
enum class FileFamily {
    Folder, Image, Video, Audio, Pdf, Document, Sheet, Slides, Archive, App, Code, Other;

    val isMedia: Boolean get() = this == Image || this == Video
}

private val sheetExt = setOf("xls", "xlsx", "xlsm", "ods", "csv", "tsv", "numbers")
private val slideExt = setOf("ppt", "pptx", "odp", "key")
private val docExt = setOf("doc", "docx", "odt", "rtf", "pages", "txt", "md", "epub", "tex", "log")
private val archiveExt = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst", "iso", "cab")
private val androidExt = setOf("apk", "aab", "xapk", "apks")
private val appExt = setOf("apk", "aab", "xapk", "apks", "exe", "msi", "dmg", "pkg", "deb", "rpm", "appimage", "flatpak", "jar")
private val codeExt = setOf(
    "kt", "kts", "java", "py", "js", "mjs", "ts", "tsx", "jsx", "json", "xml", "html", "htm", "css", "scss", "c", "cc", "cpp",
    "h", "hpp", "rs", "go", "rb", "php", "sh", "bash", "fish", "yml", "yaml", "toml", "ini", "sql", "gradle", "swift", "dart",
    "lua", "vue", "svelte", "cs", "pl", "r", "ipynb", "conf", "env", "dockerfile",
)

fun FileItem.extension(): String {
    val dot = name.lastIndexOf('.')
    return if (dot in 1 until name.length - 1) name.substring(dot + 1).lowercase(Locale.ROOT) else ""
}

val FileItem.family: FileFamily
    get() {
        if (isFolder) return FileFamily.Folder
        val ext = extension()
        val m = mime
        return when {
            m.startsWith("image/") -> FileFamily.Image
            m.startsWith("video/") -> FileFamily.Video
            m.startsWith("audio/") -> FileFamily.Audio
            m == "application/pdf" || ext == "pdf" -> FileFamily.Pdf
            ext in sheetExt || m.contains("spreadsheet") || m.contains("excel") || m == "text/csv" -> FileFamily.Sheet
            ext in slideExt || m.contains("presentation") || m.contains("powerpoint") -> FileFamily.Slides
            ext in appExt || m == "application/vnd.android.package-archive" -> FileFamily.App
            ext in archiveExt || m.contains("zip") || m.contains("compressed") || m.contains("x-tar") || m.contains("x-7z") -> FileFamily.Archive
            ext in codeExt || m.contains("javascript") || m.contains("json") || m.contains("x-sh") || m.contains("x-python") -> FileFamily.Code
            ext in docExt || m.contains("word") || m.contains("opendocument.text") || m.startsWith("text/") -> FileFamily.Document
            else -> FileFamily.Other
        }
    }

fun FileFamily.icon(): ImageVector = when (this) {
    FileFamily.Folder -> Icons.Outlined.Folder
    FileFamily.Image -> Icons.Outlined.Image
    FileFamily.Video -> Icons.Outlined.VideoFile
    FileFamily.Audio -> Icons.Outlined.AudioFile
    FileFamily.Pdf -> Icons.Outlined.PictureAsPdf
    FileFamily.Document -> Icons.Outlined.Description
    FileFamily.Sheet -> Icons.Outlined.TableChart
    FileFamily.Slides -> Icons.Outlined.Slideshow
    FileFamily.Archive -> Icons.Outlined.Archive
    FileFamily.App -> Icons.Outlined.InstallDesktop
    FileFamily.Code -> Icons.Outlined.Code
    FileFamily.Other -> Icons.AutoMirrored.Outlined.InsertDriveFile
}

/**
 * Text files get the "snippet" glyph, Android packages the Android robot
 * (other installers the generic install glyph), the rest their family icon.
 */
fun FileItem.typeIcon(): ImageVector {
    if (isFolder) return family.icon()
    val f = family
    return when {
        mime.startsWith("text/") && f == FileFamily.Document -> Icons.AutoMirrored.Outlined.TextSnippet
        f == FileFamily.App && (extension() in androidExt || mime == "application/vnd.android.package-archive") -> Icons.Outlined.Android
        else -> f.icon()
    }
}

/** Container and content colour of a family, for badges and tinted placeholders. */
@Immutable
data class FamilyColors(val container: Color, val content: Color)

@Composable
fun FileFamily.colors(): FamilyColors {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    fun pair(light: Long, lightOn: Long, darkC: Long, darkOn: Long) =
        if (dark) FamilyColors(Color(darkC), Color(darkOn)) else FamilyColors(Color(light), Color(lightOn))
    return when (this) {
        FileFamily.Folder -> FamilyColors(scheme.secondaryContainer, scheme.onSecondaryContainer)
        FileFamily.Image -> FamilyColors(scheme.tertiaryContainer, scheme.onTertiaryContainer)
        FileFamily.Video -> pair(0xFFEBDDFF, 0xFF4F2B8A, 0xFF3D2A63, 0xFFD5BBFF)
        FileFamily.Audio -> pair(0xFFFFD8EC, 0xFF7D1D57, 0xFF5A1D42, 0xFFFFAFD8)
        FileFamily.Pdf -> pair(0xFFFFDAD6, 0xFF8C1D18, 0xFF5C1A17, 0xFFFFB4AB)
        FileFamily.Document -> pair(0xFFD8E2FF, 0xFF0B3A84, 0xFF233A6B, 0xFFB3C7FF)
        FileFamily.Sheet -> pair(0xFFC8EFC5, 0xFF0F5223, 0xFF1F4A28, 0xFFA6D9A4)
        FileFamily.Slides -> pair(0xFFFFDBC8, 0xFF7A3000, 0xFF5A2A0E, 0xFFFFB68D)
        FileFamily.Archive -> pair(0xFFF6E0B5, 0xFF5B4300, 0xFF4A3A12, 0xFFE9C46B)
        FileFamily.App -> pair(0xFFC2EFE4, 0xFF00513F, 0xFF16443A, 0xFF88D6C1)
        FileFamily.Code -> pair(0xFFDDE1F9, 0xFF2D3459, 0xFF2E3450, 0xFFC0C6E6)
        FileFamily.Other -> FamilyColors(scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
    }
}

/** The short label of a type badge: the extension (at most 4 letters) or the family. */
fun FileItem.badgeLabel(): String {
    val ext = extension()
    return when {
        ext.isNotEmpty() && ext.length <= 4 -> ext.uppercase(Locale.ROOT)
        family == FileFamily.Pdf -> "PDF"
        else -> ext.take(4).uppercase(Locale.ROOT)
    }
}

/** A small pill with the file type, coloured by family. */
@Composable
fun TypeBadge(item: FileItem, modifier: Modifier = Modifier) {
    val label = item.badgeLabel()
    if (label.isEmpty()) return
    val c = item.family.colors()
    Text(
        label,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 0.4.sp),
        color = c.content,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(c.container)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** "1:05", "12:40", "1:02:03". */
fun formatDuration(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}

/** On a video thumbnail: its length when known, otherwise a play glyph. */
@Composable
fun VideoChip(duration: Double?, modifier: Modifier = Modifier) {
    val scrim = Color.Black.copy(alpha = 0.55f)
    if (duration != null && duration > 0) {
        Row(
            modifier.clip(RoundedCornerShape(50)).background(scrim).padding(PaddingValues(start = 4.dp, end = 8.dp, top = 2.dp, bottom = 2.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(14.dp))
            Text(formatDuration(duration), color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
    } else {
        Box(modifier.size(28.dp).clip(CircleShape).background(scrim), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * A file name on one line that keeps the extension visible: the base name is
 * shortened at its end ("Relazione trimestra….pdf").
 */
@Composable
fun FileName(
    name: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = Color.Unspecified,
) {
    val dot = name.lastIndexOf('.')
    if (dot <= 0 || name.length - dot > 8) {
        Text(name, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
        return
    }
    Row(modifier) {
        Text(
            name.substring(0, dot),
            style = style,
            color = color,
            maxLines = 1,
            // No wrapping at spaces: the name is cut right before the extension.
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(name.substring(dot), style = style, color = color, maxLines = 1, softWrap = false)
    }
}

/** A family-tinted square with the big type icon: files without a preview. */
@Composable
fun TypeTile(item: FileItem, modifier: Modifier = Modifier, iconSize: Dp = 40.dp) {
    val c = item.family.colors()
    Box(modifier.background(c.container.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
        Icon(item.typeIcon(), contentDescription = null, tint = c.content, modifier = Modifier.size(iconSize))
    }
}
