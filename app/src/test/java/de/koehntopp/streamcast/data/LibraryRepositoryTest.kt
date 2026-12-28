package de.koehntopp.streamcast.data

import de.koehntopp.streamcast.feed.FeedException
import de.koehntopp.streamcast.feed.FeedFetcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRepositoryTest {

    private val dao = FakeDao()
    private val fetcher = FakeFetcher()
    private val repo = LibraryRepositoryImpl(dao, fetcher)

    private val feedA = "https://a.example/feed"
    private val feedB = "https://b.example/feed"
    private val chapterFile = "https://a.example/1.json"

    private fun feed(title: String, itemExtras: String = "") =
        """
        <rss><channel><title>$title</title>
          <item><title>$title one</title><guid>1</guid>
            <enclosure url="https://cdn.example/$title.mp3"/>$itemExtras</item>
        </channel></rss>
        """.trimIndent()

    private val withChapterFile = """<podcast:chapters url="$chapterFile"/>"""

    @Test
    fun `shows using the same guid do not overwrite each other`() = runTest {
        fetcher.bodies[feedA] = feed("A")
        fetcher.bodies[feedB] = feed("B")
        repo.subscribe(feedA).getOrThrow()
        repo.subscribe(feedB).getOrThrow()
        assertEquals(setOf("A one", "B one"), dao.episodes.values.map { it.title }.toSet())
    }

    @Test
    fun `refresh keeps progress and does not fetch chapter files`() = runTest {
        fetcher.bodies[feedA] = feed("A", withChapterFile)
        repo.subscribe(feedA).getOrThrow()
        val id = Episode.idFor(feedA, "1")
        repo.updatePosition(id, 30_000)

        assertEquals(1, repo.refreshAll())
        assertEquals(30_000L, dao.episodes.getValue(id).positionMs)
        assertEquals(EpisodeState.IN_PROGRESS, dao.episodes.getValue(id).state)
        assertEquals(listOf(feedA, feedA), fetcher.requests)
    }

    @Test
    fun `chapter files load on demand and survive refreshes and failures`() = runTest {
        fetcher.bodies[feedA] = feed("A", withChapterFile)
        fetcher.bodies[chapterFile] = """{"chapters":[{"startTime":0,"title":"Intro"}]}"""
        repo.subscribe(feedA).getOrThrow()
        val id = Episode.idFor(feedA, "1")
        assertTrue(dao.chapters(id).isEmpty())

        repo.loadChapters(id)
        assertEquals(listOf("Intro"), dao.chapters(id).map { it.title })

        fetcher.bodies.remove(chapterFile)
        repo.refreshAll()
        repo.loadChapters(id)
        assertEquals(listOf("Intro"), dao.chapters(id).map { it.title })
    }

    @Test
    fun `inline chapters are stored and follow the feed`() = runTest {
        fun inline(title: String) =
            """<psc:chapters><psc:chapter start="0:00" title="$title"/></psc:chapters>"""
        fetcher.bodies[feedA] = feed("A", inline("Old"))
        repo.subscribe(feedA).getOrThrow()
        fetcher.bodies[feedA] = feed("A", inline("New"))
        repo.refreshAll()
        val id = Episode.idFor(feedA, "1")
        assertEquals(listOf("New"), dao.chapters(id).map { it.title })
    }

    @Test
    fun `a show unsubscribed during a refresh stays gone`() = runTest {
        fetcher.bodies[feedA] = feed("A")
        repo.subscribe(feedA).getOrThrow()
        fetcher.onFetch = { repo.unsubscribe(feedA) }
        repo.refreshAll()
        assertTrue(dao.podcasts.isEmpty())
        assertTrue(dao.episodes.isEmpty())
    }

    @Test
    fun `one broken or stuck feed does not stop the others`() = runTest {
        fetcher.bodies[feedA] = feed("A")
        fetcher.bodies[feedB] = feed("B")
        repo.subscribe(feedA).getOrThrow()
        repo.subscribe(feedB).getOrThrow()
        fetcher.onFetch = { url -> if (url == feedA) awaitCancellation() }
        assertEquals(1, repo.refreshAll())
    }

    @Test
    fun `the longest version of the episode text is kept`() = runTest {
        fetcher.bodies[feedA] = feed(
            "A",
            "<description>Short</description>" +
                "<content:encoded><![CDATA[<p>The full text</p>]]></content:encoded>" +
                "<itunes:summary>Shorter</itunes:summary>",
        )
        repo.subscribe(feedA).getOrThrow()
        assertEquals("<p>The full text</p>", repo.episode(Episode.idFor(feedA, "1"))?.description)
    }

    @Test
    fun `a star survives refreshes and goes when the episode is finished`() = runTest {
        fetcher.bodies[feedA] = feed("A", "<itunes:duration>60</itunes:duration>")
        repo.subscribe(feedA).getOrThrow()
        val id = Episode.idFor(feedA, "1")
        suspend fun starred() = repo.episode(id)!!.starred

        repo.setStarred(id, true)
        repo.refreshAll()
        repo.updatePosition(id, 30_000)
        assertTrue(starred())
        repo.updatePosition(id, 60_000)
        assertFalse(starred())

        // Starred again to hear it once more: playing it does not remove the star.
        repo.setStarred(id, true)
        repo.updatePosition(id, 5_000)
        assertTrue(starred())
        repo.markListened(id)
        assertFalse(starred())
    }

    private fun saved(guid: String, positionMs: Long, state: EpisodeState, starred: Boolean = false) =
        Episode(
            id = Episode.idFor(feedA, guid),
            podcastFeedUrl = feedA,
            title = "Saved $guid",
            publishedAt = 0,
            audioUrl = "https://cdn.example/$guid.mp3",
            artworkUrl = null,
            description = null,
            durationMs = 60_000,
            positionMs = positionMs,
            state = state,
            starred = starred,
        )

    private fun libraryOf(vararg episodes: Episode, chapters: List<Chapter> = emptyList()) =
        Library(listOf(Podcast(feedA, "Saved show", null)), episodes.toList(), chapters)

    @Test
    fun `an exported library comes back complete in an empty app`() = runTest {
        val library = libraryOf(
            saved("1", 30_000, EpisodeState.IN_PROGRESS, starred = true),
            saved("2", 60_000, EpisodeState.LISTENED),
            chapters = listOf(Chapter(Episode.idFor(feedA, "1"), 0, 0, "Intro")),
        )
        repo.addLibrary(library)
        assertEquals(library, repo.library())
    }

    @Test
    fun `an import fills in progress but never replaces it`() = runTest {
        fetcher.bodies[feedA] = feed("A")
        repo.subscribe(feedA).getOrThrow()
        val id = Episode.idFor(feedA, "1")

        repo.addLibrary(libraryOf(saved("1", 30_000, EpisodeState.IN_PROGRESS, starred = true)))
        val filled = repo.episode(id)!!
        assertEquals(30_000L, filled.positionMs)
        assertEquals(EpisodeState.IN_PROGRESS, filled.state)
        assertTrue(filled.starred)
        // What the feed says stays newer than the file.
        assertEquals("A one", filled.title)
        assertEquals("A", repo.allPodcasts().single().title)

        repo.addLibrary(libraryOf(saved("1", 10_000, EpisodeState.IN_PROGRESS)))
        assertEquals(filled, repo.episode(id))

        repo.markListened(id)
        repo.addLibrary(libraryOf(saved("1", 10_000, EpisodeState.IN_PROGRESS, starred = true)))
        assertEquals(EpisodeState.LISTENED, repo.episode(id)!!.state)
        assertFalse(repo.episode(id)!!.starred)
    }

    @Test
    fun `an import leaves other shows alone and skips episodes without a show`() = runTest {
        fetcher.bodies[feedB] = feed("B")
        repo.subscribe(feedB).getOrThrow()
        val stray = saved("9", 0, EpisodeState.NEW).copy(id = "x|9", podcastFeedUrl = "x")
        repo.addLibrary(libraryOf(saved("1", 0, EpisodeState.NEW), stray))
        assertEquals(setOf(feedA, feedB), dao.podcasts.keys)
        assertEquals(setOf("B one", "Saved 1"), dao.episodes.values.map { it.title }.toSet())
    }

    private class FakeFetcher : FeedFetcher {
        val bodies = mutableMapOf<String, String>()
        val requests = mutableListOf<String>()
        var onFetch: suspend (String) -> Unit = {}

        override suspend fun fetch(url: String): String {
            requests += url
            onFetch(url)
            return bodies[url] ?: throw FeedException.Http(404)
        }
    }

    /** In-memory stand-in; the transaction methods run their real bodies. */
    private class FakeDao : LibraryDao {
        val podcasts = mutableMapOf<String, Podcast>()
        val episodes = mutableMapOf<String, Episode>()
        val chapterRows = mutableMapOf<Pair<String, Int>, Chapter>()

        override fun observeEpisodes(): Flow<List<Episode>> = flowOf(episodes.values.toList())
        override fun observeEpisodesFor(feedUrl: String): Flow<List<Episode>> = flowOf(emptyList())
        override suspend fun episode(id: String) = episodes[id]
        override suspend fun episodesFor(feedUrl: String) =
            episodes.values.filter { it.podcastFeedUrl == feedUrl }

        override suspend fun allEpisodes() = episodes.values.toList()
        override suspend fun allChapters() = chapterRows.values.toList()

        override fun observePodcasts(): Flow<List<Podcast>> = flowOf(podcasts.values.toList())
        override suspend fun allPodcasts() = podcasts.values.toList()
        override suspend fun upsertPodcast(podcast: Podcast) {
            podcasts[podcast.feedUrl] = podcast
        }

        override suspend fun upsertEpisodes(episodes: List<Episode>) {
            episodes.forEach { this.episodes[it.id] = it }
        }

        override suspend fun deleteEpisodesFor(feedUrl: String) {
            episodes.values.removeAll { it.podcastFeedUrl == feedUrl }
        }

        override suspend fun deletePodcast(feedUrl: String) {
            podcasts.remove(feedUrl)
        }

        override suspend fun deleteChaptersFor(feedUrl: String) {
            episodesFor(feedUrl).forEach { deleteChapters(it.id) }
        }

        override suspend fun updateProgress(id: String, positionMs: Long, state: EpisodeState) {
            episodes[id]?.let { episodes[id] = it.copy(positionMs = positionMs, state = state) }
        }

        override suspend fun setStarred(id: String, starred: Boolean) {
            episodes[id]?.let { episodes[id] = it.copy(starred = starred) }
        }

        override fun observeChapters(episodeId: String): Flow<List<Chapter>> = flowOf(emptyList())
        override suspend fun chapters(episodeId: String) =
            chapterRows.values.filter { it.episodeId == episodeId }.sortedBy { it.startMs }

        override suspend fun deleteChapters(episodeId: String) {
            chapterRows.values.removeAll { it.episodeId == episodeId }
        }

        override suspend fun upsertChapters(chapters: List<Chapter>) {
            chapters.forEach { chapterRows[it.episodeId to it.position] = it }
        }
    }
}
