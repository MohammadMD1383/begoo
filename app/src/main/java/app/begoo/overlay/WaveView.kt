package app.begoo.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.sin

/** The voice as moving bars: the newest at the end, fading into the past. */
class WaveView(context: Context) : View(context) {
    /** What the bars show: the voice, or a slow wave while something is being worked out. */
    var thinking = false
        set(value) {
            field = value
            postInvalidateOnAnimation()
        }

    var level = 0f

    private val barWidth = resources.dp(3f)
    private val step = resources.dp(6f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeWidth = barWidth
    }
    private var bars = FloatArray(0)
    private var smooth = 0f
    private var lastShift = 0L

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        bars = FloatArray((w / step).toInt() + 2)
        val from = if (layoutDirection == LAYOUT_DIRECTION_RTL) w.toFloat() else 0f
        paint.shader = LinearGradient(
            from, 0f, w - from, 0f,
            intArrayOf(0x005FE0D3, Palette.TURQUOISE_LIGHT, Palette.SAFFRON), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
    }

    fun reset() {
        bars.fill(0f)
        smooth = 0f
        lastShift = 0
    }

    override fun onDraw(canvas: Canvas) {
        if (bars.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        if (lastShift == 0L) lastShift = now
        smooth += (level - smooth) * 0.35f
        while (now - lastShift >= SHIFT_MILLIS) {
            lastShift += SHIFT_MILLIS
            bars.copyInto(bars, 0, 1)
            bars[bars.size - 1] = smooth
        }
        bars[bars.size - 1] = smooth
        val slide = (now - lastShift) / SHIFT_MILLIS.toFloat() * step
        val middle = height / 2f
        val reach = height / 2f - barWidth
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        for (i in bars.indices) {
            val along = width + step / 2 - (bars.size - 1 - i) * step - slide
            val x = if (rtl) width - along else along
            val value = if (thinking) {
                0.18f + 0.14f * sin(now / 260.0 + i * PI / 5).toFloat()
            } else {
                // Neighbours differ a little, so that a steady voice still looks alive.
                bars[i] * (0.72f + 0.28f * sin((i + lastShift / SHIFT_MILLIS) * 2.4).toFloat())
            }
            val half = (reach * value).coerceAtLeast(0.5f)
            canvas.drawLine(x, middle - half, x, middle + half, paint)
        }
        if (isAttachedToWindow && windowVisibility == VISIBLE) postInvalidateOnAnimation()
    }

    private companion object {
        const val SHIFT_MILLIS = 70L
    }
}
