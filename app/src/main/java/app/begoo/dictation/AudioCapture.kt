package app.begoo.dictation

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import java.io.IOException
import java.io.InputStream
import kotlin.concurrent.thread
import kotlin.math.log10
import kotlin.math.sqrt

/** Reads the microphone as 16 kHz mono PCM16 on its own thread, 80 ms at a time. */
class AudioCapture(private val context: Context, private val listener: Listener) {
    interface Listener {
        /** [level] is the loudness, 0..1. */
        fun onAudio(pcm: ByteArray, level: Float)
        fun onAudioError(error: IOException)
    }

    @Volatile private var running = false
    private var worker: Thread? = null

    /** The caller has checked for the microphone permission. */
    fun start() {
        check(!running)
        running = true
        worker = thread(name = "begoo-mic") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            try {
                val feed = AudioFeed.open(context)
                if (feed != null) readFeed(feed) else readMicrophone()
            } catch (e: IOException) {
                listener.onAudioError(e)
            } catch (e: SecurityException) {
                listener.onAudioError(IOException("microphone not allowed", e))
            }
        }
    }

    /** Returns once the last audio has been handed over. */
    fun stop() {
        running = false
        worker?.join(STOP_TIMEOUT)
        worker = null
    }

    @SuppressLint("MissingPermission")
    private fun readMicrophone() {
        val smallest = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (smallest <= 0) throw IOException("this phone cannot record at 16 kHz")
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(smallest, CHUNK_BYTES * 8),
            )
        } catch (e: IllegalArgumentException) {
            throw IOException("the microphone is not available", e)
        }
        try {
            if (record.state != AudioRecord.STATE_INITIALIZED) throw IOException("the microphone is not available")
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IOException("the microphone is in use")
            while (running) {
                val chunk = ByteArray(CHUNK_BYTES)
                val n = record.read(chunk, 0, chunk.size)
                if (n < 0) throw IOException("the microphone stopped ($n)")
                if (n > 0) deliver(if (n == chunk.size) chunk else chunk.copyOf(n))
            }
        } catch (e: IllegalStateException) {
            throw IOException("the microphone is not available", e)
        } finally {
            record.release()
        }
    }

    private fun readFeed(feed: InputStream) = feed.use {
        while (running) {
            val chunk = ByteArray(CHUNK_BYTES)
            val n = it.read(chunk)
            deliver(if (n > 0) chunk.copyOf(n) else chunk)
            Thread.sleep(CHUNK_MILLIS)
        }
    }

    private fun deliver(pcm: ByteArray) = listener.onAudio(pcm, loudness(pcm))

    companion object {
        const val RATE = 16_000
        private const val CHUNK_MILLIS = 80L
        private const val CHUNK_BYTES = (RATE * CHUNK_MILLIS / 1000 * 2).toInt()
        private const val STOP_TIMEOUT = 1_000L

        /** Speech runs from about -50 dB (whispered) to -15 dB (loud), spread over 0..1. */
        fun loudness(pcm: ByteArray): Float {
            var sum = 0.0
            var i = 0
            while (i + 1 < pcm.size) {
                val s = ((pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)) / 32768.0
                sum += s * s
                i += 2
            }
            val rms = sqrt(sum / (pcm.size / 2).coerceAtLeast(1))
            return ((20 * log10(rms.coerceAtLeast(1e-6)) + 50) / 35).toFloat().coerceIn(0f, 1f)
        }

        fun millis(bytes: Long): Long = bytes / 2 * 1000 / RATE
    }
}
