package de.koehntopp.streamcast.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {

    /**
     * The whole list, re-read on every progress save, so descriptions are left
     * out (always null here). [episode] returns them.
     */
    @Query(
        "SELECT id, podcastFeedUrl, title, publishedAt, audioUrl, artworkUrl, " +
            "NULL AS description, durationMs, positionMs, state, chaptersUrl, starred " +
            "FROM episodes ORDER BY publishedAt DESC",
    )
    fun observeEpisodes(): Flow<List<Episode>>

    @Query("SELECT * FROM episodes WHERE podcastFeedUrl = :feedUrl ORDER BY publishedAt DESC")
    fun observeEpisodesFor(feedUrl: String): Flow<List<Episode>>

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun episode(id: String): Episode?

    @Query("SELECT * FROM episodes WHERE podcastFeedUrl = :feedUrl")
    suspend fun episodesFor(feedUrl: String): List<Episode>

    @Query("SELECT * FROM podcasts ORDER BY title")
    fun observePodcasts(): Flow<List<Podcast>>

    @Query("SELECT * FROM podcasts")
    suspend fun allPodcasts(): List<Podcast>

    @Upsert
    suspend fun upsertPodcast(podcast: Podcast)

    @Upsert
    suspend fun upsertEpisodes(episodes: List<Episode>)

    @Query("DELETE FROM episodes WHERE podcastFeedUrl = :feedUrl")
    suspend fun deleteEpisodesFor(feedUrl: String)

    @Query("DELETE FROM podcasts WHERE feedUrl = :feedUrl")
    suspend fun deletePodcast(feedUrl: String)

    @Query(
        "DELETE FROM chapters WHERE episodeId IN " +
            "(SELECT id FROM episodes WHERE podcastFeedUrl = :feedUrl)",
    )
    suspend fun deleteChaptersFor(feedUrl: String)

    @Query(
        "UPDATE episodes SET positionMs = :positionMs, state = :state WHERE id = :id",
    )
    suspend fun updateProgress(id: String, positionMs: Long, state: EpisodeState)

    @Query("UPDATE episodes SET starred = :starred WHERE id = :id")
    suspend fun setStarred(id: String, starred: Boolean)

    @Query("SELECT * FROM chapters WHERE episodeId = :episodeId ORDER BY startMs")
    fun observeChapters(episodeId: String): Flow<List<Chapter>>

    @Query("SELECT * FROM chapters WHERE episodeId = :episodeId ORDER BY startMs")
    suspend fun chapters(episodeId: String): List<Chapter>

    @Query("DELETE FROM chapters WHERE episodeId = :episodeId")
    suspend fun deleteChapters(episodeId: String)

    @Upsert
    suspend fun upsertChapters(chapters: List<Chapter>)

    @Transaction
    suspend fun replaceChapters(episodeId: String, chapters: List<Chapter>) {
        deleteChapters(episodeId)
        upsertChapters(chapters)
    }

    /**
     * Stores a fetched feed. Progress and stars are read in the same transaction, so a
     * position saved while the feed was loading is not overwritten.
     */
    @Transaction
    suspend fun storeFeed(
        podcast: Podcast,
        episodes: List<Episode>,
        inlineChapters: List<Chapter>,
        onlyIfSubscribed: Boolean,
    ) {
        // Unsubscribed while a refresh was loading: do not bring the show back.
        if (onlyIfSubscribed && allPodcasts().none { it.feedUrl == podcast.feedUrl }) return
        upsertPodcast(podcast)
        val known = episodesFor(podcast.feedUrl).associateBy { it.id }
        upsertEpisodes(
            episodes.map { episode ->
                known[episode.id]
                    ?.let { episode.copy(positionMs = it.positionMs, state = it.state, starred = it.starred) }
                    ?: episode
            },
        )
        // Chapters from a separate file are kept; loadChapters updates them.
        episodes.filter { it.chaptersUrl == null }.forEach { deleteChapters(it.id) }
        upsertChapters(inlineChapters)
    }

    @Query("SELECT * FROM episodes")
    suspend fun allEpisodes(): List<Episode>

    @Query("SELECT * FROM chapters")
    suspend fun allChapters(): List<Chapter>

    @Transaction
    suspend fun library(): Library = Library(allPodcasts(), allEpisodes(), allChapters())

    /**
     * Adds [library] to what is stored. Nothing here is lost: shows and episodes
     * already known keep their data, and progress made on this device wins.
     */
    @Transaction
    suspend fun addLibrary(library: Library) {
        val knownShows = allPodcasts().map { it.feedUrl }.toSet()
        library.podcasts.filter { it.feedUrl !in knownShows }.forEach { upsertPodcast(it) }

        val shows = library.podcasts.map { it.feedUrl }.toSet()
        val known = shows.flatMap { episodesFor(it) }.associateBy { it.id }
        val (existing, new) = library.episodes
            .filter { it.podcastFeedUrl in shows }
            .partition { it.id in known }
        upsertEpisodes(new)
        val newIds = new.map { it.id }.toSet()
        upsertChapters(library.chapters.filter { it.episodeId in newIds })

        for (episode in existing) {
            val here = known.getValue(episode.id)
            val untouched = here.state == EpisodeState.NEW && here.positionMs == 0L
            if (untouched && (episode.state != EpisodeState.NEW || episode.positionMs > 0)) {
                updateProgress(episode.id, episode.positionMs, episode.state)
            }
            // A star does not come back once the episode was finished here.
            if (episode.starred && !here.starred && here.state != EpisodeState.LISTENED) {
                setStarred(episode.id, true)
            }
        }
    }
}
