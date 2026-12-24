package app.begoo.typing

/**
 * Keeps one dictation up to date in a text field. It only ever touches text it typed itself: before
 * each correction it checks that this text still ends at the cursor, and if the person has moved on
 * or edited it, from then on it only adds new words.
 */
class FieldWriter(private val field: FieldAccess, private val wordByWord: Boolean) {
    /** What this dictation has put before the cursor and may still correct. */
    private var typed = ""

    /** How many words were typed before the person took over; they are left alone. */
    private var handedOver = 0
    private var lead: String? = null

    /** True if some of the dictation is in the field. */
    val hasTyped: Boolean get() = typed.isNotEmpty() || handedOver > 0

    fun show(settled: String, live: String) {
        val wanted = if (wordByWord && field.live) live else settled
        if (wanted.isNotEmpty()) put(wanted, last = false)
    }

    /** Types the final text. False if the field did not take it. */
    fun finish(text: String): Boolean = put(text, last = true) && (typed.isEmpty() || isAtCursor())

    /** Takes the dictation out of the field again. False if it is not at the cursor any more. */
    fun undo(): Boolean {
        if (handedOver > 0 || typed.isEmpty()) return typed.isEmpty()
        if (!isAtCursor()) return false
        return field.edit(typed.length, "").also { if (it) typed = "" }
    }

    private fun put(text: String, last: Boolean): Boolean {
        if (typed.isNotEmpty() && !isAtCursor()) {
            handedOver += typed.split(WHITESPACE).count { it.isNotEmpty() }
            typed = ""
            lead = null
        }
        val rest = if (handedOver == 0) text else text.trimStart().split(WHITESPACE, handedOver + 1).getOrElse(handedOver) { "" }
        if (rest.isEmpty()) return true
        val around by lazy(LazyThreadSafetyMode.NONE) { field.around(CONTEXT) }
        val before = lead ?: Spacing.before(around?.first?.lastOrNull(), rest).also { lead = it }
        val wanted = before + rest + if (last) Spacing.after(around?.second?.firstOrNull(), rest) else ""
        val edit = TailEdit.between(typed, wanted)
        if (edit.isNothing) return true
        if (!field.edit(edit.delete, edit.insert)) return false
        typed = wanted
        return true
    }

    private fun isAtCursor(): Boolean {
        val n = typed.length.coerceAtMost(CONTEXT)
        val before = field.around(n)?.first ?: return true // the field does not tell; trust it
        // Fields may change spaces and line breaks to their liking.
        return before.withoutSpaces().endsWith(typed.takeLast(n).withoutSpaces())
    }

    private fun String.withoutSpaces() = filterNot { it.isWhitespace() }

    private companion object {
        const val CONTEXT = 200
        val WHITESPACE = Regex("\\s+")
    }
}
