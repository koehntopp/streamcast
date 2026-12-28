package de.koehntopp.streamcast.player

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import de.koehntopp.streamcast.StreamCastApp

/**
 * Background playback. Media3 posts the media notification itself, so the
 * service owns the player, the session, and saving the listening position.
 */
class PlaybackService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    private var positionSaver: PositionSaver? = null

    override fun onCreate() {
        super.onCreate()
        val exoPlayer = buildPlayer()
        player = exoPlayer
        positionSaver = attachPositionSaver(exoPlayer)
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, exoPlayer)
            .setId(SESSION_ID)
            .setSessionActivity(sessionActivity)
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun buildPlayer(): ExoPlayer {
        // Podcast links often redirect between http and https via trackers.
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        val speech = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        return ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)),
            )
            // Pause for calls and navigation prompts instead of talking over them.
            .setAudioAttributes(speech, /* handleAudioFocus = */ true)
            // Pause when Bluetooth or headphones disconnect.
            .setHandleAudioBecomingNoisy(true)
            // Keep streaming with the screen off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    private fun attachPositionSaver(exoPlayer: ExoPlayer): PositionSaver {
        val container = (application as StreamCastApp).container
        val saver = PositionSaver(
            scope = container.appScope,
            current = {
                exoPlayer.currentMediaItem?.let {
                    PlaybackPosition(it.mediaId, exoPlayer.currentPosition)
                }
            },
            save = { container.libraryRepository.updatePosition(it.episodeId, it.positionMs) },
            markListened = { container.libraryRepository.markListened(it) },
        )
        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = saver.onPlayingChanged(isPlaying)

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) saver.onEnded()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                val left = oldPosition.mediaItem
                when {
                    left != null && left.mediaId != newPosition.mediaItem?.mediaId ->
                        saver.onEpisodeLeft(PlaybackPosition(left.mediaId, oldPosition.positionMs))

                    reason == Player.DISCONTINUITY_REASON_SEEK -> saver.onSeek()
                }
            }
        })
        return saver
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Stop when the app is swiped away and nothing is playing. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val exoPlayer = player
        if (exoPlayer == null ||
            !exoPlayer.playWhenReady ||
            exoPlayer.mediaItemCount == 0 ||
            exoPlayer.playbackState == ExoPlayer.STATE_ENDED
        ) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        positionSaver?.stop()
        positionSaver = null
        session?.release()
        session = null
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        const val SESSION_ID = "streamcast-player"
    }
}
