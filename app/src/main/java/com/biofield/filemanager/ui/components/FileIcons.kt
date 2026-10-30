package com.biofield.filemanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Size
import com.biofield.filemanager.R
import com.biofield.filemanager.domain.FileCategory
import com.biofield.filemanager.domain.FileEntry
import java.io.File

fun FileCategory.icon(): ImageVector = when (this) {
    FileCategory.IMAGE -> Icons.Outlined.Image
    FileCategory.VIDEO -> Icons.Outlined.VideoFile
    FileCategory.AUDIO -> Icons.Outlined.AudioFile
    FileCategory.DOCUMENT -> Icons.Outlined.Description
    FileCategory.ARCHIVE -> Icons.Outlined.Archive
    FileCategory.APK -> Icons.Outlined.Android
    FileCategory.OTHER -> Icons.AutoMirrored.Outlined.InsertDriveFile
}

/**
 * Category accent. The 700/800-level tones used on light surfaces only reach ~2.3:1 against the dark
 * surface, so dark themes (including a forced dark theme on a light system) switch to 200/300 tones.
 */
@Composable
fun FileCategory.tint(): Color {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return when (this) {
        FileCategory.IMAGE -> if (dark) Color(0xFF81C784) else Color(0xFF2E7D32)
        FileCategory.VIDEO -> if (dark) Color(0xFFEF9A9A) else Color(0xFFC62828)
        FileCategory.AUDIO -> if (dark) Color(0xFFCE93D8) else Color(0xFF6A1B9A)
        FileCategory.DOCUMENT -> if (dark) Color(0xFF90CAF9) else Color(0xFF1565C0)
        FileCategory.ARCHIVE -> if (dark) Color(0xFFFFB74D) else Color(0xFFEF6C00)
        FileCategory.APK -> if (dark) Color(0xFF4DD0E1) else Color(0xFF00838F)
        FileCategory.OTHER -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
fun FileCategory.label(): String = stringResource(
    when (this) {
        FileCategory.IMAGE -> R.string.cat_images
        FileCategory.VIDEO -> R.string.cat_videos
        FileCategory.AUDIO -> R.string.cat_audio
        FileCategory.DOCUMENT -> R.string.cat_documents
        FileCategory.ARCHIVE -> R.string.cat_archives
        FileCategory.APK -> R.string.cat_apks
        FileCategory.OTHER -> R.string.cat_other
    },
)

/**
 * 40dp (list) or fill (grid) thumbnail. Images and videos go through Coil with downsampling;
 * everything else shows a category icon on a tinted container.
 */
@Composable
fun FileThumbnail(entry: FileEntry, modifier: Modifier = Modifier, size: Dp = 40.dp, shape: RoundedCornerShape = RoundedCornerShape(8.dp)) {
    val category = entry.category
    val showsPreview = !entry.isDirectory && (category == FileCategory.IMAGE || category == FileCategory.VIDEO)
    val context = LocalContext.current
    if (showsPreview) {
        val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(File(entry.path))
                .size(Size(px.coerceAtMost(512), px.coerceAtMost(512)))
                .crossfade(false)
                .build(),
            contentDescription = stringResource(R.string.cd_thumbnail, entry.name),
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
            error = androidx.compose.ui.graphics.vector.rememberVectorPainter(category.icon()),
            fallback = androidx.compose.ui.graphics.vector.rememberVectorPainter(category.icon()),
        )
    } else {
        val tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else category.tint()
        Box(
            modifier = modifier.size(size).clip(shape).background(tint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (entry.isDirectory) Icons.Outlined.Folder else category.icon(),
                contentDescription = stringResource(if (entry.isDirectory) R.string.cd_folder_icon else R.string.cd_file_icon),
                tint = tint,
                modifier = Modifier.size(size * 0.6f),
            )
        }
    }
}
