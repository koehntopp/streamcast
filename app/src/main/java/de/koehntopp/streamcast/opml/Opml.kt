package de.koehntopp.streamcast.opml

import org.xmlpull.v1.XmlPullParser

data class OpmlEntry(val title: String, val feedUrl: String)

/** OPML 2.0 import/export. Parsing is pure and forgiving; export is simple. */
object Opml {

    /** Android-side convenience: builds its own pull parser and feeds it [xml]. */
    fun parse(xml: String): List<OpmlEntry> {
        val parser = org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(java.io.StringReader(xml))
        return parse(xml, parser)
    }

    fun parse(xml: String, parser: XmlPullParser): List<OpmlEntry> {
        val entries = mutableListOf<OpmlEntry>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.local() == "outline") {
                val url = parser.getAttributeValue(null, "xmlUrl")
                    ?: parser.getAttributeValue(null, "xmlURL")
                    ?: parser.getAttributeValue(null, "xmlurl")
                if (!url.isNullOrBlank()) {
                    // OPML 2.0 calls the display name "text"; some exporters
                    // write "title" instead, so accept both.
                    val title = (parser.getAttributeValue(null, "text")
                        ?: parser.getAttributeValue(null, "title"))
                        ?.trim()?.takeIf { it.isNotEmpty() }
                        ?: hostOf(url)
                    entries += OpmlEntry(title, url.trim())
                }
            }
            event = parser.next()
        }
        // The same feed is often filed under several categories.
        return entries.distinctBy { it.feedUrl }
    }

    fun build(entries: List<OpmlEntry>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<opml version="2.0">""")
        appendLine("<head>")
        appendLine("<title>StreamCast subscriptions</title>")
        appendLine("</head>")
        appendLine("<body>")
        for (entry in entries) {
            appendLine(
                """  <outline text="${escape(entry.title)}" type="rss" """ +
                    """xmlUrl="${escape(entry.feedUrl)}"/>""",
            )
        }
        appendLine("</body>")
        appendLine("</opml>")
    }

    fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun hostOf(url: String): String =
        runCatching { java.net.URL(url).host }.getOrNull() ?: url

    /** The XmlPullParser interface has no getLocalName(); split the prefix off manually. */
    private fun XmlPullParser.local(): String = name.orEmpty().substringAfter(':')
}