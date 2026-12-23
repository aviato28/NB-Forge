package com.namanbansal.forge.ui.screens

import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.namanbansal.forge.core.DefaultPdfViewer
import com.namanbansal.forge.core.DefaultViewer
import com.namanbansal.forge.ui.components.ForgeButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.namanbansal.forge.BuildConfig
import com.namanbansal.forge.ForgeApp
import com.namanbansal.forge.data.Settings
import com.namanbansal.forge.data.ThemeMode
import com.namanbansal.forge.ui.components.ForgeCard
import com.namanbansal.forge.ui.components.ForgeSwitch
import com.namanbansal.forge.ui.components.GroupLabel
import com.namanbansal.forge.ui.components.ListRow
import com.namanbansal.forge.ui.components.NbMark
import com.namanbansal.forge.ui.components.Segmented
import com.namanbansal.forge.ui.icons.ForgeIcons
import com.namanbansal.forge.ui.theme.ForgeTheme
import com.namanbansal.forge.ui.theme.ForgeType
import com.namanbansal.forge.update.UpdateState
import kotlinx.coroutines.launch

const val WEBSITE_URL = "https://nbansal28.com"
const val SOURCE_URL = "https://github.com/aviato28/NB-Forge"

/** Settings (mockup 10): four short sections. Everything else lives behind About. */
@Composable
fun SettingsScreen(app: ForgeApp, settings: Settings, onAbout: () -> Unit, onBack: () -> Unit = {}) {
    val c = ForgeTheme.colors
    val scope = rememberCoroutineScope()
    val update by app.updates.state.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", onBack = onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item {
                GroupLabel("Appearance", Modifier.padding(top = 0.dp))
                Segmented(
                    options = listOf("System", "Light", "Dark"),
                    selected = settings.theme.ordinal,
                    onSelect = { i -> scope.launch { app.settings.setTheme(ThemeMode.entries[i]) } },
                )
            }
            item {
                GroupLabel("PDF viewer")
                val context = LocalContext.current
                var state by remember { mutableStateOf(DefaultPdfViewer.detect(context)) }
                LifecycleResumeEffect(Unit) { state = DefaultPdfViewer.detect(context); onPauseOrDispose {} } // coming back from App info / the chooser
                PdfViewerSettings(
                    state = state, keepScreenOn = settings.viewer.keepScreenOn,
                    onKeepScreenOn = { v -> scope.launch { app.settings.setViewerPrefs(settings.viewer.copy(keepScreenOn = v)) } },
                    onOpenAppInfo = { pkg -> runCatching { context.startActivity(DefaultPdfViewer.appInfoIntent(pkg)) } },
                    onTest = { runCatching { context.startActivity(DefaultPdfViewer.testIntent(context)) } },
                    keepCopies = settings.keepCopies, onKeepCopies = { v -> scope.launch { app.settings.setKeepCopies(v) } },
                )
            }
            item {
                GroupLabel("Updates")
                ForgeCard(Modifier.fillMaxWidth()) {
                    val status = when (val s = update) {
                        UpdateState.Checking -> "Checking…"
                        UpdateState.UpToDate -> "You're up to date"
                        is UpdateState.Available -> "Forge ${s.info.version} is available"
                        is UpdateState.Downloading -> "Downloading ${s.info.version}…"
                        is UpdateState.NeedsPermission -> "Waiting for install permission"
                        is UpdateState.Installing -> "Installing…"
                        is UpdateState.Failed -> s.message
                        UpdateState.Idle -> "Version ${BuildConfig.VERSION_NAME}"
                    }
                    ListRow(
                        "Check for updates", subtitle = status, icon = ForgeIcons.Refresh,
                        onClick = { app.updates.check(manual = true) },
                        trailing = {
                            if (update == UpdateState.Checking) CircularProgressIndicator(Modifier.size(18.dp), color = c.accent, strokeWidth = 2.dp)
                            else Icon(ForgeIcons.Chevron, null, tint = c.text2, modifier = Modifier.size(16.dp))
                        },
                    )
                    ListRow("Check automatically", subtitle = "Once a day when Forge opens", icon = ForgeIcons.Clock, trailing = {
                        ForgeSwitch(settings.autoCheckUpdates) { v -> scope.launch { app.settings.setAutoCheck(v) } }
                    })
                    ListRow("Beta updates", subtitle = "Get pre-release builds early", icon = ForgeIcons.Sparkle, showDivider = false, trailing = {
                        ForgeSwitch(settings.betaUpdates) { v -> scope.launch { app.settings.setBeta(v) } }
                    })
                }
            }
            item {
                GroupLabel("About")
                ForgeCard(Modifier.fillMaxWidth()) {
                    ListRow("About Forge", subtitle = "Version, privacy, website, licences", icon = ForgeIcons.Info, showDivider = false, onClick = onAbout)
                }
            }
        }
    }
}

/** About: the mark, the byline, and (after seven taps on the version) the developer switches. */
@Composable
fun AboutScreen(app: ForgeApp, developer: Boolean, debugOverlay: Boolean, onBack: () -> Unit, onLicenses: () -> Unit, onCrashReport: () -> Unit) {
    val c = ForgeTheme.colors
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var taps by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TopBar("About", onBack = onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(ForgeIcons.AnvilGlyph, null, tint = c.ember, modifier = Modifier.size(88.dp))
                    Text("FORGE", style = ForgeType.Wordmark, color = c.text)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NbMark(16.dp)
                        Text("by Naman Bansal", style = ForgeType.Small, color = c.text2)
                    }
                    Text(
                        "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = ForgeType.Small, color = c.text2,
                        modifier = Modifier.padding(top = 8.dp).clip(CircleShape).clickable {
                            taps++
                            if (taps >= 7 && !developer) scope.launch { app.settings.setDeveloper(true) }
                        }.padding(12.dp),
                    )
                }
            }
            item {
                ForgeCard(Modifier.fillMaxWidth()) {
                    ListRow("Privacy", subtitle = "Files stay on your phone. No account, no tracking. The internet is used for updates, currency rates and fonts.", icon = ForgeIcons.Shield, trailing = {})
                    ListRow("Website", subtitle = "nbansal28.com", icon = ForgeIcons.Globe, onClick = { uri.openUri(WEBSITE_URL) })
                    ListRow("Source code", subtitle = "github.com/aviato28/NB-Forge", icon = ForgeIcons.Code, onClick = { uri.openUri(SOURCE_URL) })
                    ListRow("Open-source licences", icon = ForgeIcons.FileText, showDivider = false, onClick = onLicenses)
                }
            }
            if (developer) {
                item {
                    GroupLabel("Developer")
                    ForgeCard(Modifier.fillMaxWidth()) {
                        ListRow(
                            "Show which text can be edited", subtitle = "In Edit existing, tints editable text green and locked text red",
                            icon = ForgeIcons.Code, trailing = { ForgeSwitch(debugOverlay) { v -> scope.launch { app.settings.setDebugOverlay(v) } } },
                        )
                        ListRow("Last crash report", icon = ForgeIcons.Info, showDivider = false, onClick = onCrashReport)
                    }
                }
            }
        }
    }
}

/** The single first-run question (mockup 11). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirstRunSheet(state: DefaultViewer, onYes: () -> Unit, onNo: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onNo, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = ForgeTheme.colors.surface) {
        FirstRunContent(state, onYes, onNo)
    }
}

@Composable
fun FirstRunContent(state: DefaultViewer, onYes: () -> Unit, onNo: () -> Unit) {
    val c = ForgeTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(ForgeIcons.AnvilGlyph, null, tint = c.ember, modifier = Modifier.size(72.dp))
        Text("Make Forge your PDF app?", style = ForgeType.Title, color = c.text, textAlign = TextAlign.Center)
        Text(
            if (state is DefaultViewer.Other) "PDFs open in ${state.label} now. On the next screen tap Open by default, then Clear defaults."
            else "PDFs you tap anywhere will open here. Choose Forge, then Always.",
            style = ForgeType.Small, color = c.text2, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 20.dp),
        )
        ForgeButton("Make it my PDF app", onYes, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        ForgeButton("Not now", onNo, Modifier.fillMaxWidth(), secondary = true)
    }
}

/**
 * "Make Forge your PDF viewer": a check when Forge already opens PDFs, otherwise two short steps with buttons for each
 * (App info of the current default app > Open by default > Clear defaults, then Test it and pick Forge > Always).
 */
@Composable
fun PdfViewerSettings(
    state: DefaultViewer,
    keepScreenOn: Boolean,
    onKeepScreenOn: (Boolean) -> Unit,
    onOpenAppInfo: (String) -> Unit,
    onTest: () -> Unit,
    keepCopies: Boolean = true,
    onKeepCopies: (Boolean) -> Unit = {},
) {
    val c = ForgeTheme.colors
    ForgeCard(Modifier.fillMaxWidth()) {
        when (state) {
            DefaultViewer.Forge -> ListRow(
                "Forge is your PDF viewer", subtitle = "PDFs you tap in other apps open here.", icon = ForgeIcons.Check,
                trailing = {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
                        Icon(ForgeIcons.Check, "Default", tint = c.onAccent, modifier = Modifier.size(16.dp))
                    }
                },
            )
            else -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Make Forge your PDF viewer", style = ForgeType.Section, color = c.text)
                Text(
                    if (state is DefaultViewer.Other) "PDFs currently open in ${state.label}. Switch in two steps:" else "Android asks which app to use each time. Fix that in one step:",
                    style = ForgeType.Small, color = c.text2,
                )
                if (state is DefaultViewer.Other) {
                    Step("1", "Open App info, tap Open by default, then Clear defaults.")
                    Step("2", "Come back and tap Test it. Choose Forge, then Always.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ForgeButton("Open App info", { onOpenAppInfo(state.packageName) }, Modifier.weight(1f), secondary = true)
                        ForgeButton("Test it", onTest, Modifier.weight(1f))
                    }
                } else {
                    Step("1", "Tap Test it. Choose Forge, then Always.")
                    ForgeButton("Test it", onTest, Modifier.fillMaxWidth())
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 12.dp), thickness = 1.dp, color = c.border)
        ListRow("Keep screen on while reading", subtitle = "Stops the screen from sleeping in the viewer", icon = ForgeIcons.Sun, trailing = {
            ForgeSwitch(keepScreenOn, onKeepScreenOn)
        })
        ListRow("Keep a copy of PDFs from other apps", subtitle = "So a PDF from email or a shopping app still opens from Recent later", icon = ForgeIcons.Copy, showDivider = false, trailing = {
            ForgeSwitch(keepCopies, onKeepCopies)
        })
    }
}

@Composable
private fun Step(n: String, text: String) {
    val c = ForgeTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(c.tint), contentAlignment = Alignment.Center) { Text(n, style = ForgeType.Tiny, color = c.accent) }
        Text(text, style = ForgeType.Small, color = c.text, modifier = Modifier.weight(1f))
    }
}
