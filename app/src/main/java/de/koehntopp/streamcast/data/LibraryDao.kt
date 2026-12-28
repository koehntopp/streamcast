package de.koehntopp.streamcast.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {

    @Query("SELECT * FROM episodes ORDER BY publishedAt DESC")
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

    @Query("SELECT * FROM chapters WHERE episodeId = :episodeId ORDER BY startMs")
    fun observeChapters(episodeId: String): Flow<List<Chapter>>

    @Query("SELECT * FROM chapters WHERE episodeId = :episodeId ORDER BY startMs")
    suspend fun chapters(episodeId: String): List<Chapter>

    @Query("DELETE FROM chapters WHERE episodeId = :episodeId")
    suspend fun deleteChapters(episodeId: String)

    @Upsert
    suspend fun upsertChapters(chapters: List<Chapter>)
}