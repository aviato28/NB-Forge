package com.namanbansal.forge.ui.toolkit

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.namanbansal.forge.core.PickedFile
import com.namanbansal.forge.tools.ToolHost
import com.namanbansal.forge.tools.ToolRegistry
import com.namanbansal.forge.ui.components.ForgeCard
import com.namanbansal.forge.ui.components.ListRow

/** Rows that open a related tool with the file already in hand, so merged tools need no second file pick. */
@Composable
fun RelatedActions(host: ToolHost, files: List<PickedFile>, actions: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    val rows = actions.mapNotNull { (label, code) -> ToolRegistry.get(code)?.let { Triple(label, code, it.icon) } }
    ForgeCard(modifier.fillMaxWidth().padding(top = 12.dp)) {
        rows.forEachIndexed { i, (label, code, icon) ->
            ListRow(label, icon = icon, showDivider = i < rows.lastIndex, onClick = { host.onOpenTool(code, files) })
        }
    }
}
