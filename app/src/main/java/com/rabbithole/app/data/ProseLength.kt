package com.rabbithole.app.data

/** Section headings that end the text a reader actually reads. Same list as Morse playback. */
private val BACK_MATTER = setOf(
    "references", "see also", "notes", "external links", "further reading", "bibliography", "sources",
    "citations", "footnotes", "notes and references", "references and notes", "works cited",
    "referenser", "se även", "noter", "källor", "externa länkar", "vidare läsning", "litteratur",
)

fun isBackMatter(heading: String): Boolean = heading.trim().lowercase() in BACK_MATTER

/**
 * Words of running text in an article: no reference lists and other back matter, tables,
 * infoboxes, captions, footnote marks or scripts. Counting everything made a long article
 * look up to twice its length, and every "share read" too low.
 */
object ProseLength {
    private val HEADING = Regex("(?is)<h2\\b[^>]*>(.*?)</h2>")
    private val TAG = Regex("<[^>]*>")
    private val ENTITY = Regex("&[a-zA-Z#0-9]+;")
    private val COMMENT = Regex("(?s)<!--.*?-->")

    fun ofHtml(html: String): Int {
        val headings = HEADING.findAll(html).toList()
        val kept = StringBuilder(html.substring(0, headings.firstOrNull()?.range?.first ?: html.length))
        headings.forEachIndexed { i, h ->
            val title = plain(h.groupValues[1])
            if (isBackMatter(title)) return@forEachIndexed
            val end = headings.getOrNull(i + 1)?.range?.first ?: html.length
            kept.append(' ').append(html, h.range.first, end)
        }
        var text = COMMENT.replace(kept, " ")
        for (tag in listOf("head", "script", "style", "table", "figure", "sup", "math")) text = withoutElement(text, tag)
        return plain(text).split(Regex("\\s+")).count { w -> w.any(Char::isLetterOrDigit) }
    }

    /**
     * The same from the reading blocks logged with each visit: {"sections":[...],"blocks":[[tag,words,section]...]}.
     * Null when it holds nothing usable.
     */
    fun ofBlocks(sections: List<String>, blocks: List<Triple<String, Int, Int>>): Int? =
        blocks.filter { (tag, _, section) ->
            tag != "table" && tag != "figure" && !isBackMatter(sections.getOrElse(section) { "" })
        }.sumOf { it.second }.takeIf { it > 0 }

    private fun plain(s: CharSequence) = ENTITY.replace(TAG.replace(s, " "), " ").trim()

    /** Drops every <tag>...</tag>, nested ones included. An unclosed one is left alone. */
    private fun withoutElement(html: String, tag: String): String {
        val edge = Regex("(?i)<(/?)$tag\\b[^>]*?(/?)>")
        val out = StringBuilder()
        var depth = 0
        var from = 0
        for (m in edge.findAll(html)) {
            if (m.groupValues[2] == "/") continue // <tag/>
            if (m.groupValues[1].isEmpty()) {
                if (depth == 0) { out.append(html, from, m.range.first).append(' '); from = m.range.first }
                depth++
            } else if (depth > 0) {
                depth--
                if (depth == 0) from = m.range.last + 1
            }
        }
        return out.append(html, from, html.length).toString()
    }
}
