package com.namanbansal.forge.tools

import com.namanbansal.forge.core.FileKind
import com.namanbansal.forge.core.NextSuggestions
import com.namanbansal.forge.data.Pins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRegistryTest {
    @Test fun shortLabelsAreUnique() {
        val dupes = ToolRegistry.all.groupBy { it.shortLabel.lowercase() }.filterValues { it.size > 1 }
        assertTrue("Ambiguous short labels: ${dupes.mapValues { e -> e.value.map { it.code } }}", dupes.isEmpty())
    }

    @Test fun ambiguousNamesGetQualifiedLabels() {
        assertEquals("Compress PDF", ToolRegistry.get("P9")!!.shortLabel)
        assertEquals("Compress image", ToolRegistry.get("I2")!!.shortLabel)
        assertEquals("Compress video", ToolRegistry.get("V2")!!.shortLabel)
        assertEquals("Convert video", ToolRegistry.get("V3")!!.shortLabel)
        assertEquals("Trim video", ToolRegistry.get("V1")!!.shortLabel)
    }

    @Test fun defaultPinsAreUnambiguous() {
        ToolRegistry.DEFAULT_PINS.forEach { code ->
            val t = ToolRegistry.get(code)!!
            assertTrue("$code label '${t.shortLabel}' should mention what it works on or be self-evident", t.shortLabel.isNotBlank())
        }
        assertEquals(ToolRegistry.DEFAULT_PINS.size, ToolRegistry.DEFAULT_PINS.map { ToolRegistry.get(it)!!.shortLabel }.toSet().size)
    }

    @Test fun availableToolsAreEveryPdfToolExceptTheRemainingFormsConvertAndAnalyseOnes() {
        val available = ToolRegistry.all.filter { it.status == ToolStatus.Available }
        assertEquals(listOf("P1", "P2", "P3", "P4", "P5", "P6", "P7", "P8", "P9", "P10", "P11", "P12", "P13", "P14", "P15", "P16", "P17", "P18", "P19", "P20", "P21", "P22", "P23", "P24", "P25", "P27", "P29", "P30", "P31", "P32", "P40"), available.map { it.code }.filter { it.startsWith("P") })
        val deviceAndUtility = (1..10).map { "D$it" } + (1..12).map { "U$it" }
        assertEquals(deviceAndUtility.toSet(), available.map { it.code }.filter { it.startsWith("D") || it.startsWith("U") }.toSet())
        assertEquals(listOf("P1", "P2", "P3", "P4", "P5", "P6", "P7", "P8", "P9", "P10", "P11", "P12", "P13", "P14", "P15", "P16", "P17", "P18", "P19", "P20", "P21", "P22", "P23", "P24", "P25", "P27", "P29", "P30", "P31", "P40"), ToolRegistry.availableFor(setOf(FileKind.PDF)).map { it.code }.filter { it.startsWith("P") })
        assertTrue(ToolRegistry.availableFor(setOf(FileKind.IMAGE)).map { it.code }.containsAll(listOf("I1", "I2", "I3", "I4", "I5", "I12", "F1")))
        assertTrue(ToolRegistry.availableFor(emptySet()).isEmpty())
        assertEquals(listOf("F1"), ToolRegistry.availableFor(setOf(FileKind.PDF, FileKind.IMAGE)).map { it.code }) // mixed: only Zip takes both
    }

    @Test fun nextSuggestionsAreScalableAndExcludeCurrentTool() {
        val pdfAvail = ToolRegistry.all.filter { it.category == Category.PDF }.take(6).mapIndexed { i, t ->
            t.copy(status = if (i < 4) ToolStatus.Available else ToolStatus.ComingSoon)
        }
        val next = NextSuggestions.forOutput(FileKind.PDF, currentToolCode = pdfAvail[0].code, tools = pdfAvail)
        assertEquals(pdfAvail.subList(1, 4).map { it.code }, next.map { it.code })
        assertTrue(NextSuggestions.forOutput(FileKind.IMAGE, "x", pdfAvail).isEmpty())
    }

    @Test fun nextSuggestionsFollowThePreferredFlowsAndLightUpAsToolsShip() {
        fun codes(from: String) = NextSuggestions.forOutput(FileKind.PDF, from).map { it.code }
        // Merge: Compress / Watermark / Protect (the preferred flow) now exist, so they lead.
        assertEquals(listOf("P9", "P20", "P29", "P21"), codes("P1"))
        assertTrue("P1" in codes("P2"))                       // Split -> Merge
        assertEquals("P1", codes("P2").first())
        assertTrue(codes("P4").first() == "P3")               // Rotate -> Page manager
        assertTrue(codes("P40").containsAll(listOf("P3", "P1")))
        assertTrue("P4" !in codes("P4"))
        assertTrue(codes("P5").first() == "P1")
        assertEquals(listOf("P9", "P20", "P29"), NextSuggestions.forOutput(FileKind.PDF, "P1").take(3).map { it.code })
    }

    @Test fun toolCountMatchesRegistry() {
        assertTrue("unbuilt tools are hidden", ToolRegistry.all.all { it.status == ToolStatus.Available })
        assertTrue("absorbed tools leave the surface", ToolRegistry.surfaced.size < ToolRegistry.all.size - 15)
        assertEquals(ToolRegistry.all.size, ToolRegistry.all.map { it.code }.toSet().size)
    }

    @Test fun oldEntryPointsReachTheirNewHome() {
        for (code in listOf("P10", "P11", "P13")) assertEquals("P9", ToolRegistry.route(code))
        for (code in listOf("P12", "P14")) assertEquals(code, ToolRegistry.route(code))
        assertEquals("P29", ToolRegistry.route("P30"))
        assertEquals("P4", ToolRegistry.route("P4"))
        ToolRegistry.all.mapNotNull { it.parent }.forEach { assertNull("$it must be on the surface", ToolRegistry.get(it)!!.parent) }
    }

    @Test fun everyOldNameStillFindsItsTool() {
        val old = mapOf("Page manager" to "P3", "Compress" to "P9", "Grayscale" to "P10", "Flatten" to "P11", "Repair" to "P12", "Sanitise" to "P13", "Optimise" to "P14",
            "Watermark" to "P20", "Page numbers" to "P21", "Metadata" to "P23", "Bookmarks" to "P22", "Unlock" to "P30", "Protect" to "P29", "Strip EXIF" to "I5", "Base64" to "I11")
        old.forEach { (name, code) -> assertTrue("$name should find $code", ToolSearch.search(name).take(6).any { it.tool.code == code }) }
    }

    @Test fun plainWordsFindTheTool() {
        assertEquals("P9", ToolSearch.search("make smaller").first().tool.code)
        assertEquals("P1", ToolSearch.search("join").first().tool.code)
        assertEquals("V2", ToolSearch.search("shrink video").first().tool.code)
    }

    @Test fun pinRules() {
        assertEquals(listOf("a", "b", "c"), Pins.toggle(listOf("a", "b"), "c"))
        assertEquals(listOf("a"), Pins.toggle(listOf("a", "b"), "b"))
        val full = (1..ToolRegistry.MAX_PINS).map { "P$it" }
        assertNull("9th pin must be refused", Pins.toggle(full, "P20"))
        assertEquals(full - "P3", Pins.toggle(full, "P3"))
    }

    @Test fun pinMove() {
        val l = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), Pins.move(l, 0, 2))
        assertEquals(listOf("d", "a", "b", "c"), Pins.move(l, 3, 0))
        assertEquals(l, Pins.move(l, 1, 1))
        assertEquals(l, Pins.move(l, 9, 0))
        assertEquals(listOf("b", "c", "d", "a"), Pins.move(l, 0, 99))
        assertFalse(Pins.move(l, 0, 3) === l)
    }
}
