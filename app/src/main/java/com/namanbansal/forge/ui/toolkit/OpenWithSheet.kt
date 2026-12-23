package com.namanbansal.forge.ui.toolkit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.namanbansal.forge.core.FileKind
import com.namanbansal.forge.core.PickedFile
import com.namanbansal.forge.core.formatBytes
import com.namanbansal.forge.tools.ToolRegistry
import com.namanbansal.forge.ui.components.ForgeButton
import com.namanbansal.forge.ui.components.ForgeCard
import com.namanbansal.forge.ui.components.ListRow
import com.namanbansal.forge.ui.icons.ForgeIcons
import com.namanbansal.forge.ui.theme.ForgeTheme
import com.namanbansal.forge.ui.theme.ForgeType

/** One thing that can be done with the file(s): a tool to open with them. */
data class FileAction(val label: String, val code: String, val icon: ImageVector)

/** Which actions fit which files (mockup 02). The first is the primary button. */
object FileActionList {
    private fun action(label: String, code: String) = FileAction(label, code, ToolRegistry.get(code)?.icon ?: ForgeIcons.File)

    fun forFiles(files: List<PickedFile>): List<FileAction> {
        val kinds = files.map { it.kind }.toSet()
        val single = files.size == 1
        val list = when {
            kinds == setOf(FileKind.PDF) && single -> listOf(
                action("Compress", "P9"), action("Pages", "P3"), action("Merge with…", "P1"), action("Fill and sign", "P27"),
                action("Password", "P29"), action("Document info", "P23"), action("Zip", "F1"),
            )
            kinds == setOf(FileKind.PDF) -> listOf(action("Merge into one PDF", "P1"), action("Zip", "F1"))
            kinds == setOf(FileKind.IMAGE) && single -> listOf(
                action("Make smaller", "I2"), action("Crop and rotate", "I1"), action("Resize or convert", "I3"),
                action("Remove background", "I4"), action("Save as PDF", "P32"), action("Image details", "I5"), action("Zip", "F1"),
            )
            kinds == setOf(FileKind.IMAGE) -> listOf(
                action("Merge into one PDF", "P32"), action("Compress all", "I2"), action("Make a collage", "I9"), action("Zip", "F1"),
            )
            kinds == setOf(FileKind.VIDEO) && single -> listOf(
                action("Make smaller", "V2"), action("Trim", "V1"), action("Remove sound", "V9"),
                action("Save the audio", "V5"), action("Make a GIF", "V4"), action("Convert", "V3"), action("Zip", "F1"),
            )
            kinds == setOf(FileKind.AUDIO) && single -> listOf(action("Convert", "V5"), action("Zip", "F1"))
            kinds == setOf(FileKind.ARCHIVE) && single -> listOf(action("Unzip", "F1"))
            else -> listOf(action("Zip", "F1"))
        }
        return list.filter { ToolRegistry.get(it.code) != null }
    }
}

/**
 * Shown for any file that reaches Forge (Open a file, Recent, another app's share): only what fits it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileActionsSheet(
    files: List<PickedFile>,
    onAction: (code: String) -> Unit,
    onDismiss: () -> Unit,
    onOpen: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onSaveToPhone: (() -> Unit)? = null,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = ForgeTheme.colors.surface) {
        FileActionsContent(files, onAction, onOpen, onShare, onSaveToPhone)
    }
}

@Composable
fun FileActionsContent(
    files: List<PickedFile>,
    onAction: (code: String) -> Unit,
    onOpen: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onSaveToPhone: (() -> Unit)? = null,
) {
    val c = ForgeTheme.colors
    val first = files.first()
    var all by remember { mutableStateOf(false) }
    val actions = FileActionList.forFiles(files)
    val primary = actions.firstOrNull()
    Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val thumb = rememberFileThumb(first.uri, first.kind, first.size)
            Thumbnail(thumb, first.kind, 52.dp, 68.dp)
            Column(Modifier.weight(1f)) {
                Text(if (files.size == 1) first.name else "${files.size} files", style = ForgeType.Title, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val total = files.sumOf { it.size.coerceAtLeast(0) }
                Text(
                    listOfNotNull(formatBytes(total).takeIf { total > 0 }, if (files.size == 1) thumb?.facts(first.kind) else null).joinToString(" · "),
                    style = ForgeType.Small, color = c.text2,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        if (primary != null) {
            ForgeButton(primary.label, { onAction(primary.code) }, Modifier.fillMaxWidth(), icon = primary.icon)
            Spacer(Modifier.height(8.dp))
        }
        if (onOpen != null || onShare != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                onOpen?.let { ForgeButton(if (first.kind == FileKind.VIDEO) "Play" else "Open", it, Modifier.weight(1f), icon = ForgeIcons.Open, secondary = true) }
                onShare?.let { ForgeButton("Share", it, Modifier.weight(1f), icon = ForgeIcons.Share, secondary = true) }
            }
            Spacer(Modifier.height(8.dp))
        }
        ForgeCard(Modifier.fillMaxWidth()) {
            val rest = actions.drop(1)
            val others = if (!all) emptyList() else ToolRegistry.availableFor(files.map { it.kind }.toSet())
                .filter { t -> actions.none { it.code == t.code } && (files.size == 1 || t.code in com.namanbansal.forge.core.NextSuggestions.MULTI_INPUT) }
                .map { FileAction(it.shortLabel, it.code, it.icon) }
            val rows = rest + others
            val more = !all && files.size == 1 && first.kind != FileKind.OTHER
            if (onSaveToPhone != null) ListRow("Save to phone", subtitle = "Keep it in Downloads/Forge", icon = ForgeIcons.Download, onClick = onSaveToPhone)
            rows.forEachIndexed { i, a -> ListRow(a.label, icon = a.icon, showDivider = more || i < rows.lastIndex, onClick = { onAction(a.code) }) }
            if (more) ListRow("All actions", icon = ForgeIcons.More, showDivider = false, onClick = { all = true })
        }
    }
}
