package app.begoo.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT

/** The one small button beside the floating icon: the language while listening, "Undo" just after. */
@SuppressLint("ViewConstructor")
class ChipView(context: Context, onTap: () -> Unit, onSwiped: () -> Unit) : SwipeAway(context, onSwiped) {
    var haptics = true

    private val label = overlayLabel(context, Palette.WHITE, 13f).apply {
        gravity = Gravity.CENTER
        minWidth = resources.dpInt(40f)
        minHeight = resources.dpInt(36f)
        setPadding(resources.dpInt(12f), resources.dpInt(4f), resources.dpInt(12f), resources.dpInt(4f))
        background = overlayRipple(resources, Palette.INK, 18f)
        setOnClickListener {
            if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onTap()
        }
    }

    init {
        val pad = resources.dpInt(5f)
        setPadding(pad, pad, pad, pad)
        addView(label, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    fun show(text: String, description: String, swipeable: Boolean) {
        settle()
        this.swipeable = swipeable
        label.text = text
        label.contentDescription = description
    }
}
