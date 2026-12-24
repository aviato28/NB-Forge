package com.namanbansal.forge.data

import com.namanbansal.forge.tools.ToolRegistry
import com.namanbansal.forge.tools.ToolStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinsMigrationTest {
    @Test fun newDefaultsAreMergeCompressViewerPages() {
        assertEquals(listOf("P1", "P9", "P40", "P3"), ToolRegistry.DEFAULT_PINS)
        assertTrue(ToolRegistry.DEFAULT_PINS.all { ToolRegistry.get(it)!!.status == ToolStatus.Available })
    }

    @Test fun usersStillOnTheOldDefaultsGetTheNewOnes() {
        assertEquals(ToolRegistry.DEFAULT_PINS, Pins.migrate(listOf("P9", "P1", "P43", "D1")))
    }

    @Test fun customPinsAreLeftAlone() {
        for (custom in listOf(
            listOf("P1", "P9", "I2", "D1"),
            listOf("P9", "P1", "D1"), // one removed
            emptyList(), // the user cleared everything
        )) assertEquals(custom, Pins.migrate(custom))
    }

    @Test fun pinsOfFoldedToolsFollowTheirParentWithoutDuplicates() {
        assertEquals(listOf("P9", "P3", "I5"), Pins.migrate(listOf("P11", "P9", "P4", "P5", "I6")))
        assertEquals(ToolRegistry.DEFAULT_PINS, Pins.migrate(listOf("P1", "P2", "P40", "P3")))
    }

    @Test fun instrumentsComeFromPinnedInstrumentsThenDefaults() {
        assertEquals(ToolRegistry.DEFAULT_INSTRUMENTS, Pins.instruments(null, listOf("P1")))
        assertEquals(listOf("D4", "D1", "D6", "D8"), Pins.instruments(null, listOf("D4", "P1")))
        assertEquals(listOf("U3", "D1", "D6", "D8"), Pins.instruments(listOf("U3", "P1"), listOf("D4")))
    }

    @Test fun nothingStoredStaysNothingSoTheDefaultsApply() {
        assertNull(Pins.migrate(null))
    }

    @Test fun unbuiltToolsAreHidden() {
        assertNull(ToolRegistry.get("P26"))
    }
}
