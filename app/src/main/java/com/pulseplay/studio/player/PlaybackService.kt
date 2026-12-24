package com.pulseplay.studio.player

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.pulseplay.studio.data.AudioFocusBehavior
import com.pulseplay.studio.data.StorageManager

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private lateinit var storage: StorageManager

    override fun onCreate() {
        super.onCreate()
        storage = StorageManager(this)
        val settings = storage.loadSettings()
        val handleFocus = settings.audioFocusBehavior != AudioFocusBehavior.IGNORE

        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                handleFocus
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                pushWidget(player, isPlaying)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                pushWidget(player, player.isPlaying)
            }
        })

        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val settings = storage.loadSettings()
        val player = mediaSession?.player
        if (!settings.continueInBackground) {
            player?.pause()
            player?.stop()
            stopSelf()
            return
        }
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val player = mediaSession?.player
        when (intent?.action) {
            PulsePlayWidgetProvider.ACTION_PLAY_PAUSE -> player?.let {
                if (it.isPlaying) it.pause() else if (it.mediaItemCount > 0) it.play()
                pushWidget(it, it.isPlaying)
            }
            PulsePlayWidgetProvider.ACTION_NEXT -> player?.let {
                if (it.hasNextMediaItem()) it.seekToNextMediaItem()
            }
            PulsePlayWidgetProvider.ACTION_PREV -> player?.let {
                if (it.hasPreviousMediaItem()) it.seekToPreviousMediaItem()
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun pushWidget(player: Player, isPlaying: Boolean) {
        val meta = player.currentMediaItem?.mediaMetadata
        val title = meta?.title?.toString()?.takeIf { it.isNotBlank() } ?: "PulsePlay Studio"
        val artist = meta?.artist?.toString()?.takeIf { it.isNotBlank() } ?: "Tap to open library"
        storage.saveLastPlayed(title, artist, isPlaying)
        PulsePlayWidgetProvider.updateAllWidgets(this, title, artist, isPlaying)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
