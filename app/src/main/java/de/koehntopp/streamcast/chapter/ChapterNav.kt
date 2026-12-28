package de.koehntopp.streamcast.chapter

import de.koehntopp.streamcast.data.Chapter

/**
 * Pure chapter navigation math (ADR 0001): which chapter is active, and where
 * the chapter back/forward buttons jump. Null means "nothing to do", which the
 * UI shows by disabling the button — feeds without chapters end up here too.
 */
object ChapterNav {

    /** Position tolerance so a chapter becomes active slightly before its mark. */
    const val ACTIVATION_SLACK_MS = 300L

    /** Restart tolerance: within this window, "back" restarts the current chapter. */
    const val RESTART_WINDOW_MS = 3_000L

    /** Index of the chapter containing [positionMs], or -1 before the first one. */
    fun currentIndex(chapters: List<Chapter>, positionMs: Long): Int {
        var index = -1
        for (i in chapters.indices) {
            if (chapters[i].startMs <= positionMs + ACTIVATION_SLACK_MS) index = i else break
        }
        return index
    }

    /** How far [positionMs] is into the chapter at [index], 0..1; 0 when its end is unknown. */
    fun progress(chapters: List<Chapter>, index: Int, positionMs: Long, durationMs: Long): Float {
        val start = chapters.getOrNull(index)?.startMs ?: return 0f
        val end = chapters.getOrNull(index + 1)?.startMs ?: durationMs
        if (end <= start) return 0f
        return ((positionMs - start).toFloat() / (end - start)).coerceIn(0f, 1f)
    }

    /** Where "chapter back" goes: restart current, or previous chapter. */
    fun backTarget(chapters: List<Chapter>, positionMs: Long): Int? {
        if (chapters.isEmpty()) return null
        val current = currentIndex(chapters, positionMs)
        if (current < 0) return 0
        return if (positionMs - chapters[current].startMs > RESTART_WINDOW_MS) {
            // Past the restart window: previous chapter, or restart the first.
            (current - 1).coerceAtLeast(0)
        } else {
            current
        }
    }

    /** Where "chapter forward" goes: next chapter, or null at the end. */
    fun nextTarget(chapters: List<Chapter>, positionMs: Long): Int? {
        val current = currentIndex(chapters, positionMs)
        return (current + 1).takeIf { it in chapters.indices }
    }
}