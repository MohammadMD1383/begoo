package app.begoo

import app.begoo.data.Digits
import app.begoo.data.Shortcut
import app.begoo.dictation.TextPolisher
import app.begoo.dictation.countWords
import org.junit.Assert.assertEquals
import org.junit.Test

class TextPolisherTest {
    private fun polish(heard: String, make: () -> TextPolisher = { TextPolisher() }) = make().polish(heard)

    @Test fun `new line keeps the sentence end before it and drops the mark after it`() {
        // Real output of Shenava Rizeh 1.6 for a message dictated with two line breaks.
        assertEquals(
            "سلام مریم!\nفردا ساعت ۱۰ صبح جلسه دارین.\nشماره تلفن من نهصد و دوازده.",
            polish("سلام مریم! خط جدید فردا ساعت ۱۰ صبح جلسه دارین. خط جدید شماره تلفن من نهصد و دوازده."),
        )
        assertEquals("one\ntwo", polish("one new line, two"))
        assertEquals("یک\n\nدو", polish("یک پاراگراف جدید. دو"))
    }

    @Test fun `new line is a space in a one-line field`() {
        assertEquals("یک دو", polish("یک خط جدید دو") { TextPolisher(multiline = false) })
    }

    @Test fun `a trailing new line stays while speaking goes on`() {
        assertEquals("یک\n", polish("یک خط جدید"))
    }

    @Test fun `commands only match whole words`() {
        assertEquals("خط جدیدی کشیدم", polish("خط جدیدی کشیدم"))
        assertEquals("newlines", polish("newlines"))
    }

    @Test fun `commands can be switched off`() {
        assertEquals("یک خط جدید دو", polish("یک خط جدید دو") { TextPolisher(voiceCommands = false) })
    }

    @Test fun `spoken punctuation replaces what the recognizer guessed`() {
        val spoken = { TextPolisher(spokenPunctuation = true) }
        assertEquals("سلام؟ بیست و پنج هزار تومان، ممنون.", polish("سلام علامت سؤال بیست و پنج هزار تومان. ویرگول ممنون نقطه.", spoken))
        assertEquals("یک؛ دو: سه", polish("یک نقطه ویرگول دو دو نقطه سه", spoken))
        assertEquals("Hello, world!", polish("Hello comma world exclamation mark", spoken))
    }

    @Test fun `automatic punctuation can be left out without touching numbers`() {
        assertEquals("سلام خوبی ساعت 10:30 و 3.5 درصد", polish("سلام، خوبی؟ ساعت 10:30 و 3.5 درصد.") { TextPolisher(autoPunctuation = false) })
    }

    @Test fun `digits in either script`() {
        assertEquals("۱۲۳ و ۴۵", polish("123 و ۴۵") { TextPolisher(digits = Digits.Persian) })
        assertEquals("123 و 45", polish("۱۲۳ و ٤٥") { TextPolisher(digits = Digits.Latin) })
    }

    @Test fun `shortcuts match whole phrases, longest first, however they are spaced`() {
        val shortcuts = listOf(Shortcut("ایمیل", "email"), Shortcut("ایمیل من", "me@example.com"), Shortcut("می خوام", "می‌خواهم"))
        val make = { TextPolisher(shortcuts = shortcuts) }
        assertEquals("me@example.com را بنویس", polish("ایمیل من را بنویس", make))
        assertEquals("ایمیلم", polish("ایمیلم", make))
        assertEquals("می‌خواهم", polish("می‌خوام", make))
    }

    @Test fun `shortcut text is typed literally`() {
        assertEquals("cost: \$1 \\n", polish("price") { TextPolisher(shortcuts = listOf(Shortcut("price", "cost: \$1 \\n"))) })
    }

    @Test fun `words are counted with their half-spaces`() {
        assertEquals(4, countWords("متن خودش نوشته می‌شه."))
        assertEquals(3, countWords("don't stop, now!"))
        assertEquals(0, countWords(" .، "))
    }
}
