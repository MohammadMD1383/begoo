package app.begoo

import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import app.begoo.typing.FieldWriter
import app.begoo.typing.NodeAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Typing on phones older than Android 13, into real text fields. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [28, 32])
class NodeAccessTest {
    /** Reports its placeholder the way Telegram's EditTextBoldCursor does. */
    private class TelegramField(context: Context) : EditText(context) {
        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            if (text.isEmpty()) info.text = PLACEHOLDER else info.hintText = PLACEHOLDER
        }
    }

    private val context: Context get() = RuntimeEnvironment.getApplication()

    /** The field as an accessibility service sees it; the node follows the field after every action. */
    private fun writer(field: EditText): FieldWriter {
        val node = field.createAccessibilityNodeInfo()
        shadowOf(node).setOnPerformActionListener { action, arguments ->
            field.performAccessibilityAction(action, arguments).also {
                val now = field.createAccessibilityNodeInfo()
                node.text = now.text
                node.isShowingHintText = now.isShowingHintText
                node.setTextSelection(now.textSelectionStart, now.textSelectionEnd)
                node.actionList.toList().forEach(node::removeAction)
                now.actionList.forEach(node::addAction)
            }
        }
        return FieldWriter(NodeAccess(node), wordByWord = true)
    }

    @Test fun `a placeholder reported as text is not typed`() {
        val field = TelegramField(context)
        assertEquals(PLACEHOLDER, field.createAccessibilityNodeInfo().text.toString())
        val writer = writer(field)
        writer.show("سلام.", "سلام.")
        assertTrue(writer.finish("سلام. خوبی؟"))
        assertEquals("سلام. خوبی؟", field.text.toString())
        assertTrue(writer.undo())
        assertEquals("", field.text.toString())
        assertTrue(writer.finish("دوباره"))
        assertEquals("دوباره", field.text.toString())
    }

    @Test fun `text that is really there is kept, even if it reads like the placeholder`() {
        val field = TelegramField(context).apply { setText(PLACEHOLDER); setSelection(PLACEHOLDER.length) }
        assertTrue(writer(field).finish("سلام"))
        assertEquals("$PLACEHOLDER سلام", field.text.toString())
    }

    @Test fun `text without a cursor is kept`() {
        val field = EditText(context).apply { setText("one"); text.let(android.text.Selection::removeSelection) }
        assertEquals(-1, field.createAccessibilityNodeInfo().textSelectionStart)
        assertTrue(writer(field).finish("two"))
        assertEquals("one two", field.text.toString())
    }

    @Test fun `an ordinary hint is not typed`() {
        val field = EditText(context).apply { hint = PLACEHOLDER }
        assertTrue(writer(field).finish("سلام"))
        assertEquals("سلام", field.text.toString())
    }

    private companion object {
        const val PLACEHOLDER = "پیام"
    }
}
