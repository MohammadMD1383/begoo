package app.begoo.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.core.graphics.withScale
import app.begoo.R
import kotlin.math.abs

/** The floating icon: tap to dictate and tap again to finish, hold to talk, drag to move. */
@SuppressLint("ViewConstructor")
class BubbleView(context: Context, internal val listener: Listener) : View(context) {
    interface Listener {
        fun onTap()
        fun onHoldStart()
        fun onHoldEnd()
        fun onDragStart()
        fun onDrag(rawX: Float, rawY: Float)
        fun onDragEnd(rawX: Float, rawY: Float)
    }

    /** Diameter of the disc, in dp, before the person's own scale. */
    var scale = 1f
        set(value) {
            field = value
            requestLayout()
        }

    var haptics = true

    /** Dictating: coral, with a ring that follows the voice. */
    var active = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) {
                level = 0f
                shownLevel = 0f
            }
            contentDescription = context.getString(if (value) R.string.finish else R.string.bubble_description)
            shaders()
            invalidate()
        }

    /** The engine is loading or completing the text: an arc runs around the disc. */
    var busy = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var level = 0f
        set(value) {
            field = value
            if (active) postInvalidateOnAnimation()
        }

    private var shownLevel = 0f
    private var press = 1f
    private val glyph = ContextCompat.getDrawable(context, R.drawable.ic_begoo_mono)!!.mutate().apply { setTint(Palette.WHITE) }
    private val stop = ContextCompat.getDrawable(context, R.drawable.ic_stop)!!.mutate().apply { setTint(Palette.WHITE) }
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.dp(1f)
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.CORAL }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.dp(2.5f)
        strokeCap = Paint.Cap.ROUND
        color = Palette.WHITE
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var holding = false
    private val hold = Runnable {
        holding = true
        if (haptics) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        listener.onHoldStart()
    }

    init {
        contentDescription = context.getString(R.string.bubble_description)
        isClickable = true
    }

    private val radius get() = resources.dp(DISC_DP) * scale / 2
    val margin get() = resources.dp(MARGIN_DP)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = ((radius + margin) * 2).toInt()
        setMeasuredDimension(size, size)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = shaders()

    private fun shaders() {
        if (width == 0) return
        val c = width / 2f
        val r = radius
        val (top, bottom) = if (active) Palette.CORAL to Palette.CORAL_DEEP else Palette.TURQUOISE to Palette.TURQUOISE_DEEP
        disc.shader = LinearGradient(c - r, c - r, c + r, c + r, top, bottom, Shader.TileMode.CLAMP)
        shadow.shader = RadialGradient(
            c, c + margin * 0.3f, r + margin * 0.7f,
            intArrayOf(0x55001214, 0x33001214, 0x00001214), floatArrayOf(0f, r / (r + margin), 1f), Shader.TileMode.CLAMP,
        )
        shine.shader = LinearGradient(c, c - r, c, c + r, 0x66FFFFFF, 0x0AFFFFFF, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val c = width / 2f
        val r = radius
        shownLevel += (level - shownLevel) * 0.25f
        canvas.withScale(press, press, c, c) {
            if (active) {
                ring.alpha = 70
                drawCircle(c, c, r + margin * shownLevel, ring)
                if (abs(level - shownLevel) > 0.01f) postInvalidateOnAnimation()
            } else {
                drawCircle(c, c + margin * 0.3f, r + margin * 0.7f, shadow)
            }
            drawCircle(c, c, r, disc)
            drawCircle(c, c, r - shine.strokeWidth / 2, shine)
            if (busy) {
                val inset = r - arc.strokeWidth * 1.6f
                drawArc(c - inset, c - inset, c + inset, c + inset, SystemClock.uptimeMillis() % TURN_MILLIS * 360f / TURN_MILLIS, 80f, false, arc)
                postInvalidateOnAnimation()
            }
            val image = if (active) stop else glyph
            val g = (r * if (active) 0.4f else 0.62f).toInt()
            image.setBounds((c - g).toInt(), (c - g).toInt(), (c + g).toInt(), (c + g).toInt())
            image.draw(this)
        }
    }

    private fun animatePress(to: Float) {
        ValueAnimator.ofFloat(press, to).apply {
            duration = 120
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                press = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        listener.onTap()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Button"
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                dragging = false
                holding = false
                animatePress(0.92f)
                postDelayed(hold, HOLD_MILLIS)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && !holding && (abs(event.rawX - downX) > slop || abs(event.rawY - downY) > slop)) {
                    dragging = true
                    removeCallbacks(hold)
                    listener.onDragStart()
                }
                if (dragging) listener.onDrag(event.rawX, event.rawY)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                animatePress(1f)
                when {
                    holding -> listener.onHoldEnd()
                    dragging -> listener.onDragEnd(event.rawX, event.rawY)
                    event.actionMasked == MotionEvent.ACTION_UP -> {
                        if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        performClick()
                    }
                }
            }
        }
        return true
    }

    companion object {
        const val DISC_DP = 54f
        const val MARGIN_DP = 11f
        private const val HOLD_MILLIS = 380L
        private const val TURN_MILLIS = 900L
    }
}
