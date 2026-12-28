package de.koehntopp.streamcast.ui

import de.koehntopp.streamcast.data.Episode
import de.koehntopp.streamcast.data.EpisodeState

/** The parts of the episode list, in display order; each is sorted newest first. */
enum class ListSection { STARRED, OPEN, FINISHED }

val Episode.section: ListSection
    get() = when {
        starred -> ListSection.STARRED
        state == EpisodeState.LISTENED -> ListSection.FINISHED
        else -> ListSection.OPEN
    }

/**
 * Limits the main list to recent episodes; "More…" widens it step by step.
 *
 * @property visible episodes to show, in their original order
 * @property nextWeeks window that reveals something more, or null if nothing is hidden
 * @property nextCount how many episodes that adds
 */
data class EpisodeWindow(
    val visible: List<Episode>,
    val nextWeeks: Int?,
    val nextCount: Int,
) {
    companion object {
        const val STEP_WEEKS = 4
        private const val STEP_MS = STEP_WEEKS * 7 * 24 * 60 * 60 * 1000L

        /**
         * [episodes] must be sorted newest first. [keepId] is always listed: the
         * loaded episode, which counts as started only after a few seconds.
         */
        fun of(
            episodes: List<Episode>,
            weeks: Int,
            now: Long,
            keepId: String? = null,
        ): EpisodeWindow {
            val seenShows = mutableSetOf<String>()
            val (visible, hidden) = episodes.partition { episode ->
                // The newest episode keeps a quiet show reachable in the list.
                val newestOfShow = seenShows.add(episode.podcastFeedUrl)
                newestOfShow ||
                    episode.id == keepId ||
                    episode.starred ||
                    episode.state == EpisodeState.IN_PROGRESS ||
                    weeksFor(episode, now) <= weeks
            }
            // Finished episodes go to the end of the list, so a step that only
            // adds those would look as if the button did nothing.
            val candidates = hidden.filter { it.state != EpisodeState.LISTENED }.ifEmpty { hidden }
            val nextWeeks = candidates.minOfOrNull { weeksFor(it, now) }
            return EpisodeWindow(
                visible = visible,
                nextWeeks = nextWeeks,
                nextCount = candidates.count { weeksFor(it, now) == nextWeeks },
            )
        }

        /** Smallest window, in whole steps, that includes the episode. */
        private fun weeksFor(episode: Episode, now: Long): Int {
            val age = (now - episode.publishedAt).coerceAtLeast(1)
            return ((age + STEP_MS - 1) / STEP_MS).toInt() * STEP_WEEKS
        }
    }
}
