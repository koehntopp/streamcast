package de.koehntopp.streamcast.feed

import de.koehntopp.streamcast.ui.TimeUtil
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

data class ParsedChapter(val startMs: Long, val title: String)

data class ParsedEpisode(
    val id: String,
    val title: String,
    val publishedAt: Long,
    val audioUrl: String,
    val mimeType: String?,
    val durationMs: Long,
    val description: String?,
    val artworkUrl: String?,
    val inlineChapters: List<ParsedChapter>,
    val chaptersUrl: String?,
)

data class ParsedShow(val title: String, val artworkUrl: String?)

data class ParsedFeed(val show: ParsedShow, val episodes: List<ParsedEpisode>)

/**
 * Parses RSS 2.0 and Atom podcast feeds.
 *
 * kxml2 leaves FEATURE_PROCESS_NAMESPACES off by default (as does Android's
 * XmlPullParserFactory), so [XmlPullParser.name] reports the qualified name
 * ("itunes:image", "psc:chapters", ...). Namespaced tags are matched by
 * qualified name, plain tags by local name with the prefix split off manually,
 * because the interface has no getLocalName().
 */
object RssParser {

    fun newParser(): XmlPullParser = XmlPullParserFactory.newInstance().newPullParser()

    /**
     * [parser] is a test seam; without one, a factory parser is fed [xml]
     * directly. A parser that was never given input throws on the first
     * next(), so the input must be attached here.
     */
    fun parse(xml: String, parser: XmlPullParser? = null): ParsedFeed {
        val parser = parser ?: newParser().apply { setInput(java.io.StringReader(xml)) }
        var showTitle = ""
        var showArtwork: String? = null
        val episodes = mutableListOf<ParsedEpisode>()

        var inChannelImage = false
        var current: EpisodeBuilder? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val qualified = parser.qualifiedName()
                    when {
                        qualified == "itunes:image" ->
                            if (current == null && showArtwork == null) {
                                showArtwork = parser.getAttributeValue(null, "href")
                                    ?.takeIf { it.isNotBlank() }
                            }

                        qualified == "podcast:chapters" ->
                            if (current != null) {
                                current.chaptersUrl = parser.getAttributeValue(null, "url")
                                    ?.takeIf { it.isNotBlank() }
                            }

                        qualified == "content:encoded" ->
                            if (current != null) current.offerDescription(parser.nextText())

                        qualified == "psc:chapters" ->
                            if (current != null) {
                                current.readInlineChapters(parser)
                            }

                        else -> when (parser.localName()) {
                            "channel", "feed" -> { /* container */ }
                            "image" -> if (current == null) inChannelImage = true
                            "logo" -> if (current == null && showArtwork == null) {
                                showArtwork = parser.getAttributeValue(null, "href")
                                    ?.takeIf { it.isNotBlank() }
                            }

                            "url" -> if (inChannelImage && showArtwork == null) {
                                showArtwork = parser.nextText().trim().takeIf { it.isNotEmpty() }
                            }

                            "item", "entry" -> current = EpisodeBuilder()
                            "title" -> {
                                val text = parser.nextText().trim()
                                if (current != null) current.title = text
                                else if (showTitle.isEmpty()) showTitle = text
                            }

                            "guid", "id" -> if (current != null && current.id == null) {
                                current.id = parser.nextText().trim()
                            }

                            "link" -> if (current != null) {
                                val rel = parser.getAttributeValue(null, "rel")
                                val href = parser.getAttributeValue(null, "href")
                                when {
                                    rel == "enclosure" && href != null -> {
                                        current.audioUrl = href
                                        current.mimeType = parser.getAttributeValue(null, "type")
                                    }

                                    href == null && current.link == null ->
                                        current.link = parser.nextText().trim()

                                    else -> parser.skip()
                                }
                            }

                            "pubDate", "published", "updated", "date" ->
                                if (current != null && current.publishedAt == null) {
                                    current.publishedAt =
                                        TimeUtil.parseDate(parser.nextText().trim())
                                }

                            "description", "summary" ->
                                if (current != null) current.offerDescription(parser.nextText())

                            "enclosure" -> if (current != null) {
                                current.audioUrl = parser.getAttributeValue(null, "url")
                                current.mimeType = parser.getAttributeValue(null, "type")
                            }

                            "duration" -> if (current != null) {
                                current.durationMs = TimeUtil.parseHmss(parser.nextText().trim())
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    when (parser.localName()) {
                        "image" -> inChannelImage = false
                        "item", "entry" -> {
                            current?.build()?.let { episodes += it }
                            current = null
                        }
                    }
                }
            }
            event = parser.next()
        }

        return ParsedFeed(
            show = ParsedShow(showTitle, showArtwork),
            episodes = episodes,
        )
    }

    /** Reads `<psc:chapter start=".." title=".."/>` children until the container ends. */
    private fun EpisodeBuilder.readInlineChapters(parser: XmlPullParser) {
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            event = parser.next()
            if (event == XmlPullParser.START_TAG &&
                parser.qualifiedName() == "psc:chapter"
            ) {
                val start = parser.getAttributeValue(null, "start")
                val title = parser.getAttributeValue(null, "title")
                if (start != null) {
                    inlineChapters += ParsedChapter(TimeUtil.parseHmss(start), title.orEmpty())
                }
            } else if (event == XmlPullParser.END_TAG &&
                parser.qualifiedName() == "psc:chapters"
            ) {
                return
            }
        }
    }

    /** Qualified name as the parser reports it, prefix included. */
    private fun XmlPullParser.qualifiedName(): String = name.orEmpty()

    /** Tag name with the namespace prefix split off; the interface has no getLocalName(). */
    private fun XmlPullParser.localName(): String = name.orEmpty().substringAfter(':')

    /** Skips the current element entirely. */
    private fun XmlPullParser.skip() {
        var depth = 1
        while (depth > 0) {
            when (next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    /**
     * Episodes without an audio URL are dropped rather than failing the whole
     * feed; the rest of the show still subscribes.
     */
    private class EpisodeBuilder {
        var id: String? = null
        var link: String? = null
        var title: String = ""
        var publishedAt: Long? = null
        var audioUrl: String? = null
        var mimeType: String? = null
        var durationMs: Long = 0
        var description: String? = null
        val inlineChapters = mutableListOf<ParsedChapter>()
        var chaptersUrl: String? = null

        /** Feeds repeat the text in several tags, some shortened; keep the longest. */
        fun offerDescription(text: String) {
            if (text.length > description.orEmpty().length) description = text
        }

        fun build(): ParsedEpisode? {
            val audio = audioUrl?.trim().orEmpty()
            if (audio.isEmpty()) return null
            val key = id?.takeIf { it.isNotEmpty() } ?: link?.takeIf { it.isNotEmpty() } ?: audio
            return ParsedEpisode(
                id = key,
                title = title.ifBlank { "(untitled)" },
                publishedAt = publishedAt ?: 0,
                audioUrl = audio,
                mimeType = mimeType,
                durationMs = durationMs,
                description = description?.trim()?.takeIf { it.isNotEmpty() },
                artworkUrl = null,
                inlineChapters = inlineChapters.toList(),
                chaptersUrl = chaptersUrl,
            )
        }
    }
}