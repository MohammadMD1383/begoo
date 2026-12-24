package app.begoo

import app.begoo.typing.FieldAccess
import app.begoo.typing.FieldWriter
import app.begoo.typing.Spacing
import app.begoo.typing.TailEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldWriterTest {
    /** A text field with a cursor. */
    private class FakeField(var text: String = "", var cursor: Int = text.length, override val live: Boolean = true) : FieldAccess {
        var accepts = true
        var edits = 0
        override fun around(n: Int) = text.take(cursor).takeLast(n) to text.drop(cursor).take(n)
        override fun edit(delete: Int, insert: String): Boolean {
            edits++
            if (!accepts) return false
            text = text.take(cursor - delete) + insert + text.drop(cursor)
            cursor += insert.length - delete
            return true
        }
        fun type(s: String) { text = text.take(cursor) + s + text.drop(cursor); cursor += s.length }
    }

    @Test fun `live words are corrected in place`() {
        val field = FakeField()
        val writer = FieldWriter(field, wordByWord = true)
        writer.show("", "دیگه توضیح")
        writer.show("", "دیگه تایپ")
        writer.show("دیگه تایپ نکن.", "دیگه تایپ نکن. حرف")
        assertEquals("دیگه تایپ نکن. حرف", field.text)
        assertTrue(writer.finish("دیگه تایپ نکن. حرف بزن."))
        assertEquals("دیگه تایپ نکن. حرف بزن.", field.text)
    }

    @Test fun `without live typing only settled text appears`() {
        val field = FakeField(live = false)
        val writer = FieldWriter(field, wordByWord = true)
        writer.show("", "سلام")
        assertEquals("", field.text)
        writer.show("سلام.", "سلام. خوبی")
        assertEquals("سلام.", field.text)
    }

    @Test fun `spaces fit the text around the cursor`() {
        val field = FakeField("سلامدنیا", cursor = 4)
        FieldWriter(field, true).finish("به")
        assertEquals("سلام به دنیا", field.text)
        val second = FakeField("سلام ")
        FieldWriter(second, true).finish("دنیا")
        assertEquals("سلام دنیا", second.text)
        val third = FakeField("سلام")
        FieldWriter(third, true).finish("\nدنیا")
        assertEquals("سلام\nدنیا", third.text)
    }

    @Test fun `typing by hand in the middle is never overwritten`() {
        val field = FakeField()
        val writer = FieldWriter(field, true)
        writer.show("", "one two")
        field.type(" X")
        writer.show("one two three.", "one two three.")
        assertEquals("one two X three.", field.text)
        assertTrue(writer.finish("one two three. four"))
        assertEquals("one two X three. four", field.text)
        assertFalse("text the person continued is theirs", writer.undo())
    }

    @Test fun `undo takes out exactly the dictation`() {
        val field = FakeField("پیش پس", cursor = 4)
        val writer = FieldWriter(field, true)
        writer.show("", "یک دو")
        writer.finish("یک دو سه")
        assertTrue(writer.undo())
        assertEquals("پیش پس", field.text)
        assertEquals(4, field.cursor)
    }

    @Test fun `a field that refuses text is reported`() {
        val field = FakeField().apply { accepts = false }
        assertFalse(FieldWriter(field, true).finish("سلام"))
    }

    @Test fun `unchanged text causes no edits`() {
        val field = FakeField()
        val writer = FieldWriter(field, true)
        writer.show("", "سلام")
        writer.show("", "سلام")
        assertEquals(1, field.edits)
    }

    @Test fun `edits never split an emoji`() {
        assertEquals(TailEdit(2, "😁"), TailEdit.between("a😀", "a😁"))
        assertEquals(TailEdit(1, "d e"), TailEdit.between("abc", "abd e"))
        assertTrue(TailEdit.between("x", "x").isNothing)
    }

    @Test fun `no space after an opening mark or before a closing one`() {
        assertEquals("", Spacing.before('(', "a"))
        assertEquals("", Spacing.before('a', "، b"))
        assertEquals(" ", Spacing.before('a', "b"))
        assertEquals("", Spacing.before(null, "b"))
    }
}
