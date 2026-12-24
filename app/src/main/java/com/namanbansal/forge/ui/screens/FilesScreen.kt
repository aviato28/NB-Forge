package com.namanbansal.forge.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.namanbansal.forge.core.FileKind
import com.namanbansal.forge.core.RecentEntry
import com.namanbansal.forge.core.RecentItem
import com.namanbansal.forge.tools.image.ChipRow
import com.namanbansal.forge.ui.components.EmptyState
import com.namanbansal.forge.ui.components.ForgeCard
import com.namanbansal.forge.ui.components.ForgeTextField
import com.namanbansal.forge.ui.components.OptionChip
import com.namanbansal.forge.ui.icons.ForgeIcons
import com.namanbansal.forge.ui.theme.ForgeTheme
import com.namanbansal.forge.ui.theme.ForgeType

private val FILTERS: List<Pair<String, FileKind?>> = listOf("All" to null, "PDF" to FileKind.PDF, "Photos" to FileKind.IMAGE, "Video" to FileKind.VIDEO)

fun RecentEntry.kind(): FileKind = FileKind.fromMime(mime).let { if (it == FileKind.OTHER) FileKind.fromName(name) else it }

/** Every recent file, searchable and filterable (the old Files tab). */
@Composable
fun FilesScreen(
    items: List<RecentItem>,
    onRefresh: () -> Unit,
    onRemove: (RecentEntry) -> Unit,
    actions: RecentActions? = null,
    onBack: (() -> Unit)? = null,
    onClick: ((RecentEntry) -> Unit)? = null,
) {
    val c = ForgeTheme.colors
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { onRefresh() }
    val shown = items.filter {
        (FILTERS[filter].second == null || it.entry.kind() == FILTERS[filter].second) && it.entry.name.contains(query.trim(), ignoreCase = true)
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar("Recent", onBack = onBack)
        if (items.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
                EmptyState(ForgeIcons.Folder, "Nothing on the anvil yet", "Files you open show up here.")
            }
        } else {
            Column(Modifier.padding(horizontal = 16.dp)) {
                ForgeTextField(query, { query = it }, placeholder = "Search files")
                ChipRow(Modifier.padding(vertical = 8.dp)) { FILTERS.forEachIndexed { i, f -> OptionChip(f.first, filter == i, { filter = i }) } }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                if (shown.isEmpty()) {
                    item { Text("No file matches.", style = ForgeType.Small, color = c.text2) }
                } else {
                    items(shown, key = { it.entry.uri }) { item ->
                        ForgeCard(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                            RecentRow(item, showDivider = false, onRemove = { onRemove(item.entry) }, actions = actions, onClick = onClick?.let { f -> { f(item.entry) } })
                        }
                    }
                }
            }
        }
    }
}
