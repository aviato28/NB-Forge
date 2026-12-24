package com.namanbansal.forge.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.namanbansal.forge.core.RecentEntry
import com.namanbansal.forge.core.RecentItem
import com.namanbansal.forge.tools.Category
import com.namanbansal.forge.tools.ToolDef
import com.namanbansal.forge.tools.ToolRegistry
import com.namanbansal.forge.ui.components.ForgeButton
import com.namanbansal.forge.ui.components.ForgeCard
import com.namanbansal.forge.ui.components.GroupLabel
import com.namanbansal.forge.ui.components.ListRow
import com.namanbansal.forge.ui.components.SectionHeader
import com.namanbansal.forge.ui.icons.ForgeIcons
import com.namanbansal.forge.ui.theme.ForgeTheme
import com.namanbansal.forge.ui.theme.ForgeType

fun Category.icon(): ImageVector = when (this) {
    Category.PDF -> ForgeIcons.FileText
    Category.IMAGE -> ForgeIcons.Image
    Category.VIDEO -> ForgeIcons.Video
    Category.DEVICE -> ForgeIcons.Phone
    Category.UTILITIES -> ForgeIcons.Calc
    Category.FILES -> ForgeIcons.Folder
}

/** Short label used in search rows. */
fun Category.shortTitle(): String = if (this == Category.VIDEO) "Video" else title

/** The name an instrument tile carries (short enough for a quarter of the screen). */
fun instrumentLabel(code: String): String = when (code) {
    "D1" -> "Level"; "D2" -> "Ruler"; "D3" -> "Angle"; "D4" -> "Compass"; "D5" -> "Sound"; "D6" -> "Torch"; "D7" -> "Magnifier"
    "D8" -> "Scan QR"; "D9" -> "Light"; "D10" -> "Vibration"; "U1" -> "Units"; "U2" -> "Currency"; "U3" -> "Calculator"
    "U4" -> "Percent"; "U5" -> "Dates"; "U6" -> "Time zones"; "U7" -> "Timers"; "U8" -> "Random"; "U9" -> "Tally"
    "U10" -> "Loan"; "U11" -> "Health"; "U12" -> "Make QR"
    else -> ToolRegistry.get(code)?.name ?: code
}

/**
 * Home (mockup 01): open a file, what you touched last, four instruments, and a way to everything else.
 * On a wide screen (tablet, unfolded) it splits into two panes.
 */
@Composable
fun HomeScreen(
    recents: List<RecentItem>,
    instruments: List<String>,
    onOpenFile: () -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onTool: (String) -> Unit,
    onBrowse: () -> Unit,
    onSeeAll: () -> Unit,
    onRecent: (RecentEntry) -> Unit,
    onRemoveRecent: (RecentEntry) -> Unit,
    onSetInstruments: (List<String>) -> Unit,
    recentActions: RecentActions? = null,
    nudge: Nudge? = null,
    onNudge: (Nudge) -> Unit = {},
    onDismissNudge: (Nudge) -> Unit = {},
) {
    val wide = LocalConfiguration.current.screenWidthDp >= 720
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ForgeIcons.AnvilGlyph, null, tint = ForgeTheme.colors.ember, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(8.dp))
            Text("FORGE", style = ForgeType.Brand, color = ForgeTheme.colors.text, modifier = Modifier.weight(1f))
            RoundIconButton(ForgeIcons.Search, "Search", onSearch)
            RoundIconButton(ForgeIcons.Settings, "Settings", onSettings)
        }
        val recent: @Composable (Modifier) -> Unit = { m ->
            Column(m) {
                if (recents.isNotEmpty()) {
                    SectionHeader("Recent", action = "See all", actionMuted = true, onAction = onSeeAll)
                    ForgeCard(Modifier.fillMaxWidth()) {
                        val shown = recents.take(4)
                        shown.forEachIndexed { i, item ->
                            RecentRow(item, showDivider = i < shown.lastIndex, onRemove = { onRemoveRecent(item.entry) }, actions = recentActions, onClick = { onRecent(item.entry) })
                        }
                    }
                }
            }
        }
        val more: @Composable (Modifier) -> Unit = { m ->
            Column(m) {
                SectionHeader("Instruments")
                InstrumentRow(instruments, onTool, onSetInstruments)
                Spacer(Modifier.height(12.dp))
                ForgeCard(Modifier.fillMaxWidth()) {
                    ListRow("Browse all", icon = ForgeIcons.Grid, showDivider = false, onClick = onBrowse)
                }
            }
        }
        val openButton: @Composable () -> Unit = {
            Column {
                ForgeButton("Open a file", onOpenFile, Modifier.fillMaxWidth().heightIn(min = 60.dp), icon = ForgeIcons.Plus)
                if (nudge != null) {
                    ForgeCard(Modifier.fillMaxWidth().padding(top = 12.dp), onClick = { onNudge(nudge) }) {
                        Row(Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(nudge.text, style = ForgeType.Small, color = ForgeTheme.colors.text, modifier = Modifier.weight(1f))
                            RoundIconButton(ForgeIcons.Close, "Dismiss tip", { onDismissNudge(nudge) })
                        }
                    }
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            if (wide) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(Modifier.weight(1f)) { openButton(); recent(Modifier.fillMaxWidth()) }
                        more(Modifier.weight(1f))
                    }
                }
            } else if (recents.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(ForgeIcons.AnvilGlyph, null, tint = ForgeTheme.colors.text2, modifier = Modifier.size(96.dp))
                        Text("Nothing on the anvil yet", style = ForgeType.Title, color = ForgeTheme.colors.text)
                        Text("Files you open show up here.", style = ForgeType.Small, color = ForgeTheme.colors.text2, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                item { openButton() }
                item { more(Modifier.fillMaxWidth()) }
            } else {
                item { openButton() }
                item { recent(Modifier.fillMaxWidth()) }
                item { more(Modifier.fillMaxWidth()) }
            }
        }
    }
}

/** Four tiles; long-press one to put another instrument in its place. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InstrumentRow(instruments: List<String>, onTool: (String) -> Unit, onSet: (List<String>) -> Unit) {
    val c = ForgeTheme.colors
    val haptics = LocalHapticFeedback.current
    var swapping by remember { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        instruments.forEach { code ->
            val tool = ToolRegistry.get(code) ?: return@forEach
            Box(Modifier.weight(1f)) {
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 84.dp).clip(RoundedCornerShape(16.dp)).background(c.surface)
                        .combinedClickable(
                            onClick = { onTool(code) },
                            onLongClickLabel = "Swap ${instrumentLabel(code)}",
                            onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); swapping = code },
                        ).padding(vertical = 14.dp, horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(tool.icon, null, tint = c.text, modifier = Modifier.size(24.dp))
                    Text(instrumentLabel(code), style = ForgeType.Small, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
                DropdownMenu(expanded = swapping == code, onDismissRequest = { swapping = null }, containerColor = c.surface2, modifier = Modifier.heightIn(max = 360.dp).widthIn(min = 180.dp)) {
                    ToolRegistry.all.filter { ToolRegistry.isInstrument(it.code) && it.code !in instruments }.forEach { other ->
                        DropdownMenuItem(
                            text = { Text(instrumentLabel(other.code)) },
                            leadingIcon = { Icon(other.icon, null, Modifier.size(18.dp)) },
                            onClick = { swapping = null; onSet(instruments.map { if (it == code) other.code else it }) },
                        )
                    }
                }
            }
        }
    }
}

/** Everything else: pinned tools first, then each category. Long-press pins or unpins. */
@Composable
fun BrowseScreen(pins: List<String>, onBack: () -> Unit, onTool: (String) -> Unit, onTogglePin: (String) -> Unit) {
    val c = ForgeTheme.colors
    Column(Modifier.fillMaxSize()) {
        TopBar("Browse all", onBack = onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            val pinned = pins.mapNotNull { ToolRegistry.get(it) }
            val groups: List<Pair<String, List<ToolDef>>> =
                (if (pinned.isEmpty()) emptyList() else listOf("Pinned" to pinned)) + Category.entries.map { it.title to ToolRegistry.inCategory(it) }
            groups.forEach { (title, tools) ->
                item(key = title) {
                    GroupLabel(title)
                    ForgeCard(Modifier.fillMaxWidth()) {
                        tools.forEachIndexed { i, tool ->
                            ListRow(
                                tool.name, icon = tool.icon, showDivider = i < tools.lastIndex,
                                onClick = { onTool(tool.code) }, onLongClick = { onTogglePin(tool.code) },
                                trailing = {
                                    if (title != "Pinned" && tool.code in pins) Icon(ForgeIcons.Pin, "Pinned", tint = c.text2, modifier = Modifier.size(16.dp))
                                    Icon(ForgeIcons.Chevron, null, tint = c.text2, modifier = Modifier.size(16.dp))
                                },
                            )
                        }
                    }
                }
            }
            item { Text("Long-press a tool to pin it.", style = ForgeType.Small, color = c.text2, modifier = Modifier.padding(top = 12.dp).semantics { contentDescription = "Pinning help" }) }
        }
    }
}

/** One helpful suggestion at a time, each shown until tapped or dismissed. */
data class Nudge(val id: String, val text: String, val code: String = "", val file: RecentEntry? = null) {
    companion object {
        const val BIG_PDF = 10L * 1024 * 1024

        fun pick(recents: List<RecentItem>, dismissed: Set<String>): Nudge? {
            val last = recents.firstOrNull { it.exists }?.entry ?: return null
            val big = if (last.mime == "application/pdf" && last.afterSize >= BIG_PDF && last.toolCode != "P9") {
                Nudge("big:${last.uri}", "${last.name} is ${com.namanbansal.forge.core.formatBytes(last.afterSize)}. Tap to make it smaller.", "P9", last)
            } else null
            return listOfNotNull(big, Nudge("swap", "Long-press an instrument to swap it for another.")).firstOrNull { it.id !in dismissed }
        }
    }
}
