package de.koehntopp.streamcast.player

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PlayerUiState(
    val isConnected: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val mediaUri: String? = null,
    val mediaTitle: String? = null,
    /** User-readable reason playback failed; null while all is well. */
    val error: String? = null,
)

/** The slice of playback the ViewModel needs; [PlayerManager] implements it. */
interface PlaybackUi {
    val state: StateFlow<PlayerUiState>
    /** Loads an episode and starts it at [startMs]. */
    fun play(episodeId: String, uri: String, startMs: Long)
    fun playPause()
    fun skip(deltaMs: Long)
    fun seekTo(positionMs: Long)
    /** Stops and empties the player, e.g. when the playing show is removed. */
    fun stopAndClear()
    /** Disconnects from the service; whatever is playing keeps playing. */
    fun release()
}

/**
 * Binds to [PlaybackService] through a MediaBrowser and republishes player
 * state as a [StateFlow] the UI can collect.
 *
 * media3 1.11 has no synchronous connect: [MediaBrowser.Builder.buildAsync]
 * returns a future that completes on the main executor, so the connection is
 * set up in a callback there.
 */
class PlayerManager(context: Context) : PlaybackUi {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val appContext = context.applicationContext
    private var controller: MediaController? = null
    private var connection: ListenableFuture<MediaBrowser>? = null

    private val _state = MutableStateFlow(PlayerUiState())
    override val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            pushState()
        }
    }

    /** True once the position polling coroutine is running; main-thread only. */
    private var polling = false

    /** Starts the asynchronous connection to the playback service. */
    fun connect() {
        val sessionToken = SessionToken(
            appContext,
            ComponentName(appContext, PlaybackService::class.java),
        )
        val future = MediaBrowser.Builder(appContext, sessionToken).buildAsync()
        connection = future
        future.addListener(
            {
                val browser = runCatching { future.get() }.getOrNull() ?: return@addListener
                onConnected(browser)
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    private fun onConnected(browser: MediaBrowser) {
        if (controller != null) {
            browser.release()
            return
        }
        controller = browser
        browser.addListener(listener)
        pushState()
        if (!polling) {
            polling = true
            scope.launch {
                while (true) {
                    pushState()
                    delay(250)
                }
            }
        }
    }

    override fun release() {
        scope.cancel()
        controller?.removeListener(listener)
        controller = null
        // Also covers a connection that is still being set up.
        connection?.let { MediaController.releaseFuture(it) }
        connection = null
        polling = false
        _state.value = PlayerUiState()
    }

    override fun play(episodeId: String, uri: String, startMs: Long) {
        val c = controller ?: return
        // The service saves positions under the media id.
        val item = MediaItem.Builder().setMediaId(episodeId).setUri(uri).build()
        c.setMediaItem(item, startMs)
        c.prepare()
        c.play()
    }

    override fun playPause() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
            return
        }
        // play() alone does nothing after an error or at the end.
        when (c.playbackState) {
            Player.STATE_IDLE -> c.prepare()
            Player.STATE_ENDED -> c.seekToDefaultPosition()
        }
        c.play()
    }

    override fun skip(deltaMs: Long) {
        val c = controller ?: return
        val duration = c.duration
        val target = c.currentPosition + deltaMs
        c.seekTo(
            if (duration > 0) target.coerceIn(0, duration) else target.coerceAtLeast(0),
        )
    }

    override fun seekTo(positionMs: Long) {
        val c = controller ?: return
        val duration = c.duration
        c.seekTo(if (duration > 0) positionMs.coerceIn(0, duration) else positionMs.coerceAtLeast(0))
    }

    override fun stopAndClear() {
        val c = controller ?: return
        c.pause()
        c.stop()
        c.clearMediaItems()
    }

    private fun pushState() {
        val c = controller
        if (c == null) {
            _state.value = PlayerUiState()
            return
        }
        _state.value = PlayerUiState(
            isConnected = true,
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = if (c.duration > 0) c.duration else 0,
            bufferedMs = c.bufferedPosition.coerceAtLeast(0),
            mediaUri = c.currentMediaItem?.localConfiguration?.uri?.toString(),
            mediaTitle = c.mediaMetadata.title?.toString(),
            error = c.playerError?.let(::describe),
        )
    }

    private fun describe(error: PlaybackException): String = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> "Could not reach the audio server. Check your connection"

        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        -> "This episode's audio is not available"

        else -> "Could not play this episode"
    }
}