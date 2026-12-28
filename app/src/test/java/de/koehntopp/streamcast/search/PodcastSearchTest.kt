package de.koehntopp.streamcast.search

import de.koehntopp.streamcast.feed.FeedFetcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastSearchTest {

    private class RecordingFetcher(var body: String = "{}") : FeedFetcher {
        val urls = mutableListOf<String>()
        override suspend fun fetch(url: String): String {
            urls += url
            return body
        }
    }

    @Test
    fun `classifies plain text as query and http urls as feed urls`() {
        assertEquals(AddInput.Query("kotlin"), AddInputClassifier.classify("kotlin"))
        // Query text is kept as typed, URL input is trimmed.
        assertEquals(AddInput.Query("   "), AddInputClassifier.classify("   "))
        assertEquals(
            AddInput.Query("ftp://example.com/feed"),
            AddInputClassifier.classify("ftp://example.com/feed"),
        )
        assertEquals(
            AddInput.FeedUrl("https://example.com/feed.xml"),
            AddInputClassifier.classify("  https://example.com/feed.xml  "),
        )
        assertEquals(
            AddInput.FeedUrl("http://EXAMPLE.com/feed"),
            AddInputClassifier.classify("http://EXAMPLE.com/feed"),
        )
    }

    @Test
    fun `search url encodes the query`() = runBlocking {
        val fetcher = RecordingFetcher()
        ItunesSearchProvider(fetcher).search("kotlin & code")
        assertEquals(
            listOf("https://itunes.apple.com/search?media=podcast&limit=25&term=kotlin+%26+code"),
            fetcher.urls,
        )
    }

    @Test
    fun `parseResults maps itunes payloads and drops feedless entries`() {
        val body = """
            {"resultCount": 3, "results": [
              {"collectionName": "Show A", "artistName": "Alice",
               "feedUrl": "https://a.example/feed", "artworkUrl100": "https://a.example/art.png"},
              {"collectionName": "No feed", "artistName": "Bob"},
              {"collectionName": "Show B", "artistName": "Carol", "feedUrl": "https://b.example/feed"}
            ]}
        """.trimIndent()
        val results = ItunesSearchProvider(RecordingFetcher()).parseResults(body)
        assertEquals(2, results.size)
        assertEquals("Show A", results[0].title)
        assertEquals("Alice", results[0].author)
        assertEquals("https://a.example/feed", results[0].feedUrl)
        assertEquals("https://a.example/art.png", results[0].artworkUrl)
        assertEquals("Show B", results[1].title)
        assertNull(results[1].artworkUrl)
    }

    @Test
    fun `parseResults upgrades small artwork to 600x600`() {
        val body = """
            {"results": [{"collectionName": "S", "feedUrl": "https://x.example/f",
                          "artworkUrl100": "https://x.example/100x100-bb.png"}]}
        """.trimIndent()
        val results = ItunesSearchProvider(RecordingFetcher()).parseResults(body)
        assertEquals("https://x.example/600x600-bb.png", results.single().artworkUrl)
    }

    @Test
    fun `parseResults is forgiving about junk`() {
        assertTrue(ItunesSearchProvider(RecordingFetcher()).parseResults("nope").isEmpty())
        assertTrue(
            ItunesSearchProvider(RecordingFetcher()).parseResults("""{"results": "x"}""").isEmpty()
        )
        assertTrue(ItunesSearchProvider(RecordingFetcher()).parseResults("{}").isEmpty())
    }
}
