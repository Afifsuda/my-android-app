package com.andro.cctv.core

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

object AudioEngine {
    const val SAMPLE_RATE = 16000
    const val CHANNEL_IN = AudioFormat.CHANNEL_IN_MONO
    const val CHANNEL_OUT = AudioFormat.CHANNEL_OUT_MONO
    const val ENCODING = AudioFormat.ENCODING_PCM_16BIT

    private fun createRecorder(): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_IN, ENCODING)
        if (minBuf <= 0) return null
        val bufSize = maxOf(minBuf * 2, 4096)
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.MIC
        )
        for (src in sources) {
            try {
                @SuppressLint("MissingPermission")
                val rec = AudioRecord(src, SAMPLE_RATE, CHANNEL_IN, ENCODING, bufSize)
                if (rec.state == AudioRecord.STATE_INITIALIZED) return rec
                rec.release()
            } catch (_: SecurityException) {
                return null
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun createPlayer(): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, CHANNEL_OUT, ENCODING)
        if (minBuf <= 0) return null
        val bufSize = maxOf(minBuf * 2, 4096)
        return try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(ENCODING)
                .setChannelMask(CHANNEL_OUT)
                .build()
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) {
            null
        }
    }

    fun streamMicTo(output: OutputStream, running: AtomicBoolean) {
        streamMicTo(output) { running.get() }
    }

    fun streamMicTo(output: OutputStream, isRunning: () -> Boolean) {
        val recorder = createRecorder() ?: return
        val buffer = ByteArray(1280) // 40ms @ 16kHz 16-bit mono
        try {
            recorder.startRecording()
            while (isRunning()) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read > 0) {
                    output.write(buffer, 0, read)
                    output.flush()
                } else if (read < 0) {
                    break
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
    }

    fun playStream(input: InputStream, running: AtomicBoolean) {
        playStream(input) { running.get() }
    }

    fun playStream(input: InputStream, isRunning: () -> Boolean) {
        val player = createPlayer() ?: return
        val buffer = ByteArray(1280)
        try {
            player.play()
            while (isRunning()) {
                val read = input.read(buffer)
                if (read <= 0) break
                player.write(buffer, 0, read)
            }
        } catch (_: Exception) {
        } finally {
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }
}
