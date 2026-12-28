package de.koehntopp.streamcast.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "podcasts")
data class Podcast(
    @PrimaryKey val feedUrl: String,
    val title: String,
    val artworkUrl: String?,
)

enum class EpisodeState { NEW, IN_PROGRESS, LISTENED }

@Serializable
@Entity(
    tableName = "episodes",
    indices = [Index("podcastFeedUrl")],
)
data class Episode(
    /** See [idFor]: unique across shows, unlike the feed's own guid. */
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
    /** Chapter file to fetch when the episode is played; null if there is none. */
    val chaptersUrl: String? = null,
    /** Set by the user to keep the episode at the top; cleared once it is finished. */
    @ColumnInfo(defaultValue = "0") val starred: Boolean = false,
) {
    /** Where play starts: the saved position, or 0 once the episode is finished. */
    val resumePositionMs: Long
        get() = when {
            durationMs > 0 && positionMs >= durationMs - END_SLACK_MS -> 0
            durationMs <= 0 && state == EpisodeState.LISTENED -> 0
            else -> positionMs
        }

    companion object {
        /** Resuming this close to the end would finish at once. */
        const val END_SLACK_MS = 5_000L

        /**
         * Guids are only unique within a feed (some shows just use "1", "2"...).
         * MIGRATION_1_2 builds the same string in SQL; keep them in step.
         */
        fun idFor(feedUrl: String, guid: String): String = "$feedUrl|$guid"
    }
}

@Serializable
@Entity(tableName = "chapters", primaryKeys = ["episodeId", "position"])
data class Chapter(
    val episodeId: String,
    val position: Int,
    val startMs: Long,
    val title: String,
)