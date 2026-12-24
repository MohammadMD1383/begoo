package app.begoo.typing

/** The smallest change at the end of a text: take [delete] characters away, then add [insert]. */
data class TailEdit(val delete: Int, val insert: String) {
    val isNothing: Boolean get() = delete == 0 && insert.isEmpty()

    companion object {
        fun between(old: String, new: String): TailEdit {
            var same = 0
            val limit = minOf(old.length, new.length)
            while (same < limit && old[same] == new[same]) same++
            // Never cut an emoji in half.
            if (same > 0 && old[same - 1].isHighSurrogate()) same--
            return TailEdit(old.length - same, new.substring(same))
        }
    }
}

/** The spaces a dictation needs so that it does not run into the text around the cursor. */
object Spacing {
    private const val OPENING = "([{«\"'“‘/@#"
    private const val CLOSING = ".,!?;:،؛؟…)]}»”’"

    fun before(previous: Char?, text: String): String = when {
        previous == null || previous.isWhitespace() || previous in OPENING || previous == '\u200c' -> ""
        text.isEmpty() || text[0].isWhitespace() || text[0] in CLOSING -> ""
        else -> " "
    }

    fun after(next: Char?, text: String): String =
        if (next != null && next.isLetterOrDigit() && text.isNotEmpty() && !text.last().isWhitespace()) " " else ""
}
