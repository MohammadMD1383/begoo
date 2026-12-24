package app.begoo.dictation

import android.content.Context
import java.io.File
import java.io.InputStream

/**
 * Debug builds dictate from files/feed.wav (16 kHz mono PCM16) when it exists, in place of the
 * microphone: an emulator has none. See docs/TESTING.md.
 */
internal object AudioFeed {
    private const val WAV_HEADER = 44L

    fun open(context: Context): InputStream? =
        File(context.filesDir, "feed.wav").takeIf { it.isFile }?.inputStream()?.apply { skip(WAV_HEADER) }
}
