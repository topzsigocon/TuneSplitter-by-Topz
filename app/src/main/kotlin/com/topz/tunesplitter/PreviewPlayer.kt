package com.topz.tunesplitter

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor

/** Plays one proposed track. Index seeking keeps MP3 positions accurate. */
@OptIn(UnstableApi::class)
class PreviewPlayer(context: Context, onStopped: () -> Unit, onError: () -> Unit) {
    private val player = ExoPlayer.Builder(
        context,
        DefaultMediaSourceFactory(
            context,
            DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING),
        ),
    ).build()
    private var stopMessage: PlayerMessage? = null

    init {
        val attributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        player.setAudioAttributes(attributes, true)
        player.setHandleAudioBecomingNoisy(true)
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) onStopped()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady) onStopped()
            }

            override fun onPlayerError(error: PlaybackException) {
                onError()
            }
        })
    }

    fun play(uri: Uri, startUs: Long, endUs: Long) {
        stopMessage?.cancel()
        player.setMediaItem(MediaItem.fromUri(uri), startUs / 1000)
        stopMessage = player.createMessage { _, _ -> player.pause() }
            .setPosition(endUs / 1000)
            .setLooper(Looper.getMainLooper())
            .send()
        player.prepare()
        player.play()
    }

    val positionUs: Long get() = player.currentPosition * 1000

    fun seek(positionUs: Long) = player.seekTo(positionUs / 1000)

    fun stop() {
        stopMessage?.cancel()
        player.stop()
        player.clearMediaItems()
    }

    fun release() = player.release()
}
