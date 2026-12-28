package de.koehntopp.streamcast.opml

import org.junit.Assert.assertEquals
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.StringReader

class OpmlTest {

    private fun parse(xml: String): List<OpmlEntry> =
        Opml.parse(xml, KXmlParser().apply { setInput(StringReader(xml)) })

    @Test
    fun `one-arg parse feeds the xml into a factory parser`() {
        // Regression: the factory parser used to get no input, so importOpml
        // always reported "not valid OPML".
        val xml = """
            <?xml version="1.0"?>
            <opml version="2.0"><body>
              <outline text="Factory" xmlUrl="https://factory.example/feed"/>
            </body></opml>
        """.trimIndent()
        assertEquals(listOf(OpmlEntry("Factory", "https://factory.example/feed")), Opml.parse(xml))
    }

    @Test
    fun `one-arg parse throws on malformed xml so import can report it`() {
        // kxml2 is lenient about unclosed tags and even about plain text, but
        // a mismatched end tag throws — importOpml catches that and reports it.
        try {
            Opml.parse("<opml><body></wrong></body></opml>")
            throw AssertionError("expected a parse failure")
        } catch (expected: org.xmlpull.v1.XmlPullParserException) {
            // expected
        }
    }

    @Test
    fun `flattens nested outlines and skips entries without a feed url`() {
        val entries = parse(
            """
            <?xml version="1.0"?>
            <opml version="2.0">
              <head><title>My subscriptions</title></head>
              <body>
                <outline text="Tech" title="Tech" type="rss" xmlUrl="https://tech.example/feed.xml"/>
                <outline text="Group" title="Group">
                  <outline text="No feed" title="No feed"/>
                  <outline title="   " xmlUrl="https://blank.example/feed"/>
                  <outline xmlUrl="https://case.example/rss" xmlURL="https://wrong.example/rss"/>
                </outline>
                <outline text="Amp &lt;stuff&gt;" xmlUrl="https://amp.example/feed?a=1&amp;b=2"/>
              </body>
            </opml>
            """.trimIndent()
        )
        assertEquals(
            listOf(
                OpmlEntry("Tech", "https://tech.example/feed.xml"),
                // Blank title falls back to the feed host.
                OpmlEntry("blank.example", "https://blank.example/feed"),
                OpmlEntry("case.example", "https://case.example/rss"),
                // Entities are decoded back on the way in.
                OpmlEntry("Amp <stuff>", "https://amp.example/feed?a=1&b=2"),
            ),
            entries,
        )
    }

    @Test
    fun `build produces opml that parses back to the same entries`() {
        val entries = listOf(
            OpmlEntry("Show & \"Stuff\"", "https://example.com/feed.xml?a=1&b=2"),
            OpmlEntry("Plain", "https://other.example/feed"),
        )
        assertEquals(entries, parse(Opml.build(entries)))
    }

    @Test
    fun `escape covers xml special characters`() {
        assertEquals("A &amp; B &lt;C&gt; &quot;D&quot;", Opml.escape("A & B <C> \"D\""))
    }

    @Test
    fun `a feed listed twice is imported once`() {
        val entries = Opml.build(
            listOf(
                OpmlEntry("Show", "https://a.example/feed"),
                OpmlEntry("Show again", "https://a.example/feed"),
                OpmlEntry("Other", "https://b.example/feed"),
            ),
        ).let { xml ->
            Opml.parse(xml, org.kxml2.io.KXmlParser().apply { setInput(java.io.StringReader(xml)) })
        }
        assertEquals(listOf("Show", "Other"), entries.map { it.title })
    }
}
