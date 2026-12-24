package com.namanbansal.forge.tools.pdf

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.namanbansal.forge.core.FileKind
import com.namanbansal.forge.core.ToolPhase
import com.namanbansal.forge.core.formatBytes
import com.namanbansal.forge.core.pagesLabel
import com.namanbansal.forge.core.pdf.CompressLevel
import com.namanbansal.forge.core.pdf.PageRasterizers
import com.namanbansal.forge.core.pdf.PdfThumbnails
import com.namanbansal.forge.core.pdf.PdfCompressor
import com.namanbansal.forge.tools.ToolHost
import com.namanbansal.forge.ui.components.ForgeButton
import com.namanbansal.forge.ui.components.ForgeTextField
import com.namanbansal.forge.ui.components.InfoNote
import com.namanbansal.forge.ui.components.Stepper
import com.namanbansal.forge.ui.icons.ForgeIcons
import com.namanbansal.forge.ui.screens.TopBar
import com.namanbansal.forge.ui.theme.ForgeTheme
import com.namanbansal.forge.ui.theme.ForgeType
import com.namanbansal.forge.ui.toolkit.PasswordDialog
import com.namanbansal.forge.ui.toolkit.PickSpec
import com.namanbansal.forge.ui.toolkit.ToolScaffold
import com.namanbansal.forge.ui.toolkit.rememberFilePicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Orange is kept for the Compress button and the one big number; everything chosen is shown in black or white. */
@Composable
fun CompressScreen(host: ToolHost, vm: CompressViewModel = viewModel()) {
    val phase by vm.phase.collectAsStateWithLifecycle()
    val compare by vm.compare.collectAsStateWithLifecycle()
    val source by vm.source.collectAsStateWithLifecycle()
    val thumbs by vm.thumbnails.collectAsStateWithLifecycle()
    val prompt by vm.passwordPrompt.collectAsStateWithLifecycle()
    val gray by vm.gray.collectAsStateWithLifecycle()
    val flatten by vm.flatten.collectAsStateWithLifecycle()
    val sanitise by vm.sanitise.collectAsStateWithLifecycle()
    // Before the files arrive (the view model opens them one frame later), so the entry's option is preselected.
    remember(vm, host.entry) { host.entry.also(vm::enter) }
    val c = compare
    if (phase == ToolPhase.Result && c != null) {
        CompareScreen(c, onBack = { vm.keep() }, onKeep = vm::keep, onStronger = { vm.rerun(1) }, onSharper = { vm.rerun(-1) })
        return
    }
    val (title, verb, active) = when (host.entry) {
        "P10" -> Triple("Grayscale", "Grayscale", gray)
        "P11" -> Triple("Flatten", "Flatten", flatten)
        "P13" -> Triple("Sanitise", "Sanitise", sanitise)
        else -> Triple("Compress", "Compress", false)
    }
    val pick = PickSpec(listOf(FileKind.PDF), title = "Choose a PDF to ${if (host.entry == "P10") "convert" else verb.lowercase()}")
    val change = rememberFilePicker(pick.mimes, false) { vm.onUrisPicked(it) }
    ToolScaffold(
        tool = host.tool, vm = vm, onBack = host.onBack, onOpenTool = host.onOpenTool, pick = pick, title = title,
        actionLabel = if (active) "$verb and compress" else "Compress", showInputCard = false, optionsReady = source != null && thumbs != null,
        dialogs = { prompt?.let { PasswordDialog(it, onSubmit = vm::submitPassword, onCancel = vm::cancelPassword) } },
    ) {
        val s = source
        val t = thumbs
        if (s != null && t != null) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                val inputs by vm.inputs.collectAsStateWithLifecycle()
                val file = inputs.firstOrNull()
                FileHeader(file?.name.orEmpty(), "${formatBytes(file?.size ?: -1)} · ${pagesLabel(s.pageCount)}", t, onChange = change)
                Options(host, vm, s.pageCount)
                s.protection?.let { InfoNote(it.note, Modifier.padding(top = 8.dp)) }
            }
        }
    }
}

@Composable
private fun FileHeader(name: String, detail: String, thumbs: PdfThumbnails, onChange: () -> Unit) {
    val c = ForgeTheme.colors
    val thumb by produceState<ImageBitmap?>(null, thumbs) { value = runCatching { thumbs.get(0)?.asImageBitmap() }.getOrNull() }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Choose another file", onClick = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.width(44.dp).height(58.dp).clip(RoundedCornerShape(6.dp)).background(androidx.compose.ui.graphics.Color.White)) {
            thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = ForgeType.BodyMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = ForgeType.Small, color = c.text2)
        }
    }
}

private val TARGETS = listOf("200 KB" to 200, "1 MB" to 1024, "2 MB" to 2048, "5 MB" to 5120)

private fun sizeLabel(kb: Int) = TARGETS.firstOrNull { it.second == kb }?.first ?: formatBytes(kb * 1024L)

@Composable
private fun Options(host: ToolHost, vm: CompressViewModel, pageCount: Int) {
    val c = ForgeTheme.colors
    val est by vm.estimate.collectAsStateWithLifecycle()
    val level by vm.level.collectAsStateWithLifecycle()
    val target by vm.targetKb.collectAsStateWithLifecycle()
    val dpi by vm.dpi.collectAsStateWithLifecycle()
    val gray by vm.gray.collectAsStateWithLifecycle()
    val hidden by vm.removeHidden.collectAsStateWithLifecycle()
    val strip by vm.strip.collectAsStateWithLifecycle()
    val flatten by vm.flatten.collectAsStateWithLifecycle()
    val sanitise by vm.sanitise.collectAsStateWithLifecycle()
    val repair by vm.repair.collectAsStateWithLifecycle()
    val signed by vm.signed.collectAsStateWithLifecycle()
    var advanced by rememberSaveable { mutableStateOf(host.entry in setOf("P10", "P11", "P13")) }
    var clean by rememberSaveable { mutableStateOf(host.entry in setOf("P11", "P13")) }
    var custom by rememberSaveable { mutableStateOf(false) }

    if (signed) InfoNote("This PDF is digitally signed. Compressing it breaks the signature.", Modifier.padding(top = 4.dp))

    Estimated(est, target)

    Choices(CompressLevel.entries.map { it.label }, if (target == 0) level else -1, vm::setLevel, height = 48)

    Text("Or fit under", style = ForgeType.Label, color = c.text2, modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp))
    val isCustom = target > 0 && TARGETS.none { it.second == target }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TARGETS.forEach { (label, kb) -> Chip(label, target == kb, Modifier.weight(1f)) { custom = false; vm.setTarget(kb) } }
        Chip(if (isCustom) sizeLabel(target) else "Custom", isCustom || custom, Modifier.weight(1f)) { custom = !custom }
    }
    if (custom) {
        var text by rememberSaveable { mutableStateOf("") }
        ForgeTextField(
            text, { v ->
                text = v.filter { it.isDigit() || it == '.' }.take(6)
                val mb = text.toFloatOrNull()
                if (mb != null && mb > 0f) { val kb = (mb * 1024).toInt().coerceAtLeast(1); if (kb != target) vm.setTarget(kb) }
            },
            label = "Size limit in MB", keyboardType = KeyboardType.Decimal, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }

    val e = est
    if (e is CompressViewModel.Est.Ready && !e.fits && target > 0) {
        Spacer(Modifier.height(12.dp))
        val parts = ((e.estimatedBytes + target * 1024L - 1) / (target * 1024L)).toInt().coerceIn(2, pageCount.coerceAtLeast(2))
        Panel {
            if (pageCount > 1) ActionRow(ForgeIcons.Scissors, "Split into about $parts parts", "Each under ${sizeLabel(target)}", vm::split)
            ActionRow(ForgeIcons.Grid, "Keep fewer pages", null) { host.onOpenTool("P5", vm.inputs.value) }
        }
    }

    Spacer(Modifier.height(12.dp))
    Panel {
        ExpandRow("Advanced", advanced, ForgeIcons.Settings) { advanced = !advanced }
        if (advanced) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Picture resolution", style = ForgeType.BodyMedium, color = c.text)
                val auto = CompressLevel.entries[level.coerceIn(0, 2)].strength.dpi
                Text(if (dpi == 0) "Auto (about $auto dpi)" else "$dpi dpi", style = ForgeType.Small, color = c.text2)
                Choices(listOf("Auto", "96", "150", "200", "300"), listOf(0, 96, 150, 200, 300).indexOf(dpi), { vm.setDpi(listOf(0, 96, 150, 200, 300)[it]) }, height = 40)
                SwitchRow("Black and white", gray, vm::setGray)
                SwitchRow("Remove hidden data", hidden, vm::setRemoveHidden, subtitle = "Thumbnails, app data")
            }
            ExpandRow("Clean", clean, ForgeIcons.Eraser) { clean = !clean }
            if (clean) {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SwitchRow("Repair", repair, vm::setRepair, subtitle = "Rebuild a damaged file")
                    SwitchRow("Flatten forms and notes", flatten, vm::setFlatten, subtitle = "They can no longer be edited")
                    SwitchRow("Sanitise", sanitise, vm::setSanitise, subtitle = "Scripts, attachments, hidden layers, metadata")
                    SwitchRow("Remove metadata", strip, vm::setStrip, subtitle = "Title, author and dates")
                }
                ActionRow(ForgeIcons.Flash, "Fast web view", "Linearise without changing anything") { host.onOpenTool("P14", vm.inputs.value) }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun Estimated(est: CompressViewModel.Est, targetKb: Int) {
    val c = ForgeTheme.colors
    val ready = est as? CompressViewModel.Est.Ready
    val over = ready != null && !ready.fits
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            when { targetKb == 0 || ready == null -> "Estimated size"; over -> "Smallest that stays readable"; else -> "Fits under ${sizeLabel(targetKb)}" },
            style = ForgeType.Small, color = c.text2,
        )
        Text(
            when (est) { is CompressViewModel.Est.Ready -> "≈ ${formatBytes(est.estimatedBytes)}"; CompressViewModel.Est.Working -> "…"; else -> "—" },
            style = ForgeType.Display.copy(fontSize = 44.sp, lineHeight = 52.sp), color = c.ember,
            modifier = Modifier.semantics { contentDescription = if (ready != null) "Estimated size ${formatBytes(ready.estimatedBytes)}" else "Estimating the size" },
        )
        Text(
            when {
                est == CompressViewModel.Est.Failed -> "Couldn't estimate. You can still compress."
                ready == null -> "Trying a few pictures…"
                over -> "This file cannot fit in ${sizeLabel(targetKb)}"
                else -> {
                    val pct = if (ready.originalBytes > 0) ((1 - ready.estimatedBytes.toDouble() / ready.originalBytes) * 100).toInt() else 0
                    if (pct < 3) "Already compact; if it can't shrink, your original is kept"
                    else if (targetKb > 0 && ready.step >= 2) "Photos soften a little; text stays sharp"
                    else "$pct% smaller · text stays sharp"
                }
            },
            style = ForgeType.Small, color = c.text2, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Choices(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, height: Int) {
    val c = ForgeTheme.colors
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surface).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).heightIn(min = height.dp).clip(RoundedCornerShape(12.dp)).background(if (on) c.text else c.surface)
                    .clickable(role = Role.Tab) { onSelect(i) }.semantics { this.selected = on },
                contentAlignment = Alignment.Center,
            ) { Text(label, style = ForgeType.BodyMedium, color = if (on) c.bg else c.text2, maxLines = 1) }
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = ForgeTheme.colors
    Box(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (on) c.text else c.surface)
            .clickable(onClick = onClick).semantics { selected = on },
        contentAlignment = Alignment.Center,
    ) { Text(label, style = ForgeType.Label, color = if (on) c.bg else c.text, maxLines = 1) }
}

@Composable
private fun Panel(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ForgeTheme.colors.surface), content = content)
}

@Composable
private fun ExpandRow(title: String, open: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val c = ForgeTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = if (open) "Collapse" else "Expand", onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = c.text, modifier = Modifier.size(20.dp))
        Text(title, style = ForgeType.BodyMedium, color = c.text, modifier = Modifier.weight(1f))
        Icon(ForgeIcons.Chevron, null, tint = c.text2, modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = if (open) -90f else 90f })
    }
}

@Composable
private fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String?, onClick: () -> Unit) {
    val c = ForgeTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = c.text, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = ForgeType.BodyMedium, color = c.text)
            detail?.let { Text(it, style = ForgeType.Small, color = c.text2) }
        }
        Icon(ForgeIcons.Chevron, null, tint = c.text2, modifier = Modifier.size(18.dp))
    }
}

/** A switch row in black and white: orange is not for settings. */
@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null) {
    val c = ForgeTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = ForgeType.BodyMedium, color = c.text)
            subtitle?.let { Text(it, style = ForgeType.Small, color = c.text2) }
        }
        Switch(
            checked, null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.bg, checkedTrackColor = c.text, checkedBorderColor = c.text,
                uncheckedThumbColor = c.text2, uncheckedTrackColor = c.surface2, uncheckedBorderColor = c.text2,
            ),
        )
    }
}

// ---- Before / after ----------------------------------------------------------------------------------------------

private fun renderPage(file: File, page: Int): Bitmap? = runCatching {
    PageRasterizers.factory(file).use { r ->
        val size = r.pageSize(page) ?: return null
        val w = 1600
        val h = (w.toFloat() * size.second / size.first.coerceAtLeast(1)).toInt().coerceIn(1, 3200)
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE); r.render(page, it) }
    }
}.getOrNull()

/** The same zoomed region of both files side by side; pinch or drag and both move together. */
@Composable
fun CompareScreen(data: CompressViewModel.Compare, onBack: () -> Unit, onKeep: () -> Unit, onStronger: () -> Unit, onSharper: () -> Unit) {
    val c = ForgeTheme.colors
    var page by rememberSaveable { mutableIntStateOf(0) }
    var zoom by rememberSaveable { mutableFloatStateOf(2.5f) }
    var panX by rememberSaveable { mutableFloatStateOf(0f) }
    var panY by rememberSaveable { mutableFloatStateOf(0f) }
    fun clamp() { panX = panX.coerceIn(0f, 1f - 1f / zoom); panY = panY.coerceIn(0f, 1f - 1f / zoom) }
    val pages by produceState<Pair<ImageBitmap?, ImageBitmap?>>(null to null, data, page) {
        value = null to null
        value = withContext(Dispatchers.IO) { renderPage(data.before, page)?.asImageBitmap() to renderPage(data.after, page)?.asImageBitmap() }
    }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        TopBar("Compare", onBack = onBack) {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).clickable { zoom = if (zoom >= 5f) 1f else if (zoom >= 2.5f) 5f else 2.5f; clamp() },
                contentAlignment = Alignment.Center,
            ) { Icon(ForgeIcons.ZoomIn, "Change zoom", tint = c.text, modifier = Modifier.size(22.dp)) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("${formatBytes(data.originalBytes)} is now", style = ForgeType.Small, color = c.text2)
            Text(formatBytes(data.bytes), style = ForgeType.Display.copy(fontSize = 40.sp, lineHeight = 48.sp), color = c.ember)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((bitmap, label) in listOf(pages.first to "Original", pages.second to "Compressed")) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(androidx.compose.ui.graphics.Color.White).clipToBounds()
                                .pointerInput(Unit) {
                                    detectTransformGestures { _, drag, pinch, _ ->
                                        zoom = (zoom * pinch).coerceIn(1f, 8f)
                                        panX -= drag.x / (size.width * zoom); panY -= drag.y / (size.height * zoom)
                                        clamp()
                                    }
                                }
                                .semantics { contentDescription = "$label page" },
                        ) {
                            bitmap?.let {
                                Image(
                                    it, null, contentScale = ContentScale.FillWidth, alignment = Alignment.TopStart,
                                    modifier = Modifier.fillMaxSize().graphicsLayer {
                                        transformOrigin = TransformOrigin(0f, 0f)
                                        scaleX = zoom; scaleY = zoom
                                        translationX = -panX * size.width * zoom; translationY = -panY * size.height * zoom
                                    },
                                )
                            }
                        }
                        Text(label, style = ForgeType.Small, color = c.text2, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            Text(
                "Page ${page + 1} of ${data.pageCount} · pinch or drag, both move together",
                style = ForgeType.Small, color = c.text2, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            if (data.pageCount > 1) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Stepper(page + 1, 1..data.pageCount, { page = it - 1 }, "Page")
            }
            Spacer(Modifier.height(8.dp))
            ForgeButton("Keep this one", onKeep, Modifier.fillMaxWidth(), icon = ForgeIcons.Check)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ForgeButton("Try stronger", onStronger, Modifier.weight(1f), secondary = true, enabled = data.step < PdfCompressor.FIT_STEPS.lastIndex)
                ForgeButton("Go sharper", onSharper, Modifier.weight(1f), secondary = true, enabled = data.step > 0)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
