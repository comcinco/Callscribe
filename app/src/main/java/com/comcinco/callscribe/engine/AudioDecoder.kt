// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.engine

import com.comcinco.callscribe.R
import com.comcinco.callscribe.Problem
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import kotlin.math.abs

/** Pasa cualquier audio que entienda el móvil a PCM s16 mono de 16 kHz. */
object AudioDecoder {
    const val RATE = 16000

    /** [peaks]: picos de 0 a 32767, tantos por segundo como se hayan pedido. */
    class Result(val durationMs: Long, val peaks: List<Int>)

    /** Sin [output] solo se sacan los picos. */
    fun decode(input: File, output: File?, peaksPerSecond: Int = 10, progress: ProgressListener): Result {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(input.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw Problem(R.string.e_no_audio)
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                return run(extractor, codec, format, Writer(output, RATE / peaksPerSecond), progress)
            } finally {
                codec.release()
            }
        } finally {
            extractor.release()
        }
    }

    private class Writer(file: File?, private val window: Int) : AutoCloseable {
        private val out = file?.outputStream()
        private val buf = ByteArray(1 shl 16)
        private var used = 0
        val peaks = mutableListOf<Int>()
        var samples = 0L
        private var peak = 0

        fun write(x: Float) {
            val v = (x * 32767f).toInt().coerceIn(-32768, 32767)
            if (used == buf.size) flush()
            buf[used++] = v.toByte()
            buf[used++] = (v shr 8).toByte()
            peak = maxOf(peak, abs(v))
            if (++samples % window == 0L) {
                peaks += peak
                peak = 0
            }
        }

        private fun flush() {
            out?.write(buf, 0, used)
            used = 0
        }

        override fun close() {
            out.use { flush() }
        }
    }

    private fun run(
        ex: MediaExtractor, codec: MediaCodec, format: MediaFormat, writer: Writer, progress: ProgressListener,
    ): Result {
        val totalUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var float = false
        var resampler: Resampler? = null
        var mono = FloatArray(0)
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        writer.use { w ->
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    val newRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (newRate != rate) {
                        resampler?.finish(w::write)
                        resampler = null
                        rate = newRate
                    }
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    if (info.size > 0) {
                        val b = codec.getOutputBuffer(o)!!
                        b.position(info.offset).limit(info.offset + info.size)
                        val frames = info.size / (channels * if (float) 4 else 2)
                        if (mono.size < frames) mono = FloatArray(frames)
                        downmix(b.order(ByteOrder.nativeOrder()), mono, frames, channels, float)
                        val r = resampler ?: Resampler(rate, RATE).also { resampler = it }
                        r.push(mono, frames, w::write)
                    }
                    codec.releaseOutputBuffer(o, false)
                    val p = if (totalUs > 0) (info.presentationTimeUs.toFloat() / totalUs).coerceIn(0f, 1f) else 0f
                    if (!progress.onProgress(p)) throw CancellationException()
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            resampler?.finish(w::write)
            if (w.samples == 0L) throw Problem(R.string.e_empty_audio)
            return Result(w.samples * 1000 / RATE, w.peaks)
        }
    }

    private fun downmix(b: ByteBuffer, out: FloatArray, frames: Int, channels: Int, float: Boolean) {
        if (float) {
            val f = b.asFloatBuffer()
            for (i in 0 until frames) {
                var s = 0f
                repeat(channels) { s += f.get() }
                out[i] = s / channels
            }
        } else {
            val f = b.asShortBuffer()
            for (i in 0 until frames) {
                var s = 0f
                repeat(channels) { s += f.get() }
                out[i] = s / (channels * 32768f)
            }
        }
    }
}
