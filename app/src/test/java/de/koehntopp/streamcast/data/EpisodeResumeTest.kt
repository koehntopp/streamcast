package de.koehntopp.streamcast.data

import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeResumeTest {

    private fun resume(positionMs: Long, durationMs: Long, state: EpisodeState) = Episode(
        id = "1",
        podcastFeedUrl = "https://a.example/feed",
        title = "Episode",
        publishedAt = 0,
        audioUrl = "https://cdn.example/1.mp3",
        artworkUrl = null,
        description = null,
        durationMs = durationMs,
        positionMs = positionMs,
        state = state,
    ).resumePositionMs

    @Test
    fun `started episodes resume, with or without a known duration`() {
        assertEquals(30_000, resume(30_000, 60_000, EpisodeState.IN_PROGRESS))
        assertEquals(30_000, resume(30_000, 0, EpisodeState.IN_PROGRESS))
    }

    @Test
    fun `finished episodes start over`() {
        assertEquals(0, resume(60_000, 60_000, EpisodeState.LISTENED))
        assertEquals(0, resume(57_000, 60_000, EpisodeState.IN_PROGRESS))
        assertEquals(0, resume(30_000, 0, EpisodeState.LISTENED))
    }

    @Test
    fun `replaying a listened episode resumes the replay`() {
        assertEquals(30_000, resume(30_000, 60_000, EpisodeState.LISTENED))
    }
}
