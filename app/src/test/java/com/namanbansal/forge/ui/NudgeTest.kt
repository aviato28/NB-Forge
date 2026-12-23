package com.namanbansal.forge.ui

import com.namanbansal.forge.core.RecentEntry
import com.namanbansal.forge.core.RecentItem
import com.namanbansal.forge.ui.screens.Nudge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NudgeTest {
    private fun item(size: Long) = RecentItem(RecentEntry("scan.pdf", "open", size, size, 1L, "content://x/1", "application/pdf"), true)

    @Test fun oneAtATimeAndDismissible() {
        val big = Nudge.pick(listOf(item(Nudge.BIG_PDF)), emptySet())!!
        assertEquals("P9", big.code)
        assertEquals("swap", Nudge.pick(listOf(item(Nudge.BIG_PDF)), setOf(big.id))!!.id)
        assertNull(Nudge.pick(listOf(item(10)), setOf("swap")))
        assertNull(Nudge.pick(emptyList(), emptySet()))
    }
}
