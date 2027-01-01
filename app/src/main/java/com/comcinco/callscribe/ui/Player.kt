// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.ui

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import java.io.File

/** Reproductor de una llamada con estado observable desde Compose. */
@androidx.annotation.OptIn(UnstableApi::class)
class CallPlayer(context: Context, file: File, private val durationMs: Long) {
    var playing by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var failed by mutableStateOf(false)
        private set

    /** Donde se para solo al escuchar un mensaje suelto. */
    private var stopMs = Long.MAX_VALUE

    private val exo = ExoPlayer.Builder(context)
        .setMediaSourceFactory(
            // Algunas grabaciones (AMR, AAC suelto, MP3) no traen índice y sin esto no se podría saltar.
            DefaultMediaSourceFactory(context, DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true))
        )
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    init {
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                tick()
            }

            override fun onPlayerError(error: PlaybackException) {
                failed = true
            }
        })
        exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        exo.prepare()
    }

    /** Se llama en cada fotograma mientras suena. */
    fun tick() {
        positionMs = exo.currentPosition.coerceIn(0, durationMs)
        if (positionMs >= stopMs) {
            stopMs = Long.MAX_VALUE
            exo.pause()
        }
    }

    fun toggle() {
        stopMs = Long.MAX_VALUE
        if (exo.isPlaying) {
            exo.pause()
            return
        }
        if (exo.playbackState == Player.STATE_ENDED) seek(0)
        exo.play()
    }

    fun play() = exo.play()

    fun pause() = exo.pause()

    /** Solo ese tramo, para comprobar de oído los tiempos de un mensaje. */
    fun playSpan(from: Long, to: Long) {
        seek(from)
        stopMs = to
        exo.play()
    }

    fun seek(ms: Long) {
        stopMs = Long.MAX_VALUE
        val to = ms.coerceIn(0, durationMs)
        exo.seekTo(to)
        positionMs = to
    }

    fun nextSpeed() {
        speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size]
        exo.setPlaybackSpeed(speed)
    }

    fun release() = exo.release()

    private companion object {
        val SPEEDS = listOf(1f, 1.5f, 2f)
    }
}
