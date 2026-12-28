package de.koehntopp.streamcast.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ShowNotesTest {

    @Test
    fun `plain text keeps its line breaks`() {
        assertEquals("One<br>Two &amp; 3 < 4", ShowNotes.toHtml(" One\r\nTwo &amp; 3 < 4\n"))
    }

    @Test
    fun `html is kept but images are dropped`() {
        assertEquals(
            "<p>Hi\n<a href=\"https://a.example\">link</a></p>",
            ShowNotes.toHtml("<p>Hi\n<IMG src=\"x.png\"/><a href=\"https://a.example\">link</a></p>"),
        )
    }
}
