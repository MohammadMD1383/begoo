package app.begoo.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.res.ResourcesCompat
import app.begoo.R

/** The bar above the keyboard while dictating: what is heard, the voice, and the way out. */
@SuppressLint("ViewConstructor")
class PanelView(context: Context, private val listener: Listener) : FrameLayout(context) {
    interface Listener {
        fun onCancel()
        fun onFinish()
        fun onLanguage()
        fun onAction()
    }

    private val regular: Typeface? = ResourcesCompat.getFont(context, R.font.vazirmatn)
    private val medium: Typeface? = if (Build.VERSION.SDK_INT >= 28 && regular != null) Typeface.create(regular, 600, false) else regular

    var haptics = true

    private val heard = TextView(context).apply {
        typeface = regular
        setTextColor(Palette.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setLineSpacing(0f, 1.1f)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.START
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        textAlignment = View.TEXT_ALIGNMENT_TEXT_START
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setPadding(dp(18f), dp(14f), dp(18f), 0)
        visibility = GONE
    }
    private val wave = WaveView(context)
    private val cancel = button(R.drawable.ic_close, R.string.cancel, Palette.WHITE_FAINT, 40f) { listener.onCancel() }
    private val finish = button(R.drawable.ic_check, R.string.finish, Palette.TURQUOISE, 48f) { listener.onFinish() }
    private val language = label(Palette.WHITE, 13f).apply {
        gravity = Gravity.CENTER
        background = ripple(Palette.WHITE_FAINT, 16f)
        setPadding(dp(11f), dp(5f), dp(11f), dp(5f))
        minWidth = dp(38f)
        contentDescription = context.getString(R.string.switch_language)
        setOnClickListener { tick(); listener.onLanguage() }
    }
    private val icon = ImageView(context)
    private val message = label(Palette.WHITE, 15f).apply { maxLines = 2 }
    private val action = label(Palette.TURQUOISE_LIGHT, 15f).apply {
        background = ripple(0, 18f)
        setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
        setOnClickListener { tick(); listener.onAction() }
    }

    private val controls = row().apply {
        addView(cancel, LinearLayout.LayoutParams(dp(40f), dp(40f)))
        addView(wave, LinearLayout.LayoutParams(0, dp(34f), 1f).apply { marginStart = dp(12f); marginEnd = dp(12f) })
        addView(language, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(10f) })
        addView(finish, LinearLayout.LayoutParams(dp(48f), dp(48f)))
        setPadding(dp(12f), dp(8f), dp(8f), dp(8f))
    }
    private val notice = row().apply {
        addView(icon, LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { marginEnd = dp(12f) })
        addView(message, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(action, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        setPadding(dp(18f), dp(8f), dp(8f), dp(8f))
        minimumHeight = dp(58f)
        visibility = GONE
    }
    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(Palette.INK)
            cornerRadius = resources.dp(30f)
            setStroke(dp(1f), Palette.INK_LINE)
        }
        elevation = resources.dp(8f)
        addView(heard, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(controls, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(notice, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    init {
        // The app's language can differ from the phone's, which is what a window would follow.
        layoutDirection = resources.configuration.layoutDirection
        clipToPadding = false
        clipChildren = false
        setPadding(dp(12f), dp(10f), dp(12f), dp(12f))
        addView(card, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** Puts the finish button on the side where the floating icon was tapped. */
    fun finishOnRight(right: Boolean) {
        controls.layoutDirection = if (right) LAYOUT_DIRECTION_LTR else LAYOUT_DIRECTION_RTL
    }

    fun showListening(text: String, settled: Int, languageLabel: String, ready: Boolean, buttons: Boolean) {
        swap(controls, notice)
        wave.thinking = !ready
        language.text = languageLabel
        val visible = if (buttons) VISIBLE else INVISIBLE
        cancel.visibility = visible
        finish.visibility = visible
        language.visibility = visible
        finish.isEnabled = true
        finish.alpha = 1f
        showText(text, settled)
    }

    fun showFinishing(text: String) {
        swap(controls, notice)
        wave.thinking = true
        language.visibility = INVISIBLE
        finish.isEnabled = false
        finish.alpha = 0.5f
        showText(text, text.length)
    }

    fun showNotice(@DrawableRes image: Int, tint: Int, text: String, actionLabel: String?) {
        swap(notice, controls)
        heard.visibility = GONE
        icon.setImageResource(image)
        icon.imageTintList = ColorStateList.valueOf(tint)
        message.text = text
        action.text = actionLabel
        action.visibility = if (actionLabel == null) GONE else VISIBLE
        announce(text)
    }

    fun setLevel(level: Float) {
        wave.level = level
    }

    fun reset() {
        wave.reset()
        heard.text = ""
        heard.visibility = GONE
    }

    private fun announce(text: String) {
        notice.contentDescription = text
        notice.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private fun showText(text: String, settled: Int) {
        // One paragraph, and only its end: this is a glance, the field has the whole text.
        val flat = text.replace('\n', ' ')
        val from = if (flat.length > TAIL) flat.indexOf(' ', flat.length - TAIL).coerceAtLeast(0) else 0
        val shown = SpannableString(flat.substring(from).trimStart())
        val fresh = (settled - from).coerceIn(0, shown.length)
        shown.setSpan(ForegroundColorSpan(Palette.WHITE_MUTED), fresh, shown.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        heard.text = shown
        heard.visibility = if (shown.isEmpty()) GONE else VISIBLE
    }

    private fun swap(show: View, hide: View) {
        show.visibility = VISIBLE
        hide.visibility = GONE
    }

    private fun tick() {
        if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun row() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun label(color: Int, size: Float) = TextView(context).apply {
        typeface = medium
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    }

    private fun button(@DrawableRes image: Int, description: Int, color: Int, size: Float, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(image)
        imageTintList = ColorStateList.valueOf(Palette.WHITE)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(size * 0.26f)
        setPadding(pad, pad, pad, pad)
        background = ripple(color, size / 2)
        contentDescription = context.getString(description)
        setOnClickListener { tick(); onClick() }
    }

    private fun ripple(color: Int, corner: Float): RippleDrawable {
        fun shape(fill: Int) = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = resources.dp(corner)
        }
        return RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), shape(color), shape(Palette.WHITE))
    }

    private fun dp(value: Float) = resources.dpInt(value)

    private companion object {
        const val TAIL = 90
    }
}
