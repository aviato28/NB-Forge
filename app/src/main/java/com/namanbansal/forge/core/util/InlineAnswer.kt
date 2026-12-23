package com.namanbansal.forge.core.util

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/** A question typed into search and answered right there. [open] is the tool that does the same thing in full. */
data class Answer(val title: String, val detail: String, val copy: String, val open: String)

/** Pure parser for "100 usd in inr", "15% of 2400", "2400 + 18%", "days until 26 january" and plain sums. */
object InlineAnswer {
    private const val NUM = "([0-9][0-9,]*(?:\\.[0-9]+)?|\\.[0-9]+)"
    private val MONEY = Regex("^$NUM\\s*([a-z₹$€£]+)(?:\\s+(?:in|to|into|=)\\s+([a-z₹$€£]+))?$")
    private val SYMBOL_FIRST = Regex("^([₹$€£])\\s*$NUM(?:\\s+(?:in|to|into)\\s+([a-z₹$€£]+))?$")
    private val PERCENT_OF = Regex("^$NUM\\s*(?:%|percent)\\s*(?:of|on)\\s*$NUM$")
    private val PERCENT_ADD = Regex("^$NUM\\s*(\\+|-|plus|minus)\\s*$NUM\\s*(?:%|percent)$")
    private val DAYS = Regex("^(?:how many )?days?\\s+(until|till|to|since|from)\\s+(.+)$")
    private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")

    fun of(query: String, rates: CurrencyRates?, now: Long = System.currentTimeMillis()): Answer? {
        val q = query.trim().lowercase(Locale.US).removeSuffix("?").trim()
        if (q.isEmpty()) return null
        return money(q, rates) ?: percent(q) ?: days(q, now) ?: sum(q)
    }

    private fun num(s: String) = s.replace(",", "").toDoubleOrNull()

    private fun money(q: String, rates: CurrencyRates?): Answer? {
        if (rates == null) return null
        val (amountText, fromWord, toWord) = MONEY.find(q)?.destructured?.let { (a, f, t) -> Triple(a, f, t) }
            ?: SYMBOL_FIRST.find(q)?.destructured?.let { (s, a, t) -> Triple(a, s, t) }
            ?: return null
        val amount = num(amountText) ?: return null
        val from = CurrencyInfo.fromWord(fromWord) ?: return null
        val to = if (toWord.isEmpty()) (if (from == "INR") "USD" else "INR") else CurrencyInfo.fromWord(toWord) ?: return null
        val value = rates.convert(amount, from, to) ?: return null
        val text = CurrencyInfo.format(value, to)
        val rate = rates.convert(1.0, from, to) ?: return null
        val source = rates.rates[if (from == "USD") to else from]
        return Answer(
            "${CurrencyInfo.symbol(to)}$text",
            "${CurrencyInfo.format(amount, from, amount % 1.0 != 0.0)} $from · 1 $from = ${NumberText.format(rate, sig = 5)} $to" + (source?.let { " · ${it.source}, ${it.date}" } ?: ""),
            text, "U2",
        )
    }

    private fun percent(q: String): Answer? {
        PERCENT_OF.find(q)?.destructured?.let { (p, base) ->
            val v = (num(p) ?: return null) / 100 * (num(base) ?: return null)
            val t = NumberText.format(v, sig = 12)
            return Answer(t, "$p% of $base", t, "U4")
        }
        PERCENT_ADD.find(q)?.destructured?.let { (base, op, p) ->
            val b = num(base) ?: return null
            val d = b * (num(p) ?: return null) / 100
            val v = if (op == "+" || op == "plus") b + d else b - d
            val t = NumberText.format(v, sig = 12)
            return Answer(t, "$base ${if (v >= b) "plus" else "minus"} $p% (${NumberText.format(d, sig = 12)})", t, "U4")
        }
        return null
    }

    private fun days(q: String, now: Long): Answer? {
        val m = DAYS.find(q) ?: return null
        val forward = m.groupValues[1] in listOf("until", "till", "to")
        val words = m.groupValues[2].replace(Regex("(\\d+)(st|nd|rd|th)\\b"), "$1").replace(",", " ").split(Regex("\\s+")).filter { it.isNotEmpty() && it != "of" }
        val today = utcDay(now)
        var day: Int? = null
        var month: Int? = null
        var year: Int? = null
        if (words == listOf("christmas")) { day = 25; month = 11 } else if (words == listOf("new", "year")) { day = 1; month = 0 } else {
            for (w in words) {
                val n = w.toIntOrNull()
                val mi = MONTHS.indexOfFirst { w.length >= 3 && it.startsWith(w) }
                when {
                    mi >= 0 && month == null -> month = mi
                    n != null && n in 1..31 && day == null -> day = n
                    n != null && n in 1900..2200 && year == null -> year = n
                    else -> return null
                }
            }
        }
        val d = day ?: return null
        val mo = month ?: return null
        fun date(y: Int): Calendar? = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { clear(); set(y, mo, d) }.takeIf { it[Calendar.DAY_OF_MONTH] == d }
        var target = date(year ?: today[Calendar.YEAR]) ?: return null
        if (year == null) {
            val passed = target.timeInMillis < today.timeInMillis
            val future = target.timeInMillis > today.timeInMillis
            if (forward && passed) target = date(today[Calendar.YEAR] + 1) ?: return null
            if (!forward && future) target = date(today[Calendar.YEAR] - 1) ?: return null
        }
        val diff = kotlin.math.abs((target.timeInMillis - today.timeInMillis) / 86_400_000L)
        val shown = "$d ${MONTHS[mo].replaceFirstChar { it.uppercase() }} ${target[Calendar.YEAR]}"
        val title = if (diff == 1L) "1 day" else "$diff days"
        return Answer(title, "${if (forward) "until" else "since"} $shown", title, "U5")
    }

    /** Today's local date, pinned to UTC midnight so differences are whole days. */
    private fun utcDay(now: Long): Calendar {
        val local = Calendar.getInstance().apply { timeInMillis = now }
        return GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { clear(); set(local[Calendar.YEAR], local[Calendar.MONTH], local[Calendar.DAY_OF_MONTH]) }
    }

    private fun sum(q: String): Answer? {
        if (!q.matches(Regex("^[0-9 .,()+\\-*/x×÷^]+$")) || !q.contains(Regex("[0-9)]\\s*[+\\-*/x×÷^]"))) return null
        val expr = q.replace(",", "").replace('x', '×').replace('*', '×').replace('/', '÷').replace(" ", "")
        val v = try { Calc.evaluate(expr) } catch (_: Exception) { return null }
        val t = NumberText.format(v, sig = 12)
        return Answer(t, q, t, "U3")
    }
}
