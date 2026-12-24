package app.begoo.dictation

import android.content.Context
import java.io.InputStream

/** Debug builds can read audio from a file; this one always uses the microphone. */
internal object AudioFeed {
    fun open(@Suppress("UNUSED_PARAMETER") context: Context): InputStream? = null
}
