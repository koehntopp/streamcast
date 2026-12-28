package de.koehntopp.streamcast.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.StringReader
import java.time.Instant

/**
 * Tests run on the JVM against kxml2 directly, the same parser Android's
 * XmlPullParserFactory hands out, with namespace processing off — so
 * [org.xmlpull.v1.XmlPullParser.name] reports qualified names, exactly like
 * the production code expects.
 */
class RssParserTest {

    private fun parse(xml: String): ParsedFeed =
        RssParser.parse(xml, KXmlParser().apply { setInput(StringReader(xml)) })

    @Test
    fun `one-arg parse feeds the xml into a factory parser`() {
        // Regression: the factory parser used to get no input, so every
        // subscribe() threw "No Input specified" and reported NotAFeed.
        val feed = RssParser.parse(
            """
            <?xml version="1.0"?>
            <rss version="2.0">
              <channel>
                <title>Factory Show</title>
                <item>
                  <guid>g1</guid>
                  <enclosure url="https://example.com/a.mp3" type="audio/mpeg"/>
                </item>
              </channel>
            </rss>
            """.trimIndent()
        )
        assertEquals("Factory Show", feed.show.title)
        assertEquals("https://example.com/a.mp3", feed.episodes.single().audioUrl)
    }

    @Test
    fun `parses an RSS 2 0 show with itunes metadata and inline chapters`() {
        val feed = parse(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"
                 xmlns:psc="http://podlove.org/simple-chapters/">
              <channel>
                <title>Test Show</title>
                <itunes:image href="https://example.com/art.jpg"/>
                <item>
                  <title>Episode One</title>
                  <guid>ep-1</guid>
                  <pubDate>Mon, 01 Sep 2025 08:00:00 +0000</pubDate>
                  <description>First episode</description>
                  <enclosure url="https://example.com/ep1.mp3" type="audio/mpeg" length="123"/>
                  <itunes:duration>01:02:03</itunes:duration>
                  <podcast:chapters url="https://example.com/ep1-chapters.json"/>
                  <psc:chapters>
                    <psc:chapter start="0:00:00" title="Intro"/>
                    <psc:chapter start="0:01:30" title="Main"/>
                  </psc:chapters>
                </item>
              </channel>
            </rss>
            """.trimIndent()
        )
        assertEquals("Test Show", feed.show.title)
        assertEquals("https://example.com/art.jpg", feed.show.artworkUrl)

        val ep = feed.episodes.single()
        assertEquals("ep-1", ep.id)
        assertEquals("Episode One", ep.title)
        assertEquals(Instant.parse("2025-09-01T08:00:00Z").toEpochMilli(), ep.publishedAt)
        assertEquals("https://example.com/ep1.mp3", ep.audioUrl)
        assertEquals("audio/mpeg", ep.mimeType)
        assertEquals(3_723_000L, ep.durationMs)
        assertEquals("First episode", ep.description)
        assertEquals("https://example.com/ep1-chapters.json", ep.chaptersUrl)
        assertEquals(2, ep.inlineChapters.size)
        assertEquals(0L, ep.inlineChapters[0].startMs)
        assertEquals("Intro", ep.inlineChapters[0].title)
        assertEquals(90_000L, ep.inlineChapters[1].startMs)
        assertEquals("Main", ep.inlineChapters[1].title)
    }

    @Test
    fun `drops episodes without audio and falls back to link as id`() {
        val feed = parse(
            """
            <?xml version="1.0"?>
            <rss version="2.0">
              <channel>
                <title>Show</title>
                <item>
                  <title>No audio</title>
                  <guid>ep-x</guid>
                </item>
                <item>
                  <title>Web episode</title>
                  <link>https://example.com/ep3</link>
                  <link rel="enclosure" href="https://example.com/ep3.mp3" type="audio/mpeg"/>
                </item>
              </channel>
            </rss>
            """.trimIndent()
        )
        assertEquals(1, feed.episodes.size)
        val ep = feed.episodes.single()
        assertEquals("https://example.com/ep3", ep.id) // no guid: the page link is the key
        assertEquals("Web episode", ep.title)
        assertEquals("https://example.com/ep3.mp3", ep.audioUrl)
        assertEquals(0L, ep.publishedAt)
        assertNull(ep.description)
    }

    @Test
    fun `parses an atom feed`() {
        val feed = parse(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Atom Show</title>
              <entry>
                <title>Atom Ep</title>
                <id>atom-1</id>
                <updated>2025-09-02T10:00:00Z</updated>
                <summary>Summary text</summary>
                <link rel="enclosure" href="https://example.com/a.mp3" type="audio/mpeg"/>
              </entry>
            </feed>
            """.trimIndent()
        )
        assertEquals("Atom Show", feed.show.title)
        val ep = feed.episodes.single()
        assertEquals("atom-1", ep.id)
        assertEquals("Summary text", ep.description)
        assertEquals("https://example.com/a.mp3", ep.audioUrl)
        assertEquals(Instant.parse("2025-09-02T10:00:00Z").toEpochMilli(), ep.publishedAt)
    }

    @Test
    fun `reads show artwork from the channel image url`() {
        val feed = parse(
            """
            <?xml version="1.0"?>
            <rss version="2.0">
              <channel>
                <title>Image Show</title>
                <image>
                  <url>https://example.com/channel-art.jpg</url>
                </image>
              </channel>
            </rss>
            """.trimIndent()
        )
        assertEquals("https://example.com/channel-art.jpg", feed.show.artworkUrl)
    }

    @Test
    fun `reads show artwork from podcast logo`() {
        val feed = parse(
            """
            <?xml version="1.0"?>
            <rss version="2.0" xmlns:podcast="https://podcastindex.org/namespace/1.0">
              <channel>
                <title>Logo Show</title>
                <podcast:logo href="https://example.com/logo.png"/>
              </channel>
            </rss>
            """.trimIndent()
        )
        assertEquals("https://example.com/logo.png", feed.show.artworkUrl)
    }
}
