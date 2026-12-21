package com.rabbithole.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ProseLengthTest {
    @Test
    fun `references, tables and footnote marks do not count as text`() {
        val html = "<html><head><title>skip me</title></head><body><p>One two<sup>[1]</sup> three.</p>" +
            "<table><tr><td>a <table><tr><td>b</td></tr></table> c</td></tr></table>" +
            "<h2 id=\"x\">Early <i>life</i></h2><p>four five</p>" +
            "<h2 id=\"References\">References</h2><ol><li>many many words here</li></ol>" +
            "<h2>Legacy</h2><p>six</p><figure><figcaption>not this</figcaption></figure></body></html>"
        // one two three + Early life + four five + Legacy + six
        assertEquals(9, ProseLength.ofHtml(html))
    }

    @Test
    fun `blocks in back matter are left out`() {
        val n = ProseLength.ofBlocks(
            listOf("(intro)", "Life", "References"),
            listOf(Triple("table", 65, 0), Triple("p", 100, 0), Triple("p", 50, 1), Triple("li", 900, 2)),
        )
        assertEquals(150, n)
    }
}
