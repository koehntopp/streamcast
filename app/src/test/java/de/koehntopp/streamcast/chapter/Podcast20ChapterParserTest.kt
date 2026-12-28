package de.koehntopp.streamcast.chapter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Podcast20ChapterParserTest {

    @Test
    fun `parses numeric and string start times and sorts them`() {
        val json = """
            {"chapters": [
              {"startTime": 63.5, "title": "Main"},
              {"startTime": "1:02:03", "title": "Late"},
              {"startTime": 0, "title": "Intro"},
              {"startTime": "12.5"}
            ]}
        """.trimIndent()
        val chapters = Podcast20ChapterParser.parse(json)
        assertEquals(4, chapters.size)
        assertEquals(0L, chapters[0].startMs)
        assertEquals("Intro", chapters[0].title)
        assertEquals(12_500L, chapters[1].startMs)
        assertEquals("", chapters[1].title) // missing title stays empty
        assertEquals(63_500L, chapters[2].startMs)
        assertEquals("Main", chapters[2].title)
        assertEquals(3_723_000L, chapters[3].startMs)
    }

    @Test
    fun `garbage in, empty out`() {
        assertTrue(Podcast20ChapterParser.parse("not json").isEmpty())
        assertTrue(Podcast20ChapterParser.parse("""{"other": []}""").isEmpty())
        assertTrue(Podcast20ChapterParser.parse("""{"chapters": {}}""").isEmpty())
        assertTrue(
            Podcast20ChapterParser.parse("""{"chapters": [{"title": "no start"}]}""").isEmpty()
        )
    }
}
