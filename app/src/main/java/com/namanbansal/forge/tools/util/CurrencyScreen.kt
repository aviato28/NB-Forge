package com.namanbansal.forge.tools.util

import android.app.Application
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.namanbansal.forge.core.util.AmountPad
import com.namanbansal.forge.core.util.CurrencyException
import com.namanbansal.forge.core.util.CurrencyInfo
import com.namanbansal.forge.core.util.CurrencyRates
import com.namanbansal.forge.core.util.CurrencyRepository
import com.namanbansal.forge.tools.ToolHost
import com.namanbansal.forge.ui.components.ForgeButton
import com.namanbansal.forge.ui.components.ForgeCard
import com.namanbansal.forge.ui.components.GroupLabel
import com.namanbansal.forge.ui.components.InfoNote
import com.namanbansal.forge.ui.icons.ForgeIcons
import com.namanbansal.forge.ui.screens.RoundIconButton
import com.namanbansal.forge.ui.screens.TopBar
import com.namanbansal.forge.ui.theme.ForgeTheme
import com.namanbansal.forge.ui.theme.ForgeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface RatesUi {
    data object Loading : RatesUi
    data class Ready(val rates: CurrencyRates, val offline: Boolean, val now: Long) : RatesUi
    data class Failed(val message: String) : RatesUi
}

/** Shows the saved rates at once, then refreshes them from the network when they are stale. Survives rotation. */
class CurrencyViewModel(app: Application, repo: CurrencyRepository?) : AndroidViewModel(app) {
    /** The constructor the default ViewModel factory reflects for. A Kotlin default argument does not generate it (this crashed the released app). */
    constructor(app: Application) : this(app, null)

    private val repository = repo ?: CurrencyRepository.create(app)
    private val _state = MutableStateFlow<RatesUi>(RatesUi.Loading)
    val state: StateFlow<RatesUi> = _state.asStateFlow()

    init { refresh(false) }

    fun refresh(force: Boolean) {
        viewModelScope.launch {
            if (_state.value !is RatesUi.Ready) {
                withContext(Dispatchers.IO) { repository.saved() }?.let { _state.value = RatesUi.Ready(it, offline = false, now = System.currentTimeMillis()) }
            }
            try {
                val r = withContext(Dispatchers.IO) { repository.load(force) }
                _state.value = RatesUi.Ready(r.rates, r.offline, System.currentTimeMillis())
            } catch (e: CurrencyException) {
                if (_state.value !is RatesUi.Ready) _state.value = RatesUi.Failed(e.message ?: "Could not load rates")
            }
        }
    }
}

private val DEFAULT_STACK = listOf("INR", "AED", "USD", "EUR")
private const val MAX_STACK = 8

/** U2: a stack of currencies and a keypad. Type in any row and the others follow (mockup 08). */
@Composable
fun CurrencyScreen(host: ToolHost, vm: CurrencyViewModel = viewModel()) {
    val c = ForgeTheme.colors
    val prefs = com.namanbansal.forge.core.device.rememberToolPrefs()
    val ui by vm.state.collectAsStateWithLifecycle()
    var stackText by rememberSaveable { mutableStateOf(prefs.string("fx.stack", DEFAULT_STACK.joinToString(","))) }
    val stack = stackText.split(',').filter { it.length == 3 }.distinct().ifEmpty { DEFAULT_STACK }
    var active by rememberSaveable { mutableStateOf(prefs.string("fx.active", stack.first())) }
    var typed by rememberSaveable { mutableStateOf(prefs.string("fx.amount", "1000")) }
    var fresh by rememberSaveable { mutableStateOf(true) } // the first key after picking a row replaces its amount
    var picking by rememberSaveable { mutableStateOf(false) }
    if (active !in stack) active = stack.first()

    fun setStack(next: List<String>) {
        stackText = next.joinToString(",")
        prefs.putString("fx.stack", stackText)
    }
    fun remember(code: String) {
        val recent = prefs.string("fx.recent", "").split(',').filter { it.length == 3 }
        prefs.putString("fx.recent", (listOf(code) + recent).distinct().take(5).joinToString(","))
    }

    if (picking) {
        BackHandler { picking = false }
        CurrencyPicker(
            available = (ui as? RatesUi.Ready)?.rates?.codes ?: CurrencyInfo.required,
            selected = stack,
            recent = (listOf("INR") + prefs.string("fx.recent", "AED,THB").split(',')).filter { it.length == 3 }.distinct(),
            onClose = { picking = false },
            onToggle = { code ->
                if (code in stack) {
                    if (stack.size > 2) setStack(stack - code)
                } else {
                    setStack((stack + code).takeLast(MAX_STACK))
                    remember(code)
                    picking = false
                }
            },
        )
        return
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar("Currency", onBack = host.onBack) { RoundIconButton(ForgeIcons.Plus, "Add a currency", { picking = true }) }
        when (val s = ui) {
            RatesUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.accent) }
            is RatesUi.Failed -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                InfoNote(s.message, icon = ForgeIcons.Info)
                ForgeButton("Try again", onClick = { vm.refresh(true) }, icon = ForgeIcons.Refresh, modifier = Modifier.fillMaxWidth())
            }
            is RatesUi.Ready -> {
                val rates = s.rates
                val amount = typed.toDoubleOrNull() ?: 0.0
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(stack, key = { _, code -> code }) { _, code ->
                        val on = code == active
                        val value = if (on) amount else rates.convert(amount, active, code)
                        CurrencyRow(
                            code = code, active = on,
                            text = when {
                                on -> AmountPad.display(typed, code)
                                value == null -> "—"
                                else -> CurrencyInfo.format(value, code)
                            },
                            onClick = {
                                if (!on) {
                                    typed = value?.let { java.math.BigDecimal.valueOf(it).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() } ?: typed
                                    active = code
                                    fresh = true
                                    prefs.putString("fx.active", code)
                                }
                            },
                            onRemove = { if (stack.size > 2) setStack(stack - code) },
                        )
                    }
                    item {
                        val other = stack.firstOrNull { it != active && it == "INR" } ?: stack.firstOrNull { it != active }
                        val rate = other?.let { rates.convert(1.0, active, it) }
                        val info = rates.rates[if (active == "USD") other else active]
                        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (rate != null && info != null) {
                                Text(
                                    "1 $active = ${com.namanbansal.forge.core.util.NumberText.format(rate, sig = 5)} $other · ${info.source} · ${info.date}",
                                    style = ForgeType.Small, color = c.text2, textAlign = TextAlign.Center,
                                )
                            }
                            Text(
                                "${CurrencyRepository.asOf(rates, s.now)} · works offline · tap to refresh",
                                style = ForgeType.Small, color = c.text2, textAlign = TextAlign.Center,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { vm.refresh(true) }.padding(6.dp),
                            )
                            if (s.offline) Text("You're offline, so these are the last saved rates.", style = ForgeType.Small, color = c.text, textAlign = TextAlign.Center)
                            val uri = LocalUriHandler.current
                            Text(
                                "Rates By Exchange Rate API", style = ForgeType.Small, color = c.text2,
                                modifier = Modifier.clickable { runCatching { uri.openUri("https://www.exchangerate-api.com") } }.padding(6.dp),
                            )
                        }
                    }
                }
                Keypad { key ->
                    typed = AmountPad.press(if (fresh && key != AmountPad.BACKSPACE) "" else typed, key)
                    fresh = false
                    prefs.putString("fx.amount", typed)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CurrencyRow(code: String, active: Boolean, text: String, onClick: () -> Unit, onRemove: () -> Unit) {
    val c = ForgeTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (active) 80.dp else 60.dp).clip(RoundedCornerShape(16.dp))
            .background(if (active) c.surface2 else c.surface)
            .combinedClickable(onClick = onClick, onLongClick = onRemove, onLongClickLabel = "Remove $code")
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$code $text" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(code, style = ForgeType.Item, color = c.text)
            Text(CurrencyInfo.name(code), style = ForgeType.Small, color = c.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (active) {
            Text(text, style = ForgeType.Display.copy(fontSize = if (text.length > 11) 24.sp else 34.sp), color = c.ember, maxLines = 1)
        } else {
            Text(text, style = ForgeType.Item, color = c.text, maxLines = 1)
        }
    }
}

@Composable
private fun Keypad(onKey: (String) -> Unit) {
    val c = ForgeTheme.colors
    val haptics = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(listOf("7", "8", "9"), listOf("4", "5", "6"), listOf("1", "2", "3"), listOf(".", "0", AmountPad.BACKSPACE)).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { key ->
                    Box(
                        Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(16.dp)).background(c.surface)
                            .clickable { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onKey(key) }
                            .semantics { contentDescription = if (key == AmountPad.BACKSPACE) "Delete" else key },
                        contentAlignment = Alignment.Center,
                    ) { Text(key, style = ForgeType.Item, color = c.text) }
                }
            }
        }
    }
}

/** "Add a currency": search by code, country or city; recent (INR first), popular from India, then everything else. */
@Composable
fun CurrencyPicker(available: List<String>, selected: List<String>, recent: List<String>, onClose: () -> Unit, onToggle: (String) -> Unit) {
    val c = ForgeTheme.colors
    var query by rememberSaveable { mutableStateOf("") }
    val groups = remember(query, available, recent) {
        val q = query.trim()
        if (q.isNotEmpty()) {
            listOf("Matches" to available.filter { CurrencyInfo.matches(it, q) })
        } else {
            val first = recent.filter { it in available }
            val popular = CurrencyInfo.popular.filter { it in available && it !in first }
            listOf("Recent" to first, "Popular from India" to popular, "All currencies" to available.filter { it !in first && it !in popular })
        }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(ForgeIcons.Close, "Close", onClose)
            Text("Add a currency", style = ForgeType.Title, color = c.text, modifier = Modifier.padding(start = 4.dp))
        }
        Row(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp)).background(c.surface).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(ForgeIcons.Search, null, tint = c.text2, modifier = Modifier.size(18.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Code, country or city", style = ForgeType.Body, color = c.text2)
                BasicTextField(
                    query, { query = it }, singleLine = true, textStyle = ForgeType.Body.copy(color = c.text), cursorBrush = SolidColor(c.text),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search currencies" },
                )
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            groups.forEach { (title, codes) ->
                if (codes.isNotEmpty()) {
                    item(key = title) { GroupLabel(title) }
                    itemsIndexed(codes, key = { _, code -> "$title-$code" }) { i, code ->
                        val on = code in selected
                        val top = if (i == 0) 16.dp else 0.dp
                        val bottom = if (i == codes.lastIndex) 16.dp else 0.dp
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(c.surface)
                                .clickable { onToggle(code) }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("$code · ${CurrencyInfo.name(code)}", style = ForgeType.Item, color = c.text)
                                val places = CurrencyInfo.places(code)
                                if (places.isNotEmpty() && code != "INR") Text(places, style = ForgeType.Small, color = c.text2)
                            }
                            Icon(if (on) ForgeIcons.Check else ForgeIcons.Plus, if (on) "Added" else "Add", tint = if (on) c.text else c.text2, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            if (groups.all { it.second.isEmpty() }) item { ForgeCard(Modifier.fillMaxWidth().padding(top = 16.dp)) { Text("No currency matches \"$query\"", style = ForgeType.Body, color = c.text2, modifier = Modifier.padding(16.dp)) } }
        }
    }
}
