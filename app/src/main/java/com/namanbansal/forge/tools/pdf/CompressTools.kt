package com.namanbansal.forge.tools.pdf

import android.app.Application
import android.net.Uri
import com.namanbansal.forge.core.pdf.CompressLevel
import com.namanbansal.forge.core.pdf.codec.QpdfOptimizer
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.namanbansal.forge.core.RunScope
import com.namanbansal.forge.core.ToolException
import com.namanbansal.forge.core.ToolOutcome
import com.namanbansal.forge.core.formatBytes
import com.namanbansal.forge.core.pdf.CompressOptions
import com.namanbansal.forge.core.pdf.PdfCompressor
import com.namanbansal.forge.core.pdf.PdfGrayscale
import com.namanbansal.forge.core.pdf.PdfLoader
import com.namanbansal.forge.core.pdf.PdfOps
import com.namanbansal.forge.core.pdf.PdfSource
import com.namanbansal.forge.core.pdf.PdfToolViewModel
import com.namanbansal.forge.core.pdf.PdfTransformViewModel
import com.namanbansal.forge.core.pdf.TransformCtx
import com.namanbansal.forge.tools.ToolHost
import com.namanbansal.forge.ui.components.InfoNote
import com.namanbansal.forge.ui.toolkit.LivePreview
import com.namanbansal.forge.ui.toolkit.PdfToolScreen
import com.namanbansal.forge.ui.toolkit.PreviewPageRow
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * P9 Compress & clean. One tap gives the balanced result; the size is estimated before running. "Fit under" searches for
 * the gentlest settings under a limit. After a run the result is compared side by side and can be pushed either way.
 */
class CompressViewModel(application: Application, saved: SavedStateHandle) : PdfToolViewModel(application, saved) {
    override val toolCode = "P9"

    private val levelState = persistedInt("compress.level", CompressLevel.BALANCED.ordinal)
    private val targetState = persistedInt("compress.targetKb", 0)
    /** Set by "Try stronger" / "Go sharper": an explicit [PdfCompressor.FIT_STEPS] index, -1 = from level or target. */
    private val stepState = persistedInt("compress.step", -1)
    private val dpiState = persistedInt("compress.dpi", 0)
    private val grayState = persistedBool("compress.gray", false)
    private val hiddenState = persistedBool("compress.hidden", true)
    private val stripState = persistedBool("compress.strip", false)
    private val flattenState = persistedBool("compress.flatten", false)
    private val sanitiseState = persistedBool("compress.sanitise", false)
    private val repairState = persistedBool("compress.repair", false)
    val level: StateFlow<Int> = levelState.flow
    val targetKb: StateFlow<Int> = targetState.flow
    val dpi: StateFlow<Int> = dpiState.flow
    val gray: StateFlow<Boolean> = grayState.flow
    val removeHidden: StateFlow<Boolean> = hiddenState.flow
    val strip: StateFlow<Boolean> = stripState.flow
    val flatten: StateFlow<Boolean> = flattenState.flow
    val sanitise: StateFlow<Boolean> = sanitiseState.flow
    val repair: StateFlow<Boolean> = repairState.flow

    sealed interface Est {
        data object Working : Est
        /** [fits] is false when a target size cannot be reached even at the smallest readable setting. */
        class Ready(val originalBytes: Long, val estimatedBytes: Long, val images: Int, val step: Int, val fits: Boolean = true) : Est
        data object Failed : Est
    }

    /** The files behind the before/after screen; [step] is the strength used. */
    class Compare(val before: File, val after: File, val originalBytes: Long, val bytes: Long, val pageCount: Int, val step: Int)

    private val _estimate = MutableStateFlow<Est>(Est.Working)
    val estimate: StateFlow<Est> = _estimate.asStateFlow()
    private val _compare = MutableStateFlow<Compare?>(null)
    val compare: StateFlow<Compare?> = _compare.asStateFlow()
    private val _signed = MutableStateFlow(false)
    val signed: StateFlow<Boolean> = _signed.asStateFlow()
    private var estJob: Job? = null
    private var lastOutput: Uri? = null
    private var splitting = false
    /** The entry point this screen was opened from (P10, P11, P13 preselect their option; anything else is plain Compress). */
    private val entryState get() = saved.get<String>(KEY_ENTRY) ?: toolCode

    /** Called by the screen before files arrive; new files get the entry's option switched on. */
    fun enter(entry: String) {
        if (saved.get<String>(KEY_ENTRY) == entry) return
        saved[KEY_ENTRY] = entry
        if (source.value != null) { preselect(); refresh() }
    }

    private fun preselect() {
        when (entryState) {
            "P10" -> grayState.value = true
            "P11" -> flattenState.value = true
            "P13" -> sanitiseState.value = true
        }
    }

    private val workDir get() = File(app.cacheDir, PdfLoader.WORK_DIR).apply { mkdirs() }
    private val originalBytes get() = inputs.value.firstOrNull()?.size?.takeIf { it > 0 } ?: source.value?.file?.length() ?: 0L

    fun options(): CompressOptions {
        val step = stepState.value
        val strength = if (step >= 0) PdfCompressor.FIT_STEPS[step] else CompressLevel.entries[levelState.value.coerceIn(0, 2)].strength
        return CompressOptions(
            strength, dpiState.value.takeIf { it > 0 }, grayState.value, hiddenState.value, stripState.value,
            flattenState.value, sanitiseState.value, repairState.value,
        )
    }

    fun setLevel(i: Int) { levelState.value = i; targetState.value = 0; stepState.value = -1; refresh() }
    /** Picks a size limit in KB; choosing the current one again turns it off. */
    fun setTarget(kb: Int) { targetState.value = if (targetState.value == kb) 0 else kb.coerceAtLeast(0); stepState.value = -1; refresh() }
    fun setDpi(v: Int) { dpiState.value = v; stepState.value = -1; refresh() }
    fun setGray(v: Boolean) { grayState.value = v; refresh() }
    fun setRemoveHidden(v: Boolean) { hiddenState.value = v; refresh() }
    fun setStrip(v: Boolean) { stripState.value = v; refresh() }
    fun setFlatten(v: Boolean) { flattenState.value = v; refresh() }
    fun setSanitise(v: Boolean) { sanitiseState.value = v; refresh() }
    fun setRepair(v: Boolean) { repairState.value = v; refresh() }

    override fun onPdfReady(source: PdfSource) {
        viewModelScope.launch { _signed.value = withContext(Dispatchers.IO) { PdfCompressor.isSigned(source.file) } }
        if (!stateRestored) preselect()
        refresh()
    }

    override fun onInputsReset() {
        estJob?.cancel()
        clearCompare()
        lastOutput = null
        _signed.value = false
        _estimate.value = Est.Working
        super.onInputsReset()
    }

    private fun refresh() {
        val src = source.value ?: return
        val o = options()
        val original = originalBytes
        val target = targetState.value * 1024L
        estJob?.cancel()
        _estimate.value = Est.Working
        estJob = viewModelScope.launch {
            delay(350)
            _estimate.value = withContext(Dispatchers.IO) {
                val ctx = currentCoroutineContext()
                val tc = TransformCtx({ ctx.ensureActive() }, {})
                try {
                    if (target > 0) {
                        val fit = PdfCompressor.estimateFit(src.file, original, o, target, tc)
                        Est.Ready(original, fit.bytes, 1, fit.step, fit.fits)
                    } else {
                        val e = PdfCompressor.estimate(src.file, original, o, ctx = tc)
                        Est.Ready(original, e.estimatedBytes, e.images, stepOf(o))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    Est.Failed
                }
            }
        }
    }

    private fun stepOf(o: CompressOptions) = PdfCompressor.FIT_STEPS.indexOf(o.strength).coerceAtLeast(0)

    /** "Try stronger" (+1) and "Go sharper" (-1) from the compare screen. */
    fun rerun(delta: Int) {
        val c = _compare.value ?: return
        stepState.value = (c.step + delta).coerceIn(0, PdfCompressor.FIT_STEPS.lastIndex)
        targetState.value = 0
        dpiState.value = 0
        clearCompare()
        backToOptions()
        start()
    }

    /** "Keep this one": on to the usual result screen. */
    fun keep() = clearCompare()

    /** Cuts the compressed document into parts that each fit the chosen size. */
    fun split() {
        if (targetState.value <= 0) return
        splitting = true
        start()
    }

    private fun clearCompare() {
        _compare.value?.let { it.after.delete(); if (it.before != source.value?.file) it.before.delete() }
        _compare.value = null
    }

    override suspend fun execute(scope: RunScope): ToolOutcome {
        val src = source.value ?: throw ToolException("Open a PDF first.")
        val split = splitting.also { splitting = false }
        estJob?.cancel()
        val step = stepState.value
        val target = if (step >= 0) 0L else targetState.value * 1024L
        val o = options()
        val original = originalBytes
        val tmp = File(workDir, "cmp-${UUID.randomUUID()}.pdf")
        try {
            val ctx = currentCoroutineContext()
            val tc = TransformCtx({ ctx.ensureActive() }, { scope.progress(it * 0.9f) })
            if (split) return splitInto(scope, src, o, target, tc, tmp)
            var fits = true
            var usedStep = stepOf(o)
            val result = withContext(Dispatchers.IO) {
                if (target > 0) {
                    val (r, fit) = PdfCompressor.compressToFit(src.file, tmp, o, target, src.protection, original, tc)
                    fits = fit.fits
                    usedStep = fit.step
                    r
                } else PdfCompressor.compressFile(src.file, tmp, o, src.protection, original, tc)
            }
            val (action, headline) = when {
                entryState == "P10" && o.gray -> "grayscale" to "Converted to grayscale"
                entryState == "P11" && o.flatten -> "flattened" to "Flattened"
                entryState == "P13" && o.sanitise -> "sanitised" to "Sanitised"
                else -> "compressed" to "Compressed"
            }
            val saved = scope.save(action, "pdf", "application/pdf") { out ->
                withContext(Dispatchers.IO) {
                    // A kept original is copied byte for byte from the picked file, password and all.
                    val picked = if (result.keptOriginal) runCatching { app.contentResolver.openInputStream(inputs.value.first().uri) }.getOrNull() else null
                    (picked ?: tmp.inputStream()).use { it.copyTo(out) }
                }
            }
            replaceLast(saved.uri)
            if (!result.keptOriginal) {
                _compare.value = withContext(Dispatchers.IO) { compareFiles(src, tmp, original, result.bytes, usedStep) }
            }
            scope.progress(1f)
            if (result.keptOriginal) return ToolOutcome(saved, "Already compact", "Compressing would have made this file larger, so the original was kept unchanged.")
            val detail = buildList {
                add("${formatBytes(original)} to ${formatBytes(result.bytes)}")
                val n = result.stats.recompressed
                if (n > 0) add("$n ${if (n == 1) "picture" else "pictures"} recompressed")
                val d = result.stats.deduped
                if (d > 0) add("$d duplicate ${if (d == 1) "item" else "items"} merged")
                if (!fits) add("this is the smallest that stays readable")
                addAll(result.notes)
            }.joinToString(" · ")
            return ToolOutcome(saved, headline, detail)
        } finally {
            tmp.delete()
        }
    }

    private suspend fun splitInto(
        scope: RunScope, src: PdfSource, o: CompressOptions, target: Long, tc: TransformCtx, tmp: File,
    ): ToolOutcome {
        val parts = withContext(Dispatchers.IO) {
            // Unencrypted while cutting; each part gets the password back below.
            PdfCompressor.compressFile(src.file, tmp, o.copy(strength = PdfCompressor.FIT_STEPS.last(), dpi = null), ctx = tc)
            PdfCompressor.splitUnder(tmp, target, workDir, tc)
        } ?: throw ToolException("One page alone is bigger than ${formatBytes(target)}, so splitting can't get there.")
        try {
            val outputs = parts.mapIndexed { i, part ->
                scope.save("part${i + 1}", "pdf", "application/pdf") { out ->
                    withContext(Dispatchers.IO) {
                        val p = src.protection
                        if (p == null) part.inputStream().use { it.copyTo(out) }
                        else PdfOps.load(part).use { d -> p.applyTo(d); d.save(out) }
                    }
                }
            }
            return ToolOutcome(outputs.first(), "Split into ${outputs.size} parts", "Each under ${formatBytes(target)}", outputs)
        } finally {
            parts.forEach { it.delete() }
        }
    }

    /** A second attempt replaces the first one instead of piling up files. */
    private suspend fun replaceLast(new: Uri) {
        val old = lastOutput
        lastOutput = new
        if (old != null && old != new) withContext(Dispatchers.IO) {
            runCatching { saver.delete(old) }
            runCatching { app.recents.remove(old.toString()) }
        }
    }

    private fun compareFiles(src: PdfSource, output: File, original: Long, bytes: Long, step: Int): Compare? = runCatching {
        val after = File(workDir, "cmp-view-${UUID.randomUUID()}.pdf")
        val p = src.protection
        if (p == null) output.copyTo(after, overwrite = true)
        else PDDocument.load(output, p.userPassword).use { it.isAllSecurityToBeRemoved = true; it.save(after) }
        Compare(src.file, after, original, bytes, src.pageCount, step)
    }.getOrNull()
}

private const val KEY_ENTRY = "compress.entry"

/** P10 Grayscale. */
class GrayscaleViewModel(application: Application, saved: SavedStateHandle) : PdfTransformViewModel(application, saved) {
    override val toolCode = "P10"
    override val action = "grayscale"
    override val headline get() = "Converted to grayscale"
    private val pageState = persistedInt("gray.page", 0)
    val page: StateFlow<Int> = pageState.flow
    fun setPage(p: Int) { pageState.value = p }
    suspend fun preview(widthPx: Int, p: Int) = previewPage(p, widthPx) { PdfGrayscale.convert(it, pages = setOf(p)) }

    override fun transform(doc: PDDocument, source: PdfSource, ctx: TransformCtx): String {
        val (stats, ops) = PdfGrayscale.convert(doc, ctx = ctx)
        return "${stats.recompressed} ${if (stats.recompressed == 1) "picture" else "pictures"} and $ops colour ${if (ops == 1) "setting" else "settings"} converted"
    }
}

@Composable
fun GrayscaleScreen(host: ToolHost, vm: GrayscaleViewModel = viewModel()) {
    val page by vm.page.collectAsStateWithLifecycle()
    PdfToolScreen(host, vm, "Choose a PDF to convert", "Convert to grayscale") { s, _ ->
        PreviewPageRow(page.coerceIn(0, s.pageCount - 1), s.pageCount, vm::setPage)
        LivePreview(key = page, description = "Grayscale preview") { vm.preview(700, page.coerceIn(0, s.pageCount - 1)) }
        InfoNote("Pictures and colours in text, lines and fills become gray. Patterns and gradients keep their colour.", Modifier.padding(top = 12.dp))
    }
}

/** P14 Optimise / fast web view: lossless tidy, then qpdf rewrites with object streams and real linearisation. */
class OptimiseViewModel(application: Application, saved: SavedStateHandle) : PdfToolViewModel(application, saved) {
    override val toolCode = "P14"

    override suspend fun execute(scope: RunScope): ToolOutcome {
        val src = source.value ?: throw ToolException("Open a PDF first.")
        val dir = File(app.cacheDir, PdfLoader.WORK_DIR).apply { mkdirs() }
        val tidy = File(dir, "opt-${UUID.randomUUID()}.pdf")
        val web = File(dir, "web-${UUID.randomUUID()}.pdf")
        try {
            var linear = false
            var streams = 0
            withContext(Dispatchers.IO) {
                PdfOps.load(src.file).use { doc ->
                    streams = PdfCompressor.compressStreams(doc)
                    src.protection?.applyTo(doc)
                    doc.save(tidy)
                }
                scope.progress(0.6f)
                linear = runCatching { QpdfOptimizer.optimize(tidy.path, web.path, linearize = true, password = src.protection?.userPassword.orEmpty()) }.getOrDefault(false)
            }
            val saved = scope.save("optimised", "pdf", "application/pdf") { out ->
                withContext(Dispatchers.IO) { (if (linear) web else tidy).inputStream().use { it.copyTo(out) } }
            }
            scope.progress(1f)
            val detail = if (linear) "Ready for fast web view (linearised), with object streams"
            else "$streams ${if (streams == 1) "stream" else "streams"} compressed and structure rewritten; fast web view isn't available for this file"
            return ToolOutcome(saved, "Optimised", detail)
        } finally {
            tidy.delete(); web.delete()
        }
    }
}

@Composable
fun OptimiseScreen(host: ToolHost, vm: OptimiseViewModel = viewModel()) {
    PdfToolScreen(host, vm, "Choose a PDF to optimise", "Optimise") { _, _ ->
        InfoNote("Rewrites the file for fast web view: the first page shows before the whole file has downloaded.")
        InfoNote("Nothing visible changes. To make the file much smaller, use Compress.", Modifier.padding(top = 8.dp))
    }
}
