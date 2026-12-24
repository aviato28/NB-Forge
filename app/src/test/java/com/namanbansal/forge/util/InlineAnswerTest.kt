package com.namanbansal.forge.util

import com.namanbansal.forge.core.util.CurrencyRates
import com.namanbansal.forge.core.util.InlineAnswer
import com.namanbansal.forge.core.util.Rate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.GregorianCalendar

class InlineAnswerTest {
    private val rates = CurrencyRates(mapOf("USD" to Rate(1.0, "x", "d"), "INR" to Rate(90.0, "x", "d"), "AED" to Rate(3.6, "x", "d")), 1L)
    private val now = GregorianCalendar(2026, 11, 23, 12, 0).timeInMillis
    private fun title(q: String) = InlineAnswer.of(q, rates, now)?.title

    @Test fun money() {
        assertEquals("₹9,000.00", title("100 usd in inr"))
        assertEquals("₹2,500.00", title("100 aed"))
        assertEquals("$1.00", title("₹90 in usd"))
        assertNull(title("100 pages in pdf"))
    }

    @Test fun percent() {
        assertEquals("360", title("15% of 2400"))
        assertEquals("2,832", title("2400 + 18%"))
        assertEquals("90", title("100 minus 10 percent"))
    }

    @Test fun dates() {
        assertEquals("34 days", title("days until 26 january"))
        assertEquals("2 days", title("days until christmas"))
        assertEquals("1 day", title("days since 22nd december"))
        assertNull(title("days until 31 february"))
    }

    @Test fun sumsButNotToolNames() {
        assertEquals("14", title("2 + 3 x 4"))
        assertNull(title("merge"))
        assertNull(title("2400"))
        assertNull(title("P9"))
    }
}
