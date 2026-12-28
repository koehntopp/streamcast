package de.koehntopp.streamcast.data

import de.koehntopp.streamcast.chapter.Podcast20ChapterParser
import de.koehntopp.streamcast.feed.FeedException
import de.koehntopp.streamcast.feed.FeedFetcher
import de.koehntopp.streamcast.feed.ParsedFeed
import de.koehntopp.streamcast.feed.RssParser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeout
import java.net.URL

sealed class Availability {
    object Available : Availability()
    object AlreadySubscribed : Availability()
    data class Unavailable(val reason: String) : Availability()
}

interface LibraryRepository {
    val episodes: Flow<List<Episode>>
    fun episodesFor(feedUrl: String): Flow<List<Episode>>
    val podcasts: Flow<List<Podcast>>
    suspend fun allPodcasts(): List<Podcast>
    suspend fun isSubscribed(feedUrl: String): Boolean
    /** Fetches the feed, parses it, and stores show + episodes + chapters. */
    suspend fun subscribe(feedUrl: String): Result<Podcast>
    suspend fun unsubscribe(feedUrl: String)
    /** Refreshes every subscribed show; returns how many succeeded. */
    suspend fun refreshAll(): Int
    suspend fun markListened(episodeId: String)
    suspend fun markNew(episodeId: String)
    suspend fun updatePosition(episodeId: String, positionMs: Long)
    suspend fun episodeCountFor(feedUrl: String): Int
    fun chapters(episodeId: String): Flow<List<Chapter>>
    suspend fun episode(id: String): Episode?
    suspend fun checkFeed(url: String): Availability
}

class LibraryRepositoryImpl(
    private val dao: LibraryDao,
    private val fetcher: FeedFetcher,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : LibraryRepository {

    override val episodes: Flow<List<Episode>> = dao.observeEpisodes()

    override fun episodesFor(feedUrl: String): Flow<List<Episode>> =
        dao.observeEpisodesFor(feedUrl)

    override val podcasts: Flow<List<Podcast>> = dao.observePodcasts()

    override suspend fun allPodcasts(): List<Podcast> = dao.allPodcasts()

    override suspend fun isSubscribed(feedUrl: String): Boolean =
        dao.allPodcasts().any { it.feedUrl == feedUrl }

    override suspend fun subscribe(feedUrl: String): Result<Podcast> {
        val normalized = feedUrl.trim()
        return try {
            val xml = withTimeout(FEED_TIMEOUT_MS) { fetcher.fetch(normalized) }
            val feed = try {
                RssParser.parse(xml)
            } catch (e: Exception) {
                throw FeedException.NotAFeed(e.message ?: "parse error")
            }
            if (feed.episodes.isEmpty() && feed.show.title.isBlank()) {
                throw FeedException.NotAFeed("no episodes found")
            }
            val existing = dao.allPodcasts().find { it.feedUrl == normalized }
            val podcast = Podcast(
                feedUrl = normalized,
                title = feed.show.title.ifBlank {
                    existing?.title ?: hostOf(normalized)
                },
                artworkUrl = feed.show.artworkUrl ?: existing?.artworkUrl,
            )
            storeFeed(podcast, feed)
            Result.success(podcast)
        } catch (e: TimeoutCancellationException) {
            Result.failure(Exception("Feed timed out"))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun unsubscribe(feedUrl: String) {
        dao.deleteChaptersFor(feedUrl)
        dao.deleteEpisodesFor(feedUrl)
        dao.deletePodcast(feedUrl)
    }

    override suspend fun refreshAll(): Int {
        var ok = 0
        for (podcast in dao.allPodcasts()) {
            try {
                val xml = withTimeout(FEED_TIMEOUT_MS) { fetcher.fetch(podcast.feedUrl) }
                val feed = RssParser.parse(xml)
                storeFeed(
                    podcast.copy(
                        title = feed.show.title.ifBlank { podcast.title },
                        artworkUrl = feed.show.artworkUrl ?: podcast.artworkUrl,
                    ),
                    feed,
                )
                ok++
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // keep refreshing the rest
            }
        }
        return ok
    }

    override suspend fun markListened(episodeId: String) {
        val episode = dao.episode(episodeId) ?: return
        val position = if (episode.durationMs > 0) episode.durationMs else episode.positionMs
        dao.updateProgress(episodeId, position, EpisodeState.LISTENED)
    }

    override suspend fun markNew(episodeId: String) {
        dao.updateProgress(episodeId, 0, EpisodeState.NEW)
    }

    override suspend fun updatePosition(episodeId: String, positionMs: Long) {
        val episode = dao.episode(episodeId) ?: return
        val state = when {
            episode.durationMs > 0 && positionMs >= episode.durationMs - 500 ->
                EpisodeState.LISTENED
            positionMs > 1_000 && episode.state != EpisodeState.LISTENED ->
                EpisodeState.IN_PROGRESS
            else -> episode.state
        }
        dao.updateProgress(episodeId, positionMs, state)
    }

    override suspend fun episodeCountFor(feedUrl: String): Int =
        dao.episodesFor(feedUrl).size

    override fun chapters(episodeId: String): Flow<List<Chapter>> =
        dao.observeChapters(episodeId)

    override suspend fun episode(id: String): Episode? = dao.episode(id)

    override suspend fun checkFeed(url: String): Availability {
        if (isSubscribed(url)) return Availability.AlreadySubscribed
        return try {
            val xml = withTimeout(FEED_TIMEOUT_MS) { fetcher.fetch(url) }
            val feed = RssParser.parse(xml)
            if (feed.episodes.isEmpty()) {
                Availability.Unavailable("not a podcast feed")
            } else {
                Availability.Available
            }
        } catch (e: TimeoutCancellationException) {
            Availability.Unavailable("timeout")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: FeedException.Http) {
            Availability.Unavailable("HTTP ${e.code}")
        } catch (e: Exception) {
            Availability.Unavailable(e.message ?: "unreachable")
        }
    }

    private suspend fun storeFeed(podcast: Podcast, feed: ParsedFeed) {
        dao.upsertPodcast(podcast)
        val existingById = dao.episodesFor(podcast.feedUrl).associateBy { it.id }
        val episodes = feed.episodes.map { parsed ->
            val old = existingById[parsed.id]
            Episode(
                id = parsed.id,
                podcastFeedUrl = podcast.feedUrl,
                title = parsed.title,
                publishedAt = parsed.publishedAt,
                audioUrl = parsed.audioUrl,
                artworkUrl = parsed.artworkUrl ?: podcast.artworkUrl,
                description = parsed.description,
                durationMs = parsed.durationMs,
                positionMs = old?.positionMs ?: 0,
                state = old?.state ?: EpisodeState.NEW,
            )
        }
        dao.upsertEpisodes(episodes)
        for (parsed in feed.episodes) {
            dao.deleteChapters(parsed.id)
            val inline = parsed.inlineChapters.mapIndexed { index, chapter ->
                Chapter(parsed.id, index, chapter.startMs, chapter.title)
            }
            if (inline.isNotEmpty()) {
                dao.upsertChapters(inline)
                continue
            }
            val chaptersUrl = parsed.chaptersUrl ?: continue
            try {
                val json = withTimeout(FEED_TIMEOUT_MS) { fetcher.fetch(chaptersUrl) }
                val chapters = Podcast20ChapterParser.parse(json)
                if (chapters.isNotEmpty()) {
                    dao.upsertChapters(
                        chapters.mapIndexed { index, chapter ->
                            Chapter(parsed.id, index, chapter.startMs, chapter.title)
                        },
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // chapter file missing or malformed: episode simply has no chapters
            }
        }
    }

    private fun hostOf(url: String): String =
        runCatching { URL(url).host }.getOrNull() ?: url

    companion object {
        const val FEED_TIMEOUT_MS = 10_000L
    }
}