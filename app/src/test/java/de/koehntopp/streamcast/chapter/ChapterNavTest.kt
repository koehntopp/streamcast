package de.koehntopp.streamcast.chapter

import de.koehntopp.streamcast.data.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChapterNavTest {

    private val chapters = listOf(
        Chapter("ep", 0, 0, "Intro"),
        Chapter("ep", 1, 60_000, "Main"),
        Chapter("ep", 2, 120_000, "Outro"),
    )

    @Test
    fun `currentIndex activates a chapter slightly before its mark`() {
        assertEquals(0, ChapterNav.currentIndex(chapters, 0))
        assertEquals(0, ChapterNav.currentIndex(chapters, 59_699))
        assertEquals(1, ChapterNav.currentIndex(chapters, 59_700)) // 60_000 - slack
        assertEquals(1, ChapterNav.currentIndex(chapters, 119_699))
        assertEquals(2, ChapterNav.currentIndex(chapters, 119_700))
        assertEquals(2, ChapterNav.currentIndex(chapters, 300_000))
    }

    @Test
    fun `currentIndex is -1 before the first chapter and for empty lists`() {
        val lateStart = listOf(Chapter("ep", 0, 10_000, "Late"))
        assertEquals(-1, ChapterNav.currentIndex(lateStart, 9_000))
        assertEquals(0, ChapterNav.currentIndex(lateStart, 9_700))
        assertEquals(-1, ChapterNav.currentIndex(emptyList(), 0))
    }

    @Test
    fun `back restarts inside the window and jumps back after it`() {
        assertEquals(0, ChapterNav.backTarget(chapters, 1_000))   // restart intro
        assertEquals(1, ChapterNav.backTarget(chapters, 61_000))  // restart main
        assertEquals(0, ChapterNav.backTarget(chapters, 70_000))  // back to intro
        assertEquals(1, ChapterNav.backTarget(chapters, 125_000)) // back to main
    }

    @Test
    fun `back on the first chapter never goes negative`() {
        // Regression: this used to return -1 and crash the caller.
        assertEquals(0, ChapterNav.backTarget(chapters, 30_000))
    }

    @Test
    fun `progress runs to the next chapter or the end of the episode`() {
        assertEquals(0.5f, ChapterNav.progress(chapters, 1, 90_000, 200_000), 0f)
        assertEquals(0.25f, ChapterNav.progress(chapters, 2, 140_000, 200_000), 0f)
        assertEquals(0f, ChapterNav.progress(chapters, 1, 59_800, 200_000), 0f) // slack
        assertEquals(0f, ChapterNav.progress(chapters, 2, 140_000, 0), 0f) // length unknown
        assertEquals(0f, ChapterNav.progress(chapters, -1, 5_000, 200_000), 0f)
    }

    @Test
    fun `targets are null without chapters`() {
        assertNull(ChapterNav.backTarget(emptyList(), 5_000))
        assertNull(ChapterNav.nextTarget(emptyList(), 5_000))
    }

    @Test
    fun `next moves forward and stops at the last chapter`() {
        assertEquals(1, ChapterNav.nextTarget(chapters, 0))
        assertEquals(2, ChapterNav.nextTarget(chapters, 61_000))
        assertNull(ChapterNav.nextTarget(chapters, 121_000))
    }
}
