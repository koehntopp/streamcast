package de.koehntopp.streamcast.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where the player is right now: which episode, and how far in. */
data class PlaybackPosition(val episodeId: String, val positionMs: Long)

/**
 * Decides when listening positions are written. It lives with the player in
 * [PlaybackService], so positions are saved even when no activity exists.
 *
 * All methods must be called on the player's thread. [scope] has to outlive
 * the service, otherwise the last save is cancelled on shutdown.
 */
class PositionSaver(
    private val scope: CoroutineScope,
    private val current: () -> PlaybackPosition?,
    private val save: suspend (PlaybackPosition) -> Unit,
    private val markListened: suspend (episodeId: String) -> Unit,
) {
    private var ticker: Job? = null

    /** Finished episodes stay "listened"; late position events must not undo that. */
    private var finishedId: String? = null

    /** Keeps writes in the order they were requested. */
    private val writes = Mutex()

    fun onPlayingChanged(isPlaying: Boolean) {
        ticker?.cancel()
        ticker = null
        if (isPlaying) {
            finishedId = null
            ticker = scope.launch {
                while (true) {
                    delay(SAVE_INTERVAL_MS)
                    saveNow()
                }
            }
        } else {
            saveNow()
        }
    }

    fun onSeek() {
        finishedId = null
        saveNow()
    }

    /** Another episode was loaded, or the player was cleared. */
    fun onEpisodeLeft(last: PlaybackPosition) = write(last)

    fun onEnded() {
        val id = current()?.episodeId ?: return
        finishedId = id
        scope.launch { writes.withLock { markListened(id) } }
    }

    /** Final save before the player is released. */
    fun stop() {
        ticker?.cancel()
        ticker = null
        saveNow()
    }

    private fun saveNow() {
        current()?.let(::write)
    }

    private fun write(position: PlaybackPosition) {
        if (position.episodeId == finishedId) return
        scope.launch { writes.withLock { save(position) } }
    }

    companion object {
        const val SAVE_INTERVAL_MS = 5_000L
    }
}
