package com.namanbansal.forge.ui

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.namanbansal.forge.ForgeApp
import com.namanbansal.forge.core.FakeMediaProvider
import com.namanbansal.forge.core.FormFixtures
import com.namanbansal.forge.core.ImageFixtures
import com.namanbansal.forge.core.PdfBoxRasterizer
import com.namanbansal.forge.core.PdfFixtures
import com.namanbansal.forge.core.PickedFile
import com.namanbansal.forge.core.RenderProbe
import com.namanbansal.forge.core.pdf.PdfMeta
import com.namanbansal.forge.core.pdf.PdfMetadataEditor
import com.namanbansal.forge.core.pdf.PdfOps
import com.namanbansal.forge.core.pdf.codec.NativePdf
import com.namanbansal.forge.tools.ToolRegistry
import com.namanbansal.forge.ui.theme.ForgeTheme
import com.namanbansal.forge.ui.toolkit.LocalForgeSnackbar
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionJavaScript
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The old Flatten / Repair / Sanitise / Grayscale / Optimise entry points, through the real tool route, to the saved file. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EntryPointsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private lateinit var media: FakeMediaProvider

    @Before fun init() {
        PDFBoxResourceLoader.init(app)
        PdfBoxRasterizer.install()
        media = Robolectric.setupContentProvider(FakeMediaProvider::class.java, "media")
        media.dir = tmp.newFolder("media")
    }

    @After fun done() { PdfBoxRasterizer.uninstall() }

    private fun pump(until: () -> Boolean) {
        val end = System.currentTimeMillis() + 90_000
        while (!until() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); compose.waitForIdle(); Thread.sleep(20)
        }
        assertTrue("condition not reached in time", until())
    }

    /** Opens [code] as the file-actions sheet does, checks [before], presses [button] and returns the saved PDF and its name. */
    private fun run(code: String, input: File, button: String, before: () -> Unit = {}): Pair<File, String> {
        val file = PickedFile(Uri.fromFile(input), input.name, input.length(), "application/pdf")
        (app as ForgeApp).pendingFiles.put(ToolRegistry.route(code), listOf(file))
        compose.setContent {
            ForgeTheme {
                CompositionLocalProvider(LocalForgeSnackbar provides remember { SnackbarHostState() }) {
                    ToolDestination(code, emptyList(), {}, { _, _ -> }, {})
                }
            }
        }
        val action = hasText(button) and hasClickAction() and isEnabled()
        pump { compose.onAllNodes(action).fetchSemanticsNodes().isNotEmpty() }
        before()
        compose.onNode(action).performClick()
        fun saved() = media.rows.values.firstOrNull { it.values.getAsInteger("is_pending") != 1 && it.file.length() > 0 }
        pump { saved() != null }
        val row = saved()!!
        return row.file to row.values.getAsString("_display_name")
    }

    private fun on(label: String) = compose.onNode(hasText(label) and isToggleable()).assertIsOn()

    @Test fun grayscaleEntry() {
        val (out, name) = run("P10", ImageFixtures.imagePdf(tmp.newFile("c.pdf"), pages = 1, px = 300), "Grayscale and compress") { on("Black and white") }
        assertTrue(name, name.contains("grayscale"))
        val p = RenderProbe.pixel(RenderProbe.render(out), 420f / 595f, (842f - 675f) / 842f)
        assertTrue(Math.abs(RenderProbe.r(p) - RenderProbe.g(p)) <= 2 && Math.abs(RenderProbe.g(p) - RenderProbe.b(p)) <= 2)
    }

    @Test fun flattenEntryBakesAFilledForm() {
        val form = FormFixtures.acroForm(tmp.newFile("fm.pdf"))
        val filled = tmp.newFile("filled.pdf")
        PdfOps.load(form).use { it.documentCatalog.acroForm.getField("person.name").setValue("Asha Rao"); it.save(filled) }
        val (out, name) = run("P11", filled, "Flatten and compress") { on("Flatten forms and notes") }
        assertTrue(name, name.contains("flattened"))
        PdfOps.load(out).use { assertTrue(it.documentCatalog.acroForm?.fields.isNullOrEmpty()) }
        assertTrue(RenderProbe.text(out).contains("Asha Rao"))
    }

    @Test fun sanitiseEntry() {
        val f = tmp.newFile("dirty.pdf")
        PDDocument().use { d ->
            d.addPage(PDPage()); d.documentCatalog.openAction = PDActionJavaScript("app.alert(1)")
            PdfMetadataEditor.write(d, PdfMeta(title = "Private title")); d.save(f)
        }
        val (out, name) = run("P13", f, "Sanitise and compress") { on("Sanitise") }
        assertTrue(name, name.contains("sanitised"))
        val raw = String(out.readBytes(), Charsets.ISO_8859_1)
        assertFalse(raw.contains("app.alert")); assertFalse(raw.contains("Private title"))
        PdfOps.load(out).use { assertTrue(it.documentCatalog.openAction == null) }
    }

    @Test fun repairEntryRecoversADamagedFile() {
        val good = PdfFixtures.withText(tmp.newFile("g.pdf"), 3)
        val cut = tmp.newFile("cut.pdf").apply { writeBytes(good.readBytes().let { it.copyOf((it.size * 0.9).toInt()) }) }
        val (out, name) = run("P12", cut, "Repair")
        assertTrue(name, name.contains("repaired"))
        val raw = String(out.readBytes(), Charsets.ISO_8859_1)
        assertTrue(raw.contains("%%EOF") && raw.contains("startxref"))
        PdfOps.load(out).use { assertTrue(it.numberOfPages >= 1) }
    }

    @Test fun optimiseEntryLinearises() {
        val (out, name) = run("P14", PdfFixtures.withText(tmp.newFile("o.pdf"), 3), "Optimise")
        assertTrue(name, name.contains("optimised"))
        assertTrue(String(out.readBytes().copyOf(1024), Charsets.ISO_8859_1).contains("/Linearized"))
        PdfOps.load(out).use { assertEquals(3, it.numberOfPages) }
        assertTrue(RenderProbe.text(out).contains("Page 3"))
    }

    @Test fun aMissingNativeLibraryIsNotACrash() {
        assertFalse(NativePdf.load("/nowhere/libforgepdf.so"))
        assertFalse(NativePdf.load(null)) // nothing on the host's library path: UnsatisfiedLinkError, caught
    }
}
