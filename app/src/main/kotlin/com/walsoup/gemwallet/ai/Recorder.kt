package com.walsoup.gemwallet.ai

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

/** Records speech as the 16 kHz mono WAV the model accepts. Nothing is written to disk. */
object Recorder {
    const val MAX_SECONDS = 90
    private const val RATE = 16_000
    private const val BYTES_PER_SECOND = RATE * 2

    /** Runs until [stop] says so or the time is up. Null when the microphone can't be used. Call off the main thread. */
    @SuppressLint("MissingPermission")
    suspend fun record(stop: () -> Boolean, onSecond: (Int) -> Unit): String? {
        val buffer = ByteArray(BYTES_PER_SECOND / 10)
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return null
        val mic = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, BYTES_PER_SECOND))
        } catch (e: SecurityException) {
            return null
        }
        try {
            if (mic.state != AudioRecord.STATE_INITIALIZED) return null
            mic.startRecording()
            val pcm = ByteArrayOutputStream()
            var second = 0
            while (currentCoroutineContext().isActive && !stop() && pcm.size() < MAX_SECONDS * BYTES_PER_SECOND) {
                val read = mic.read(buffer, 0, buffer.size)
                if (read <= 0) return null
                pcm.write(buffer, 0, read)
                if (pcm.size() / BYTES_PER_SECOND != second) { second = pcm.size() / BYTES_PER_SECOND; onSecond(second) }
            }
            return Base64.encodeToString(wav(pcm.toByteArray()), Base64.NO_WRAP)
        } finally {
            mic.release()
        }
    }

    fun wav(pcm: ByteArray): ByteArray = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVEfmt ".toByteArray())
        .putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(BYTES_PER_SECOND).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(pcm.size).put(pcm).array()
}
