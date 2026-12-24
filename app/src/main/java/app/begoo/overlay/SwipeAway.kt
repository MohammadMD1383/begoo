package app.begoo.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.hypot

/** Holds one view that a finger can throw away in any direction. Taps still reach what is inside. */
@SuppressLint("ViewConstructor")
open class SwipeAway(context: Context, private val onSwiped: () -> Unit) : FrameLayout(context) {
    var swipeable = true

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val fling = resources.dp(FLING_DP)
    private var downX = 0f
    private var downY = 0f
    private var sideways = false
    private var dragging = false
    private var velocity: VelocityTracker? = null

    /** Puts the view back in its place, for the next time it is shown. */
    fun settle() {
        dragging = false
        getChildAt(0)?.run {
            animate().cancel()
            translationX = 0f
            translationY = 0f
            alpha = 1f
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent) = follow(event)

    @SuppressLint("ClickableViewAccessibility") // the view inside has its own buttons
    override fun onTouchEvent(event: MotionEvent): Boolean {
        follow(event)
        return true
    }

    /** True once the finger is swiping. */
    private fun follow(event: MotionEvent): Boolean {
        if (!swipeable) return false
        val child = getChildAt(0) ?: return false
        val dx = event.rawX - downX
        val dy = event.rawY - downY
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                dragging = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain()
                track(event)
            }
            MotionEvent.ACTION_MOVE -> {
                track(event)
                if (!dragging && hypot(dx, dy) > slop) {
                    dragging = true
                    sideways = abs(dx) >= abs(dy)
                    child.animate().cancel()
                }
                if (dragging) {
                    if (sideways) child.translationX = dx else child.translationY = dy
                    child.alpha = 1f - 0.6f * (abs(if (sideways) dx else dy) / reach()).coerceAtMost(1f)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                track(event)
                val speed = velocity?.run {
                    computeCurrentVelocity(1000)
                    if (sideways) xVelocity else yVelocity
                } ?: 0f
                velocity?.recycle()
                velocity = null
                if (!dragging) return false
                dragging = false
                val moved = if (sideways) dx else dy
                val thrown = abs(speed) > fling && speed * moved > 0
                if (event.actionMasked == MotionEvent.ACTION_UP && (thrown || abs(moved) > reach() / 2)) {
                    onSwiped()
                } else {
                    child.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(160).start()
                }
                return true
            }
        }
        return dragging
    }

    /** Measured on the screen, because the view itself moves. */
    private fun track(event: MotionEvent) {
        val onScreen = MotionEvent.obtain(event)
        onScreen.setLocation(event.rawX, event.rawY)
        velocity?.addMovement(onScreen)
        onScreen.recycle()
    }

    private fun reach() = (if (sideways) width / 2f else height.toFloat()).coerceAtLeast(1f)

    private companion object {
        const val FLING_DP = 500f
    }
}
