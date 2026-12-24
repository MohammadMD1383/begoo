package app.begoo.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.res.ResourcesCompat
import app.begoo.R

/** Something went differently than expected: a line above the keyboard, to be swiped or tapped away. */
@SuppressLint("ViewConstructor")
class NoticeView(context: Context, private val listener: Listener) : SwipeAway(context, listener::onDismiss) {
    interface Listener {
        fun onAction()
        fun onDismiss()
    }

    var haptics = true

    private val icon = ImageView(context)
    private val message = overlayLabel(context, Palette.WHITE, 15f).apply { maxLines = 2 }
    private val action = overlayLabel(context, Palette.TURQUOISE_LIGHT, 15f).apply {
        background = overlayRipple(resources, 0, 18f)
        setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
        setOnClickListener { tick(); listener.onAction() }
    }
    private val close = ImageView(context).apply {
        setImageResource(R.drawable.ic_close)
        imageTintList = ColorStateList.valueOf(Palette.WHITE_MUTED)
        setPadding(dp(11f), dp(11f), dp(11f), dp(11f))
        background = overlayRipple(resources, 0, 21f)
        contentDescription = context.getString(R.string.dismiss)
        setOnClickListener { tick(); listener.onDismiss() }
    }
    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            setColor(Palette.INK)
            cornerRadius = resources.dp(30f)
            setStroke(dp(1f), Palette.INK_LINE)
        }
        elevation = resources.dp(8f)
        minimumHeight = dp(58f)
        setPadding(dp(18f), dp(8f), dp(8f), dp(8f))
        addView(icon, LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { marginEnd = dp(12f) })
        addView(message, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(action, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(close, LinearLayout.LayoutParams(dp(42f), dp(42f)))
    }

    init {
        // The app's language can differ from the phone's, which is what a window would follow.
        layoutDirection = resources.configuration.layoutDirection
        clipToPadding = false
        clipChildren = false
        setPadding(dp(12f), dp(10f), dp(12f), dp(12f))
        addView(card, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    fun show(@DrawableRes image: Int, tint: Int, text: String, actionLabel: String?) {
        settle()
        icon.setImageResource(image)
        icon.imageTintList = ColorStateList.valueOf(tint)
        message.text = text
        message.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        action.text = actionLabel
        action.visibility = if (actionLabel == null) GONE else VISIBLE
    }

    private fun tick() {
        if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun dp(value: Float) = resources.dpInt(value)
}

internal fun overlayLabel(context: Context, color: Int, size: Float) = TextView(context).apply {
    val regular: Typeface? = ResourcesCompat.getFont(context, R.font.vazirmatn)
    typeface = if (Build.VERSION.SDK_INT >= 28 && regular != null) Typeface.create(regular, 600, false) else regular
    setTextColor(color)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
}

internal fun overlayRipple(resources: android.content.res.Resources, color: Int, corner: Float): RippleDrawable {
    fun shape(fill: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = resources.dp(corner)
    }
    return RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), shape(color), shape(Palette.WHITE))
}
