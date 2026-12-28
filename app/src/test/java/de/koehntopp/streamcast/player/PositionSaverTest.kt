package de.koehntopp.streamcast.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PositionSaverTest {

    private var now: PlaybackPosition? = null
    private val saved = mutableListOf<PlaybackPosition>()
    private val listened = mutableListOf<String>()

    private fun TestScope.saver() = PositionSaver(
        scope = backgroundScope,
        current = { now },
        save = { saved += it },
        markListened = { listened += it },
    )

    @Test
    fun `saves every five seconds while playing and at once on pause`() = runTest {
        val saver = saver()
        now = PlaybackPosition("1", 0)
        saver.onPlayingChanged(true)
        advanceTimeBy(4_999)
        assertTrue(saved.isEmpty())

        now = PlaybackPosition("1", 5_000)
        advanceTimeBy(2)
        now = PlaybackPosition("1", 7_000)
        saver.onPlayingChanged(false)
        advanceTimeBy(60_000) // the ticker is stopped
        assertEquals(listOf(5_000L, 7_000L), saved.map { it.positionMs })
    }

    @Test
    fun `switching episodes saves the old one and keeps saving the new one`() = runTest {
        val saver = saver()
        now = PlaybackPosition("1", 2_400_000)
        saver.onPlayingChanged(true)

        now = PlaybackPosition("2", 0)
        saver.onEpisodeLeft(PlaybackPosition("1", 2_400_000))
        advanceTimeBy(1)
        now = PlaybackPosition("2", 5_000) // far below episode 1's position
        advanceTimeBy(5_000)
        assertEquals(
            listOf(PlaybackPosition("1", 2_400_000), PlaybackPosition("2", 5_000)),
            saved,
        )
    }

    @Test
    fun `seeking backwards is saved`() = runTest {
        val saver = saver()
        now = PlaybackPosition("1", 1_000)
        saver.onSeek()
        runCurrent()
        assertEquals(listOf(PlaybackPosition("1", 1_000)), saved)
    }

    @Test
    fun `a finished episode is marked listened and not overwritten afterwards`() = runTest {
        val saver = saver()
        now = PlaybackPosition("1", 58_000)
        saver.onPlayingChanged(true)
        saver.onEnded()
        saver.onPlayingChanged(false)
        saver.onEpisodeLeft(PlaybackPosition("1", 58_000))
        runCurrent()
        assertEquals(listOf("1"), listened)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `stopping the service saves the last position`() = runTest {
        val saver = saver()
        now = PlaybackPosition("1", 3_000)
        saver.onPlayingChanged(true)
        saver.stop()
        advanceTimeBy(60_000)
        assertEquals(listOf(PlaybackPosition("1", 3_000)), saved)
    }
}
