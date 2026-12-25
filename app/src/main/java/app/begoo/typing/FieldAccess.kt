package app.begoo.typing

import android.accessibilityservice.InputMethod
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi

/** One way of editing the text field that has the cursor. Not for the main thread: calls wait for the other app. */
interface FieldAccess {
    /** True if small corrections are cheap and invisible enough to type word by word. */
    val live: Boolean

    /** Up to [n] characters on each side of the cursor, or null if the field does not say. */
    fun around(n: Int): Pair<String, String>?

    /** Deletes [delete] characters before the cursor and types [insert]. False if the field refused. */
    fun edit(delete: Int, insert: String): Boolean
}

/**
 * Android 13 and newer: the same connection a keyboard uses. Asks for it every time, since apps restart
 * input whenever they like, and an old connection swallows text without a word.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class ConnectionAccess(private val current: () -> InputMethod.AccessibilityInputConnection?) : FieldAccess {
    override val live get() = true

    override fun around(n: Int): Pair<String, String>? {
        val s = current()?.getSurroundingText(n, n, 0) ?: return null
        val text = s.text.toString()
        val start = minOf(s.selectionStart, s.selectionEnd).coerceIn(0, text.length)
        val end = maxOf(s.selectionStart, s.selectionEnd).coerceIn(0, text.length)
        return text.substring(0, start) to text.substring(end)
    }

    override fun edit(delete: Int, insert: String): Boolean {
        val connection = current() ?: return false
        if (delete > 0) connection.deleteSurroundingText(delete, 0)
        if (insert.isNotEmpty()) connection.commitText(insert, 1, null)
        return true
    }
}

/** Older phones, and fields without a keyboard connection: replaces the field's whole text. */
class NodeAccess(private val node: AccessibilityNodeInfo) : FieldAccess {
    override val live get() = false

    private class Content(val text: String, val start: Int, val end: Int)

    private fun content(): Content? {
        if (!node.refresh()) return null
        val text = if (showsPlaceholder()) "" else node.text?.toString().orEmpty()
        val a = node.textSelectionStart
        val b = node.textSelectionEnd
        if (a < 0 || b < 0) return Content(text, text.length, text.length)
        return Content(text, minOf(a, b).coerceAtMost(text.length), maxOf(a, b).coerceAtMost(text.length))
    }

    /**
     * Telegram, among others, draws its own placeholder and reports it as the text of the empty field, without
     * saying that it is a hint. Android gives any view that has text a selection and the action to change it,
     * so text with neither is not really there.
     */
    private fun showsPlaceholder(): Boolean = node.isShowingHintText ||
        (node.textSelectionStart < 0 && node.textSelectionEnd < 0 &&
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_SELECTION !in node.actionList)

    override fun around(n: Int): Pair<String, String>? {
        val c = content() ?: return null
        return c.text.substring(0, c.start).takeLast(n) to c.text.substring(c.end).take(n)
    }

    override fun edit(delete: Int, insert: String): Boolean {
        val c = content() ?: return false
        val from = (c.start - delete).coerceAtLeast(0)
        val text = c.text.substring(0, from) + insert + c.text.substring(c.end)
        val set = node.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) },
        )
        if (!set) return false
        val cursor = from + insert.length
        node.performAction(
            AccessibilityNodeInfo.ACTION_SET_SELECTION,
            Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
            },
        )
        return true
    }
}
