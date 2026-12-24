package app.begoo.overlay

import android.content.res.Resources
import android.util.TypedValue

/** Colours of the floating parts. They sit on top of any app, so they are the same in light and dark. */
internal object Palette {
    const val INK = 0xFF0F1C1E.toInt()
    const val INK_LINE = 0x24FFFFFF
    const val TURQUOISE = 0xFF12A8A0.toInt()
    const val TURQUOISE_DEEP = 0xFF0A7F80.toInt()
    const val TURQUOISE_LIGHT = 0xFF5FE0D3.toInt()
    const val SAFFRON = 0xFFFFB545.toInt()
    const val CORAL = 0xFFF2644B.toInt()
    const val CORAL_DEEP = 0xFFD8412F.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val WHITE_MUTED = 0x99FFFFFF.toInt()
    const val WHITE_FAINT = 0x1FFFFFFF
}

internal fun Resources.dp(value: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, displayMetrics)
internal fun Resources.dpInt(value: Float): Int = (dp(value) + 0.5f).toInt()
