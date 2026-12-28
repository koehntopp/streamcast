package de.koehntopp.streamcast.ui

import de.koehntopp.streamcast.data.Episode
import de.koehntopp.streamcast.data.EpisodeState
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class TimeUtilTest {

    @Test
    fun `formatMs renders minutes and hours without padding the lead part`() {
        assertEquals("0:00", TimeUtil.formatMs(0))
        assertEquals("0:05", TimeUtil.formatMs(5_000))
        assertEquals("1:05", TimeUtil.formatMs(65_000))
        assertEquals("1:02:03", TimeUtil.formatMs(3_723_000))
        assertEquals("10:00:00", TimeUtil.formatMs(36_000_000))
    }

    @Test
    fun `formatMs clamps negatives to zero`() {
        assertEquals("0:00", TimeUtil.formatMs(-5_000))
    }

    @Test
    fun `parseHmss handles every duration shape feeds use`() {
        assertEquals(45_000L, TimeUtil.parseHmss("45"))
        assertEquals(125_000L, TimeUtil.parseHmss("2:05"))
        assertEquals(3_723_000L, TimeUtil.parseHmss("1:02:03"))
        assertEquals(63_400L, TimeUtil.parseHmss("63.4"))
        assertEquals(1_000L, TimeUtil.parseHmss("0:00:01.000"))
        assertEquals(0L, TimeUtil.parseHmss(""))
        assertEquals(0L, TimeUtil.parseHmss("abc"))
        assertEquals(0L, TimeUtil.parseHmss("1:2:3:4"))
    }

    @Test
    fun `formatDateCompact is short and empty for unknown dates`() {
        assertEquals("", TimeUtil.formatDateCompact(0))
        assertEquals("", TimeUtil.formatDateCompact(-1))
        val formatted = TimeUtil.formatDateCompact(1798000000000) // some fixed date
        assertEquals(8, formatted.length) // "dd.MM.yy"
    }

    @Test
    fun `formatDurationShort rounds to the minute and stays compact`() {
        assertEquals("", TimeUtil.formatDurationShort(0))
        assertEquals("", TimeUtil.formatDurationShort(-5_000))
        assertEquals("45 min", TimeUtil.formatDurationShort(45 * 60_000L))
        assertEquals("1 hr", TimeUtil.formatDurationShort(3_600_000L))
        assertEquals("1 hr 27 min", TimeUtil.formatDurationShort(87 * 60_000L + 20_000))
    }

    @Test
    fun `formatTimeLeft counts down and never drops below a minute`() {
        fun left(positionMs: Long) =
            TimeUtil.formatTimeLeft(episode(positionMs = positionMs, durationMs = 87 * 60_000L))
        assertEquals("1 hr 27 min", left(11_000))
        assertEquals("40 min", left(47 * 60_000L))
        assertEquals("1 min", left(87 * 60_000L - 5_000))
        assertEquals("1 min", left(90 * 60_000L))
    }

    @Test
    fun `seekFractionToMs clamps at both ends`() {
        assertEquals(50_000L, TimeUtil.seekFractionToMs(0.5f, 100_000))
        assertEquals(0L, TimeUtil.seekFractionToMs(-0.2f, 100_000))
        assertEquals(100_000L, TimeUtil.seekFractionToMs(1.4f, 100_000))
        assertEquals(0L, TimeUtil.seekFractionToMs(0.5f, 0))
    }

    @Test
    fun `progressFraction is one when listened and zero without duration`() {
        assertEquals(
            1f,
            TimeUtil.progressFraction(episode(state = EpisodeState.LISTENED)),
            0f,
        )
        assertEquals(
            0f,
            TimeUtil.progressFraction(episode(positionMs = 10_000, durationMs = 0)),
            0f,
        )
        assertEquals(
            0.5f,
            TimeUtil.progressFraction(episode(positionMs = 30_000, durationMs = 60_000)),
            0f,
        )
        assertEquals(
            1f,
            TimeUtil.progressFraction(episode(positionMs = 90_000, durationMs = 60_000)),
            0f,
        )
    }

    @Test
    fun `parseDate handles ISO and RFC 822 feed dates`() {
        assertEquals(
            Instant.parse("2025-09-02T10:00:00Z").toEpochMilli(),
            TimeUtil.parseDate("2025-09-02T10:00:00Z"),
        )
        // A local ISO timestamp without offset is read as UTC.
        assertEquals(
            Instant.parse("2025-09-02T10:00:00Z").toEpochMilli(),
            TimeUtil.parseDate("2025-09-02T10:00:00"),
        )
        assertEquals(
            Instant.parse("2025-09-01T08:00:00Z").toEpochMilli(),
            TimeUtil.parseDate("Mon, 01 Sep 2025 08:00:00 +0000"),
        )
    }

    @Test
    fun `parseDate returns zero for junk`() {
        assertEquals(0L, TimeUtil.parseDate(""))
        assertEquals(0L, TimeUtil.parseDate("not a date"))
    }

    private fun episode(
        state: EpisodeState = EpisodeState.NEW,
        positionMs: Long = 0,
        durationMs: Long = 0,
    ) = Episode(
        id = "e1",
        podcastFeedUrl = "https://example.com/feed",
        title = "t",
        publishedAt = 0,
        audioUrl = "https://example.com/a.mp3",
        artworkUrl = null,
        description = null,
        durationMs = durationMs,
        positionMs = positionMs,
        state = state,
    )
}
