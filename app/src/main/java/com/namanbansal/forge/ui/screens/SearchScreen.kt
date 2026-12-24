package com.namanbansal.forge.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.namanbansal.forge.core.PickedFile
import com.namanbansal.forge.core.formatBytes
import com.namanbansal.forge.core.util.CurrencyRates
import com.namanbansal.forge.core.util.CurrencyRepository
import com.namanbansal.forge.core.util.InlineAnswer
import com.namanbansal.forge.tools.SearchHit
import com.namanbansal.forge.tools.ToolRegistry
import com.namanbansal.forge.tools.ToolSearch
import com.namanbansal.forge.ui.components.ForgeButton
import com.namanbansal.forge.ui.components.ForgeCard
import com.namanbansal.forge.ui.components.GroupLabel
import com.namanbansal.forge.ui.components.ListRow
import com.namanbansal.forge.ui.icons.ForgeIcons
import com.namanbansal.forge.ui.theme.ForgeShapes
import com.namanbansal.forge.ui.theme.ForgeTheme
import com.namanbansal.forge.ui.theme.ForgeType
import com.namanbansal.forge.ui.toolkit.Thumbnail
import com.namanbansal.forge.ui.toolkit.rememberFileThumb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val TRY = listOf("make smaller", "100 usd in inr", "days until 26 january")

/** Search (mockup 03): plain words, answers in place, and actions on the file you touched last. */
@Composable
fun SearchScreen(
    recentSearches: List<String>,
    onBack: () -> Unit,
    onTool: (code: String, query: String) -> Unit,
    onSubmit: (String) -> Unit,
    onClearRecent: () -> Unit,
    onTogglePin: (String) -> Unit,
    lastFile: PickedFile? = null,
    onFileTool: (code: String, file: PickedFile, query: String) -> Unit = { code, _, q -> onTool(code, q) },
    initialQuery: String = "",
) {
    val c = ForgeTheme.colors
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    val results = remember(query) { ToolSearch.search(query) }
    val rates by produceState<CurrencyRates?>(null) { value = withContext(Dispatchers.IO) { CurrencyRepository.create(context).saved() } }
    val answer = remember(query, rates) { InlineAnswer.of(query, rates) }
    val onFile = if (lastFile == null) null else results.firstOrNull { lastFile.kind in it.tool.accepts && it.tool.code != "F1" && it.tool.code != "P40" }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars).imePadding().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(ForgeShapes.Search).background(c.surface).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(ForgeIcons.Back, "Back", onBack)
            Box(Modifier.weight(1f).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text("Search or calculate", style = ForgeType.Body, color = c.text2)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = ForgeType.BodyMedium.copy(color = c.text),
                    cursorBrush = SolidColor(c.text),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit(query); keyboard?.hide() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            if (query.isNotEmpty()) RoundIconButton(ForgeIcons.Close, "Clear", { query = "" })
        }

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (query.isBlank()) {
                item {
                    GroupLabel("Try")
                    ForgeCard(Modifier.fillMaxWidth()) {
                        TRY.forEachIndexed { i, q -> ListRow(q, icon = ForgeIcons.Search, showDivider = i < TRY.lastIndex, onClick = { query = q }) }
                    }
                }
                if (recentSearches.isNotEmpty()) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GroupLabel("Recent searches", Modifier.weight(1f))
                            Text("Clear", style = ForgeType.Small, color = c.text, modifier = Modifier.clip(CircleShape).clickable(onClick = onClearRecent).padding(12.dp))
                        }
                        ForgeCard(Modifier.fillMaxWidth()) {
                            recentSearches.forEachIndexed { i, q ->
                                ListRow(q, icon = ForgeIcons.Clock, showDivider = i < recentSearches.lastIndex, onClick = { query = q })
                            }
                        }
                    }
                }
            } else {
                if (answer != null) {
                    item {
                        val clipboard = LocalClipboardManager.current
                        ForgeCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                            Column(Modifier.padding(16.dp)) {
                                Text(answer.title, style = ForgeType.Display, color = c.ember)
                                Text(answer.detail, style = ForgeType.Small, color = c.text2)
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ForgeButton("Copy", { clipboard.setText(AnnotatedString(answer.copy)) }, Modifier.weight(1f), icon = ForgeIcons.Copy, secondary = true)
                                    ForgeButton("Open", { onTool(answer.open, query) }, Modifier.weight(1f), secondary = true)
                                }
                            }
                        }
                    }
                }
                if (lastFile != null && onFile != null) {
                    item {
                        GroupLabel("On your last file")
                        ForgeCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Thumbnail(rememberFileThumb(lastFile.uri, lastFile.kind, lastFile.size), lastFile.kind, 40.dp, 52.dp)
                                    Column(Modifier.weight(1f)) {
                                        Text(lastFile.name, style = ForgeType.Item, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(formatBytes(lastFile.size), style = ForgeType.Small, color = c.text2)
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                ForgeButton(
                                    ToolSearch.friendlyName(onFile.tool), { onFileTool(onFile.tool.code, lastFile, query) },
                                    Modifier.fillMaxWidth(), icon = onFile.tool.icon,
                                )
                            }
                        }
                    }
                }
                if (results.isNotEmpty()) {
                    item { GroupLabel("Tools") }
                    items(results, key = { it.tool.code }) { hit ->
                        ResultCard(hit, onClick = { onTool(hit.tool.code, query) }, onLongClick = { onTogglePin(hit.tool.code) })
                    }
                } else if (answer == null) {
                    item { Text("No tool for that. Try “smaller”, “merge” or “sign”.", style = ForgeType.Body, color = c.text2, modifier = Modifier.padding(top = 32.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ResultCard(hit: SearchHit, onClick: () -> Unit, onLongClick: () -> Unit) {
    val c = ForgeTheme.colors
    val parent = hit.tool.parent?.let(ToolRegistry::get)
    ForgeCard(Modifier.fillMaxWidth().padding(bottom = 8.dp), onClick = onClick, onLongClick = onLongClick) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(hit.tool.icon, null, tint = c.text, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(ToolSearch.friendlyName(hit.tool), style = ForgeType.Item, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (parent != null) "${hit.tool.name} · in ${parent.name}" else hit.tool.description,
                    style = ForgeType.Small, color = c.text2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(hit.tool.category.shortTitle(), style = ForgeType.Tiny, color = c.text2)
        }
    }
}
