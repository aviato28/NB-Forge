package com.namanbansal.forge.tools

/** A search hit: [nameMatches] are character indices in [ToolDef.name] to highlight. */
data class SearchHit(val tool: ToolDef, val score: Int, val nameMatches: Set<Int>)

/**
 * Small "fuzzy-ish" matcher. Every whitespace-separated token must match somewhere
 * (name substring > code > keyword > category > description > in-order subsequence of the name).
 */
object ToolSearch {

    /** Plain words people use, mapped to the tools that do it, best first. */
    private val SYNONYMS: List<Pair<List<String>, List<String>>> = listOf(
        listOf("make smaller", "smaller", "make it smaller", "too big", "reduce size") to listOf("P9", "I2", "V2"),
        listOf("join", "put together", "stick together", "combine") to listOf("P1", "I9"),
        listOf("shrink video", "video smaller", "smaller video") to listOf("V2"),
        listOf("shrink photo", "photo smaller", "smaller photo", "smaller image") to listOf("I2"),
        listOf("take out pages", "remove pages", "delete page") to listOf("P3"),
        listOf("sign", "signature") to listOf("P27"),
        listOf("remove password", "unlock") to listOf("P30"),
        listOf("remove sound", "no sound", "mute") to listOf("V9"),
        listOf("cut out", "remove background") to listOf("I4"),
        listOf("make pdf", "photo to pdf", "image to pdf") to listOf("P32"),
        listOf("scan qr", "read qr") to listOf("D8"),
        listOf("flashlight", "torch") to listOf("D6"),
    )

    private val FRIENDLY: Map<String, String> = mapOf(
        "P9" to "Make PDF smaller", "I2" to "Make photo smaller", "V2" to "Make video smaller", "P1" to "Join PDFs",
        "P27" to "Sign a PDF", "V9" to "Remove the sound", "I4" to "Remove the background", "P32" to "Photos to PDF",
    )

    /** The name shown in search: what it does, in plain words, where the tool name alone is vague. */
    fun friendlyName(tool: ToolDef): String = FRIENDLY[tool.code] ?: tool.shortLabel

    fun search(query: String, tools: List<ToolDef> = ToolRegistry.all): List<SearchHit> {
        val text = query.trim().lowercase().replace(Regex("\\s+"), " ")
        val tokens = text.split(" ").filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        val wanted = SYNONYMS.filter { (words, _) -> words.any { it == text || (text.length >= 4 && it.startsWith(text)) } }.flatMap { it.second }.distinct()
        val byWords = wanted.mapIndexedNotNull { i, code -> tools.firstOrNull { it.code == code }?.let { SearchHit(it, 1000 - i, emptySet()) } }
        val typed = tools.filter { t -> byWords.none { it.tool.code == t.code } }.mapNotNull { match(it, tokens) }
            .sortedWith(compareByDescending<SearchHit> { it.score }.thenBy { it.tool.name.length })
        return byWords + typed
    }

    private fun match(tool: ToolDef, tokens: List<String>): SearchHit? {
        val name = tool.name.lowercase()
        val highlights = mutableSetOf<Int>()
        var total = 0
        for (t in tokens) {
            val idx = name.indexOf(t)
            val score = when {
                idx >= 0 -> {
                    (idx until idx + t.length).forEach { highlights += it }
                    val wordStart = idx == 0 || !name[idx - 1].isLetterOrDigit()
                    (if (idx == 0) 100 else if (wordStart) 90 else 70) + t.length
                }
                tool.code.equals(t, ignoreCase = true) -> 95
                tool.keywords.any { it.lowercase().startsWith(t) } -> 60
                tool.keywords.any { it.lowercase().contains(t) } -> 50
                tool.category.title.lowercase().startsWith(t) || tool.group.lowercase().startsWith(t) -> 40
                tool.description.lowercase().contains(t) -> 25
                else -> subsequence(name, t)?.let { positions ->
                    highlights += positions
                    10
                } ?: return null
            }
            total += score
        }
        return SearchHit(tool, total, highlights)
    }

    /**
     * Indices of [needle] chars appearing in order in [hay], or null. Typo-tolerance only: needs >= 4 chars and the
     * letters must sit close together, otherwise short queries ("rot") match unrelated names ("Currency converter").
     */
    private fun subsequence(hay: String, needle: String): List<Int>? {
        if (needle.length < 4) return null
        val out = ArrayList<Int>(needle.length)
        var from = 0
        for (ch in needle) {
            val i = hay.indexOf(ch, from)
            if (i < 0) return null
            out += i
            from = i + 1
        }
        if (out.last() - out.first() + 1 > needle.length + 3) return null
        return out
    }
}
