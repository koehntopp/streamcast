package de.koehntopp.streamcast.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class LibraryFileTest {

    private val feed = "https://a.example/feed?key=1&x=2"
    private val full = Episode(
        id = Episode.idFor(feed, "1"),
        podcastFeedUrl = feed,
        title = "Größe \"quoted\" 🎧\nline two",
        publishedAt = 1_700_000_000_000,
        audioUrl = "https://cdn.example/1.mp3",
        artworkUrl = "https://cdn.example/1.png",
        description = "<p>Text</p>",
        durationMs = 60_000,
        positionMs = 30_000,
        state = EpisodeState.IN_PROGRESS,
        chaptersUrl = "https://cdn.example/1.json",
        starred = true,
    )
    private val bare = Episode(Episode.idFor(feed, "2"), feed, "Two", 0, "https://cdn.example/2.mp3", null, null, 0)
    private val library = Library(
        listOf(Podcast(feed, "Show", null)),
        listOf(full, bare),
        listOf(Chapter(full.id, 0, 0, "Intro")),
    )

    private fun bytes(library: Library) =
        ByteArrayOutputStream().also { LibraryFile.write(library, it) }.toByteArray()

    private fun gzip(text: String) = ByteArrayOutputStream()
        .also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()

    @Test
    fun `everything survives the round trip`() {
        assertEquals(library, LibraryFile.read(bytes(library).inputStream()))
        val empty = Library(emptyList(), emptyList(), emptyList())
        assertEquals(empty, LibraryFile.read(bytes(empty).inputStream()))
    }

    /** The exact text of format 1: if this breaks, so do the files people have. */
    @Test
    fun `format 1 stays readable`() {
        val text = """{"streamcastLibrary":1,"addedLater":true,"library":{""" +
            """"podcasts":[{"feedUrl":"f","title":"Show"}],"episodes":[{"id":"f|1",""" +
            """"podcastFeedUrl":"f","title":"One","publishedAt":5,"audioUrl":"u","durationMs":9,""" +
            """"positionMs":3,"state":"LISTENED","starred":true}],""" +
            """"chapters":[{"episodeId":"f|1","position":0,"startMs":0,"title":"Intro"}]}}"""
        val expected = Library(
            listOf(Podcast("f", "Show", null)),
            listOf(Episode("f|1", "f", "One", 5, "u", null, null, 9, 3, EpisodeState.LISTENED, null, true)),
            listOf(Chapter("f|1", 0, 0, "Intro")),
        )
        assertEquals(expected, LibraryFile.read(gzip(text).inputStream()))
        val written = GZIPInputStream(bytes(expected).inputStream()).readBytes()
        assertArrayEquals(text.replace("\"addedLater\":true,", "").toByteArray(), written)
    }

    @Test
    fun `other files are refused`() {
        val good = bytes(library)
        assertThrows(IOException::class.java) { LibraryFile.read("<opml/>".byteInputStream()) }
        assertThrows(IOException::class.java) { LibraryFile.read(ByteArray(0).inputStream()) }
        assertThrows(Exception::class.java) {
            LibraryFile.read(good.copyOf(good.size / 2).inputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            LibraryFile.read(gzip("""{"some":"json"}""").inputStream())
        }
        val newer = """{"streamcastLibrary":2,"library":{"podcasts":[],"episodes":[],"chapters":[]}}"""
        assertThrows(IllegalArgumentException::class.java) { LibraryFile.read(gzip(newer).inputStream()) }
    }
}
