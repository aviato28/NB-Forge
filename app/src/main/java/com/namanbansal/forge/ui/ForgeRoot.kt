package com.namanbansal.forge.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.namanbansal.forge.ForgeApp
import com.namanbansal.forge.core.DefaultPdfViewer
import com.namanbansal.forge.core.DefaultViewer
import com.namanbansal.forge.core.FileActions
import com.namanbansal.forge.core.FileKind
import com.namanbansal.forge.core.FileResolver
import com.namanbansal.forge.core.PickedFile
import com.namanbansal.forge.core.RecentEntry
import com.namanbansal.forge.core.RecentsViewModel
import com.namanbansal.forge.data.Settings
import com.namanbansal.forge.data.SettingsRepository
import com.namanbansal.forge.tools.ToolHost
import com.namanbansal.forge.tools.ToolRegistry
import com.namanbansal.forge.tools.ToolScreens
import com.namanbansal.forge.tools.ToolStatus
import com.namanbansal.forge.ui.screens.AboutScreen
import com.namanbansal.forge.ui.screens.BrowseScreen
import com.namanbansal.forge.ui.screens.ComingSoonScreen
import com.namanbansal.forge.ui.screens.FilesScreen
import com.namanbansal.forge.ui.screens.FirstRunSheet
import com.namanbansal.forge.ui.screens.HomeScreen
import com.namanbansal.forge.ui.screens.LicensesScreen
import com.namanbansal.forge.ui.screens.Nudge
import com.namanbansal.forge.ui.screens.OPENED
import com.namanbansal.forge.ui.screens.RecentActions
import com.namanbansal.forge.ui.screens.SearchScreen
import com.namanbansal.forge.ui.screens.SettingsScreen
import com.namanbansal.forge.ui.screens.UpdateSheet
import com.namanbansal.forge.ui.theme.ForgeTheme
import com.namanbansal.forge.ui.toolkit.FileActionsSheet
import com.namanbansal.forge.ui.toolkit.ForgeSnackbarHost
import com.namanbansal.forge.ui.toolkit.LocalForgeSnackbar
import com.namanbansal.forge.widget.RecentPdfWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

object Routes {
    const val HOME = "home"
    const val RECENT = "recent"
    const val BROWSE = "browse"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val SEARCH = "search"
    const val LICENSES = "licenses"
    const val CRASH = "crash"
    const val TOOL = "tool/{code}"
    fun tool(code: String) = "tool/${Uri.encode(code)}"
}

/** What a shortcut, widget or tile asked for: a tool code, or [OPEN_FILE]. */
const val OPEN_FILE = "open_file"

/** How long a deleted file can still be brought back. */
const val UNDO_MS = 10_000L

@Composable
fun ForgeRoot(
    app: ForgeApp,
    settings: Settings,
    incoming: List<PickedFile> = emptyList(),
    incomingIsView: Boolean = false,
    onIncomingHandled: () -> Unit = {},
    launch: String? = null,
    onLaunchHandled: () -> Unit = {},
) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val c = ForgeTheme.colors
    val snackbar = remember { SnackbarHostState() }
    val say: (String) -> Unit = { message -> scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(message) } }
    val recentsVm: RecentsViewModel = viewModel()
    val recents by recentsVm.items.collectAsStateWithLifecycle()
    LaunchedEffect(recentsVm) { recentsVm.messages.collect { say(it) } }
    val deleteWithUndo: (RecentEntry) -> Unit = { e ->
        recentsVm.stageDelete(e)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = withTimeoutOrNull(UNDO_MS) { snackbar.showSnackbar("Deleted ${e.name}", actionLabel = "Undo", duration = SnackbarDuration.Indefinite) }
            if (result == SnackbarResult.ActionPerformed) recentsVm.undoDelete(e) else recentsVm.commitDelete(e)
        }
    }
    val removeWithUndo: (RecentEntry) -> Unit = { e ->
        recentsVm.remove(e)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar("Removed from the list", actionLabel = "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) app.recents.add(e)
        }
    }
    val recentActions = remember(recentsVm) { RecentActions(onRename = { e, n -> recentsVm.rename(e, n) }, onDelete = deleteWithUndo) }
    val togglePin: (String) -> Unit = { code ->
        scope.launch {
            if (app.settings.togglePin(code) == SettingsRepository.PinResult.LimitReached) say("You can pin up to ${ToolRegistry.MAX_PINS} tools. Unpin one first.")
        }
    }
    /** Open a tool with files already loaded (share sheet, file actions, "Next"). */
    val openToolWith: (String, List<PickedFile>) -> Unit = { code, files ->
        app.pendingFiles.put(ToolRegistry.route(code), files)
        nav.navigate(Routes.tool(code))
    }
    val openTool: (String) -> Unit = { nav.navigate(Routes.tool(it)) }

    // ---- files the user opens themselves ----
    var chosen by remember { mutableStateOf<List<PickedFile>>(emptyList()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val files = uris.map { uri ->
                val kept = runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
                val file = FileResolver.resolve(context, uri)
                // Only files we will still be allowed to read later go into Recent.
                if (kept) app.recents.add(RecentEntry(file.name, OPENED, file.size, file.size, System.currentTimeMillis(), uri.toString(), file.mime ?: "application/octet-stream"))
                file
            }
            if (files.size == 1 && files.first().kind == FileKind.PDF) openToolWith("P40", files) else chosen = files
        }
    }
    val openFile: () -> Unit = { runCatching { picker.launch(arrayOf("*/*")) }.onFailure { say("No file picker on this phone") } }
    val openRecent: (RecentEntry) -> Unit = { e ->
        val file = PickedFile(Uri.parse(e.uri), e.name, e.afterSize, e.mime)
        if (file.kind == FileKind.PDF) openToolWith("P40", listOf(file)) else chosen = listOf(file)
    }
    val latest by app.recents.entries.collectAsStateWithLifecycle()
    LaunchedEffect(latest) { withContext(Dispatchers.IO) { runCatching { RecentPdfWidget.refresh(context) } } }
    LaunchedEffect(launch) {
        if (launch != null) {
            onLaunchHandled()
            if (launch == OPEN_FILE) openFile()
            else if (launch == RecentPdfWidget.RECENT_PDF) {
                app.recents.load()
                app.recents.entries.value.firstOrNull { it.mime == "application/pdf" }?.let(openRecent) ?: openFile()
            } else if (ToolRegistry.get(launch) != null) openTool(launch)
        }
    }

    CompositionLocalProvider(LocalForgeSnackbar provides snackbar) {
    Column(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) {
            NavHost(
                navController = nav, startDestination = Routes.HOME,
                enterTransition = { fadeIn(tween(200)) + slideInHorizontally(tween(200)) { it / 12 } },
                exitTransition = { fadeOut(tween(150)) },
                popEnterTransition = { fadeIn(tween(200)) },
                popExitTransition = { fadeOut(tween(150)) + slideOutHorizontally(tween(200)) { it / 12 } },
            ) {
                composable(Routes.HOME) {
                    LaunchedEffect(Unit) { recentsVm.refresh() }
                    HomeScreen(
                        recents = recents,
                        instruments = settings.instruments,
                        onOpenFile = openFile,
                        onSearch = { nav.navigate(Routes.SEARCH) },
                        onSettings = { nav.navigate(Routes.SETTINGS) },
                        onTool = openTool,
                        onBrowse = { nav.navigate(Routes.BROWSE) },
                        onSeeAll = { nav.navigate(Routes.RECENT) },
                        onRecent = openRecent,
                        onRemoveRecent = removeWithUndo,
                        onSetInstruments = { scope.launch { app.settings.setInstruments(it) } },
                        recentActions = recentActions,
                        nudge = Nudge.pick(recents, settings.dismissedNudges),
                        onNudge = { n ->
                            scope.launch { app.settings.dismissNudge(n.id) }
                            n.file?.let { openToolWith(n.code, listOf(PickedFile(Uri.parse(it.uri), it.name, it.afterSize, it.mime))) }
                        },
                        onDismissNudge = { n -> scope.launch { app.settings.dismissNudge(n.id) } },
                    )
                }
                composable(Routes.RECENT) {
                    FilesScreen(recents, onRefresh = recentsVm::refresh, onRemove = removeWithUndo, actions = recentActions, onBack = { nav.popBackStack() }, onClick = openRecent)
                }
                composable(Routes.BROWSE) { BrowseScreen(settings.pins, onBack = { nav.popBackStack() }, onTool = openTool, onTogglePin = togglePin) }
                composable(Routes.SETTINGS) {
                    SettingsScreen(app = app, settings = settings, onAbout = { nav.navigate(Routes.ABOUT) }, onBack = { nav.popBackStack() })
                }
                composable(Routes.ABOUT) {
                    AboutScreen(
                        app = app, developer = settings.developer, debugOverlay = settings.debugOverlay,
                        onBack = { nav.popBackStack() }, onLicenses = { nav.navigate(Routes.LICENSES) }, onCrashReport = { nav.navigate(Routes.CRASH) },
                    )
                }
                composable(Routes.CRASH) { com.namanbansal.forge.ui.screens.CrashReportScreen(app.crashReporter, onBack = { nav.popBackStack() }) }
                composable(Routes.LICENSES) { LicensesScreen(onBack = { nav.popBackStack() }) }
                composable(Routes.SEARCH) {
                    val last = recents.firstOrNull { it.exists }?.entry
                    SearchScreen(
                        recentSearches = settings.recentSearches,
                        onBack = { nav.popBackStack() },
                        onTool = { code, query ->
                            scope.launch { app.settings.addRecentSearch(query) }
                            openTool(code)
                        },
                        onSubmit = { q -> scope.launch { app.settings.addRecentSearch(q) } },
                        onClearRecent = { scope.launch { app.settings.clearRecentSearches() } },
                        onTogglePin = togglePin,
                        lastFile = last?.let { PickedFile(Uri.parse(it.uri), it.name, it.afterSize, it.mime) },
                        onFileTool = { code, file, query ->
                            scope.launch { app.settings.addRecentSearch(query) }
                            openToolWith(code, listOf(file))
                        },
                    )
                }
                composable(Routes.TOOL, arguments = listOf(navArgument("code") { type = NavType.StringType })) { e ->
                    ToolDestination(e.arguments?.getString("code").orEmpty(), settings.pins, { nav.popBackStack() }, openToolWith, togglePin)
                }
            }
        }
        if (route == Routes.HOME) com.namanbansal.forge.ui.screens.CrashNotice(app.crashReporter)
        ForgeSnackbarHost(snackbar, Modifier.navigationBarsPadding())
    }
    }

    // "Open with" on a single PDF goes straight to the viewer; anything else asks what to do.
    val direct = incomingIsView && incoming.size == 1 && incoming.first().kind == FileKind.PDF
    LaunchedEffect(incoming, direct) {
        if (direct) {
            onIncomingHandled()
            openToolWith("P40", incoming)
        }
    }
    val shared = incoming.isNotEmpty() && !direct
    val sheetFiles = if (shared) incoming else chosen
    if (sheetFiles.isNotEmpty()) {
        val dismiss = { if (shared) onIncomingHandled() else chosen = emptyList() }
        val first = sheetFiles.first()
        val mime = first.mime ?: "application/octet-stream"
        FileActionsSheet(
            files = sheetFiles,
            onDismiss = dismiss,
            onAction = { code -> dismiss(); openToolWith(code, sheetFiles) },
            onOpen = if (sheetFiles.size != 1) null else ({
                dismiss()
                if (first.kind == FileKind.PDF) openToolWith("P40", sheetFiles)
                else if (!FileActions.openWith(context, first.uri, mime)) say("No app found to open this file")
            }),
            onShare = {
                val ok = if (sheetFiles.size == 1) FileActions.share(context, first.uri, mime, first.name)
                else FileActions.shareMultiple(context, sheetFiles.map { it.uri }, if (sheetFiles.map { it.mime }.toSet().size == 1) mime else "*/*", "${sheetFiles.size} files")
                if (!ok) say("No app available to share this")
            },
            onSaveToPhone = if (!shared) null else ({
                dismiss()
                scope.launch {
                    val saved = sheetFiles.count { f -> runCatching { app.outputSaver.saveFromUri(f.uri, f.name, f.mime ?: "application/octet-stream") }.isSuccess }
                    say(if (saved == sheetFiles.size) "Saved to Downloads/Forge" else if (saved == 0) "Couldn't save to your phone." else "Saved $saved of ${sheetFiles.size} files to Downloads/Forge")
                }
            }),
        )
    }

    // The one first-run question.
    var viewerState by remember { mutableStateOf(DefaultPdfViewer.detect(context)) }
    if (settings.loaded && !settings.askedDefaultViewer && viewerState != DefaultViewer.Forge && incoming.isEmpty() && route == Routes.HOME) {
        FirstRunSheet(
            state = viewerState,
            onYes = {
                scope.launch { app.settings.setAskedDefaultViewer() }
                val other = viewerState
                runCatching {
                    context.startActivity(if (other is DefaultViewer.Other) DefaultPdfViewer.appInfoIntent(other.packageName) else DefaultPdfViewer.testIntent(context))
                }
                viewerState = DefaultPdfViewer.detect(context)
            },
            onNo = { scope.launch { app.settings.setAskedDefaultViewer() } },
        )
    }

    UpdateSheet(app.updates)
}

/** The body of the `tool/{code}` route: the tool's screen, or "Coming soon". Shared with the every-tool smoke test. */
@Composable
internal fun ToolDestination(
    code: String,
    pins: List<String>,
    onBack: () -> Unit,
    openToolWith: (String, List<PickedFile>) -> Unit,
    togglePin: (String) -> Unit,
) {
    val tool = ToolRegistry.get(ToolRegistry.route(code))
    val screen = tool?.takeIf { it.status == ToolStatus.Available }?.let { ToolScreens.screens[it.code] }
    when {
        tool == null -> ComingSoonScreen(tool = null, pinned = false, onBack = onBack, onTogglePin = {})
        screen != null -> screen(ToolHost(tool, onBack, openToolWith, entry = code))
        else -> ComingSoonScreen(tool, pinned = tool.code in pins, onBack = onBack, onTogglePin = { togglePin(tool.code) })
    }
}

