package com.namanbansal.forge.ui.toolkit

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.namanbansal.forge.core.FileKind
import com.namanbansal.forge.core.FileThumb
import com.namanbansal.forge.core.FileThumbs
import com.namanbansal.forge.ui.icons.ForgeIcons
import com.namanbansal.forge.ui.theme.ForgeTheme

fun FileKind.icon() = when (this) {
    FileKind.PDF -> ForgeIcons.FileText
    FileKind.IMAGE -> ForgeIcons.Image
    FileKind.VIDEO -> ForgeIcons.Video
    FileKind.AUDIO -> ForgeIcons.Music
    FileKind.ARCHIVE -> ForgeIcons.Archive
    FileKind.OTHER -> ForgeIcons.FileText
}

/** The preview for [uri], loaded in the background (null until it arrives). */
@Composable
fun rememberFileThumb(uri: Uri?, kind: FileKind, size: Long, px: Int = FileThumbs.DEFAULT_PX): FileThumb? {
    val context = LocalContext.current
    val thumb by produceState(uri?.let { FileThumbs.peek(it, size, px) }, uri, size, px) {
        value = uri?.let { FileThumbs.load(context, it, kind, size, px) }
    }
    return thumb
}

/** A file's first page / photo / frame, or its type icon while loading and when there is nothing to draw. */
@Composable
fun Thumbnail(thumb: FileThumb?, kind: FileKind, width: Dp, height: Dp, modifier: Modifier = Modifier, corner: Dp = 6.dp) {
    val c = ForgeTheme.colors
    val bmp = thumb?.bitmap
    Box(modifier.size(width, height).clip(RoundedCornerShape(corner)).background(c.surface2), contentAlignment = Alignment.Center) {
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bmp.asImageBitmap(), null, Modifier.size(width, height),
                contentScale = ContentScale.Crop,
                alignment = if (kind == FileKind.PDF) Alignment.TopCenter else Alignment.Center,
            )
        } else {
            Icon(kind.icon(), null, tint = c.text2, modifier = Modifier.size(20.dp))
        }
    }
}
