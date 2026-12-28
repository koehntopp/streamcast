package de.koehntopp.streamcast.data

import de.koehntopp.streamcast.chapter.Podcast20ChapterParser
import de.koehntopp.streamcast.feed.FeedException
import de.koehntopp.streamcast.feed.FeedFetcher
import de.koehntopp.streamcast.feed.ParsedChapter
import de.koehntopp.streamcast.feed.ParsedFeed
import de.koehntopp.streamcast.feed.RssParser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.net.URL

sealed class Availability {
    object Available : Availability()
    object AlreadySubscribed : Availability()
    data class Unavailable(val reason: String) : Availability()
}

interface LibraryRepository {
    /** All episodes without their descriptions; [episode] has the full record. */
    val episodes: Flow<List<Episode>>
    fun episodesFor(feedUrl: String): Flow<List<Episode>>
    val podcasts: Flow<List<Podcast>>
    suspend fun allPodcasts(): List<Podcast>
    suspend fun isSubscribed(feedUrl: String): Boolean
    /** Fetches the feed, parses it, and stores show, episodes and inline chapters. */
    suspend fun subscribe(feedUrl: String): Result<Podcast>
    suspend fun unsubscribe(feedUrl: String)
    /** Refreshes every subscribed show; returns how many succeeded. */
    suspend fun refreshAll(): Int
    suspend fun markListened(episodeId: String)
    suspend fun markNew(episodeId: String)
    /** Finishing an episode removes its star. */
    suspend fun setStarred(episodeId: String, starred: Boolean)
    suspend fun updatePosition(episodeId: String, positionMs: Long)
    suspend fun episodeCountFor(feedUrl: String): Int
    fun chapters(episodeId: String): Flow<List<Chapter>>
    /** Fetches the episode's chapter file, if any; failures keep the stored chapters. */
    suspend fun loadChapters(episodeId: String)
    suspend fun episode(id: String): Episode?
    suspend fun checkFeed(url: String): Availability
    /** Shows, episodes, progress, stars and chapters. */
    suspend fun library(): Library
    /** Merges [library] in; progress made on this device is kept. */
    suspend fun addLibrary(library: Library)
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
                parse(xml)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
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

    override suspend fun refreshAll(): Int =
        dao.allPodcasts().mapParallel { podcast -> refresh(podcast) }.count { it }

    private suspend fun refresh(podcast: Podcast): Boolean =
        try {
            val feed = parse(withTimeout(FEED_TIMEOUT_MS) { fetcher.fetch(podcast.feedUrl) })
            val updated = podcast.copy(
                title = feed.show.title.ifBlank { podcast.title },
                artworkUrl = feed.show.artworkUrl ?: podcast.artworkUrl,
            )
            storeFeed(updated, feed, onlyIfSubscribed = true)
            true
        } catch (_: TimeoutCancellationException) {
            false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            false // the other shows still refresh
        }

    /** Large feeds take a while to parse; keep that off the caller's (main) thread. */
    private suspend fun parse(xml: String): ParsedFeed =
        withContext(dispatcher) { RssParser.parse(xml) }

    override suspend fun markListened(episodeId: String) {
        val episode = dao.episode(episodeId) ?: return
        val position = if (episode.durationMs > 0) episode.durationMs else episode.positionMs
        dao.updateProgress(episodeId, position, EpisodeState.LISTENED)
        dao.setStarred(episodeId, false)
    }

    override suspend fun setStarred(episodeId: String, starred: Boolean) =
        dao.setStarred(episodeId, starred)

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
        // Only when it finishes: a finished episode starred for a replay keeps its star.
        if (state == EpisodeState.LISTENED && episode.state != EpisodeState.LISTENED) {
            dao.setStarred(episodeId, false)
        }
    }

    override suspend fun episodeCountFor(feedUrl: String): Int =
        dao.episodesFor(feedUrl).size

    override fun chapters(episodeId: String): Flow<List<Chapter>> =
        dao.observeChapters(episodeId)

    override suspend fun episode(id: String): Episode? = dao.episode(id)

    override suspend fun library(): Library = dao.library()

    override suspend fun addLibrary(library: Library) = dao.addLibrary(library)

    override suspend fun checkFeed(url: String): Availability {
        if (isSubscribed(url)) return Availability.AlreadySubscribed
        return try {
            val xml = withTimeout(FEED_TIMEOUT_MS) { fetcher.fetch(url) }
            val feed = parse(xml)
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

    /**
     * Chapter files are only noted here and fetched by [loadChapters]: a long
     * back catalogue would otherwise mean hundreds of requests per refresh.
     */
    private suspend fun storeFeed(
        podcast: Podcast,
        feed: ParsedFeed,
        onlyIfSubscribed: Boolean = false,
    ) {
        val episodes = feed.episodes.map { parsed ->
            Episode(
                id = Episode.idFor(podcast.feedUrl, parsed.id),
                podcastFeedUrl = podcast.feedUrl,
                title = parsed.title,
                publishedAt = parsed.publishedAt,
                audioUrl = parsed.audioUrl,
                artworkUrl = parsed.artworkUrl ?: podcast.artworkUrl,
                description = parsed.description,
                durationMs = parsed.durationMs,
                // Inline chapters win over a chapter file.
                chaptersUrl = parsed.chaptersUrl.takeIf { parsed.inlineChapters.isEmpty() },
            )
        }
        val inlineChapters = feed.episodes.flatMap { parsed ->
            toChapters(Episode.idFor(podcast.feedUrl, parsed.id), parsed.inlineChapters)
        }
        dao.storeFeed(podcast, episodes, inlineChapters, onlyIfSubscribed)
    }

    override suspend fun loadChapters(episodeId: String) {
        val url = dao.episode(episodeId)?.chaptersUrl ?: return
        try {
            val json = withTimeout(FEED_TIMEOUT_MS) { fetcher.fetch(url) }
            val chapters = Podcast20ChapterParser.parse(json)
            if (chapters.isNotEmpty()) dao.replaceChapters(episodeId, toChapters(episodeId, chapters))
        } catch (_: TimeoutCancellationException) {
            // keep whatever was stored before
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // file missing or offline: keep whatever was stored before
        }
    }

    private fun toChapters(episodeId: String, parsed: List<ParsedChapter>): List<Chapter> =
        parsed.mapIndexed { index, chapter ->
            Chapter(episodeId, index, chapter.startMs, chapter.title)
        }

    private fun hostOf(url: String): String =
        runCatching { URL(url).host }.getOrNull() ?: url

    companion object {
        const val FEED_TIMEOUT_MS = 10_000L
    }
}