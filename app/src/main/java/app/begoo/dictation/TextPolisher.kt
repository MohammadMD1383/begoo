package app.begoo.dictation

import app.begoo.data.Digits
import app.begoo.data.Shortcut

/**
 * Turns recognized words into the text to type. It is a pure function of everything heard so far, so
 * it can be run again on every update and the result compared with what is already in the field.
 */
class TextPolisher(
    private val voiceCommands: Boolean = true,
    private val spokenPunctuation: Boolean = false,
    private val autoPunctuation: Boolean = true,
    private val digits: Digits = Digits.AsHeard,
    private val multiline: Boolean = true,
    shortcuts: List<Shortcut> = emptyList(),
) {
    private val shortcuts = shortcuts
        .sortedByDescending { it.spoken.length }
        .map { phrase(it.spoken) to it.written }

    fun polish(heard: String): String {
        var text = heard.replace(SPACES, " ").trim()
        if (!autoPunctuation) text = text.replace(SENTENCE_MARKS, "").replace(SPACES, " ").trim()
        if (spokenPunctuation) for ((pattern, mark) in PUNCTUATION) text = pattern.replace(text) { mark }
        if (voiceCommands) {
            text = PARAGRAPH.replace(text) { if (multiline) "\n\n" else " " }
            text = LINE.replace(text) { if (multiline) "\n" else " " }
        }
        for ((pattern, written) in shortcuts) text = pattern.replace(text) { written }
        text = when (digits) {
            Digits.AsHeard -> text
            Digits.Persian -> text.mapDigits('۰')
            Digits.Latin -> text.mapDigits('0')
        }
        return if (multiline) text.trim(' ') else text.replace('\n', ' ').trim()
    }

    private fun String.mapDigits(zero: Char): String = buildString(length) {
        for (c in this@mapDigits) append(
            when (c) {
                in '0'..'9' -> zero + (c - '0')
                in '۰'..'۹' -> zero + (c - '۰')
                in '٠'..'٩' -> zero + (c - '٠')
                else -> c
            },
        )
    }

    companion object {
        private const val ZWNJ = '\u200c'
        private const val MARKS = ".,!?;:،؛؟…"
        private val SPACES = Regex("[ \\t\\u00a0]+")

        /** Punctuation the recognizer adds by itself; not the dot in "3.5" or the colon in "10:30". */
        private val SENTENCE_MARKS = Regex("[$MARKS](?![0-9۰-۹])")

        /** The words of [spoken], however they are spaced (space or half-space), as whole words. */
        private fun body(spoken: String): String = spoken.trim()
            .split(' ', ZWNJ)
            .filter { it.isNotEmpty() }
            .joinToString("[ $ZWNJ]*") { Regex.escape(it) }

        private const val NOT_IN_WORD_BEFORE = "(?<![\\p{L}\\p{M}\\p{N}$ZWNJ])"
        private const val NOT_IN_WORD_AFTER = "(?![\\p{L}\\p{M}\\p{N}$ZWNJ])"

        private fun phrase(spoken: String) =
            Regex(NOT_IN_WORD_BEFORE + body(spoken) + NOT_IN_WORD_AFTER, RegexOption.IGNORE_CASE)

        /** A command, with the space before it and the punctuation the recognizer put after it. */
        private fun command(vararg spoken: String) = Regex(
            " *$NOT_IN_WORD_BEFORE(?:${spoken.joinToString("|") { body(it) }})$NOT_IN_WORD_AFTER[$MARKS]* *",
            RegexOption.IGNORE_CASE,
        )

        private val LINE = command(
            "خط جدید", "خط بعد", "خط بعدی", "سطر جدید", "سطر بعد", "سطر بعدی",
            "new line", "newline", "next line",
        )
        private val PARAGRAPH = command("پاراگراف جدید", "پاراگراف بعد", "پاراگراف بعدی", "new paragraph", "next paragraph")

        /** A spoken mark replaces whatever the recognizer wrote around it. */
        private fun mark(vararg spoken: String) = Regex(
            "[ $MARKS]*$NOT_IN_WORD_BEFORE(?:${spoken.joinToString("|") { body(it) }})$NOT_IN_WORD_AFTER[$MARKS]*",
            RegexOption.IGNORE_CASE,
        )

        private val PUNCTUATION: List<Pair<Regex, String>> = listOf(
            mark("علامت سوال", "علامت سؤال") to "؟",
            mark("علامت تعجب") to "!",
            mark("نقطه ویرگول") to "؛",
            mark("دو نقطه", "دونقطه") to ":",
            mark("سه نقطه") to "…",
            mark("نقطه") to ".",
            mark("ویرگول", "کاما") to "،",
            mark("question mark") to "?",
            mark("exclamation mark", "exclamation point") to "!",
            mark("semicolon") to ";",
            mark("colon") to ":",
            mark("comma") to ",",
            mark("full stop", "period") to ".",
        )
    }
}

/** Counts words the way people do: runs of letters or digits, with half-spaces inside. */
fun countWords(text: String): Int = WORD.findAll(text).count()

private val WORD = Regex("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}\\u200c'’]*")
