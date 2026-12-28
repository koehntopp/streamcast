package de.koehntopp.streamcast.ui

import de.koehntopp.streamcast.data.Episode
import de.koehntopp.streamcast.data.EpisodeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeWindowTest {

    private val day = 24 * 60 * 60 * 1000L
    private val now = 1_000 * day

    private fun episode(
        ageDays: Int,
        state: EpisodeState = EpisodeState.NEW,
        show: String = "a",
    ) = Episode(
        id = "$show$ageDays",
        podcastFeedUrl = show,
        title = "",
        publishedAt = now - ageDays * day,
        audioUrl = "",
        artworkUrl = null,
        description = null,
        durationMs = 0,
        state = state,
    )

    private fun window(weeks: Int, vararg episodes: Episode) =
        EpisodeWindow.of(episodes.sortedByDescending { it.publishedAt }, weeks, now)

    private fun EpisodeWindow.ids() = visible.map { it.id }

    @Test
    fun `shows four weeks and offers the next four`() {
        val result = window(4, episode(1), episode(28), episode(29), episode(56), episode(57))
        assertEquals(listOf("a1", "a28"), result.ids())
        assertEquals(8, result.nextWeeks)
        assertEquals(2, result.nextCount)
    }

    @Test
    fun `the next step skips empty periods`() {
        val result = window(4, episode(1), episode(100))
        assertEquals(16, result.nextWeeks)
        assertEquals(1, result.nextCount)
    }

    @Test
    fun `started and starred episodes and the newest of each show always stay`() {
        val result = window(
            4,
            episode(1),
            episode(200, EpisodeState.IN_PROGRESS),
            episode(300, show = "b"),
            episode(310, show = "b"),
            episode(400).copy(starred = true),
        )
        assertEquals(listOf("a1", "a200", "b300", "a400"), result.ids())
    }

    @Test
    fun `finished episodes do not count unless nothing else is hidden`() {
        val finished = episode(40, EpisodeState.LISTENED)
        assertEquals(12, window(4, episode(1), finished, episode(70)).nextWeeks)
        assertEquals(8, window(4, episode(1), finished).nextWeeks)
    }

    @Test
    fun `nothing more to offer once everything is visible`() {
        val result = window(8, episode(1), episode(40), episode(-1))
        assertEquals(3, result.visible.size)
        assertNull(result.nextWeeks)
    }
}
