package app.begoo.engine

import org.json.JSONArray
import org.json.JSONObject

/** What the recognizer reports, as text. */
sealed interface RecognizerEvent {
    /** Final words, after all earlier ones. */
    data class Commit(val text: String) : RecognizerEvent

    /** Replaces every committed word of the dictation. */
    data class Replace(val text: String) : RecognizerEvent

    /** The words that can still change, replacing the previous ones. */
    data class Partial(val text: String) : RecognizerEvent

    companion object {
        fun parse(json: String): List<RecognizerEvent> {
            val events = JSONArray(json)
            return (0 until events.length()).mapNotNull { i ->
                val event = events.getJSONObject(i)
                when (event.optString("type")) {
                    "commit" -> Commit(join(event.words("words")))
                    "replace" -> Replace(join(event.words("words")))
                    "partial" -> Partial(join(event.words("open") + event.words("tail")).removeOpenEnd())
                    else -> null // "eou" and whatever later engines add
                }
            }
        }

        private fun JSONObject.words(key: String): List<JSONObject> {
            val array = optJSONArray(key) ?: return emptyList()
            return List(array.length()) { array.getJSONObject(it) }
        }

        private fun join(words: List<JSONObject>): String = buildString {
            for (word in words) {
                val text = word.optString("text")
                if (isNotEmpty() && !word.optBoolean("join") && !endsWith("\n")) append(' ')
                append(text)
            }
        }

        /** In a pause the engine marks an unfinished sentence with "..."; that is a hint, not dictated text. */
        private fun String.removeOpenEnd(): String = removeSuffix("...").removeSuffix("…")
    }
}
