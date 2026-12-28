package de.koehntopp.streamcast.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "podcasts")
data class Podcast(
    @PrimaryKey val feedUrl: String,
    val title: String,
    val artworkUrl: String?,
)

enum class EpisodeState { NEW, IN_PROGRESS, LISTENED }

@Entity(
    tableName = "episodes",
    indices = [Index("podcastFeedUrl")],
)
data class Episode(
    @PrimaryKey val id: String,
    val podcastFeedUrl: String,
    val title: String,
    /** Epoch millis; 0 when the feed did not say. */
    val publishedAt: Long,
    val audioUrl: String,
    val artworkUrl: String?,
    val description: String?,
    val durationMs: Long,
    val positionMs: Long = 0,
    val state: EpisodeState = EpisodeState.NEW,
)

@Entity(tableName = "chapters", primaryKeys = ["episodeId", "position"])
data class Chapter(
    val episodeId: String,
    val position: Int,
    val startMs: Long,
    val title: String,
)