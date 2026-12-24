package app.begoo.overlay

import android.annotation.SuppressLint
import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import app.begoo.R
import app.begoo.data.Settings
import app.begoo.dictation.DictationState
import app.begoo.dictation.Outcome
import app.begoo.dictation.Problem
import kotlin.math.hypot

/** The windows the app draws over other apps: the floating icon, the dictation bar, the "hide" target. */
class OverlayController(
    private val service: AccessibilityService,
    private val context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onStart()
        fun onFinish()
        fun onCancel()
        fun onLanguage()
        fun onUndo()
        fun onOpenApp()
        fun onPlaced(onRight: Boolean, height: Float)

        /** The icon was dropped on the "hide" target. */
        fun onHidden()
        fun onNoticeOver()
    }

    private enum class Action { None, Undo, OpenApp }

    private val windows = service.getSystemService(WindowManager::class.java)
    private val res = context.resources
    private var settings = Settings()

    private val bubble = BubbleView(context, BubbleEvents())
    private val bubbleParams = params(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    private var bubbleShown = false
    private var bubbleWanted = false
    private var glide: ValueAnimator? = null

    private val panel = PanelView(context, PanelEvents())
    private val panelParams = params(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
        flags = flags or LayoutParams.FLAG_KEEP_SCREEN_ON
    }
    private var panelShown = false
    private var action = Action.None
    private var noticeSince = 0L
    private val endNotice = Runnable {
        hidePanel()
        listener.onNoticeOver()
    }

    private val target = ImageView(context).apply {
        setImageResource(R.drawable.ic_close)
        imageTintList = ColorStateList.valueOf(Palette.WHITE)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Palette.INK)
            setStroke(res.dpInt(1f), Palette.INK_LINE)
        }
        val pad = res.dpInt(18f)
        setPadding(pad, pad, pad, pad)
    }
    private val targetParams = params(res.dpInt(TARGET_DP), res.dpInt(TARGET_DP))
    private var targetShown = false
    private var overTarget = false

    private var holding = false
    private var dictating = false

    /** Top edge of the keyboard, or null while there is none. */
    private var keyboardTop: Int? = null

    fun apply(new: Settings) {
        settings = new
        bubble.scale = new.bubbleScale
        bubble.haptics = new.haptics
        panel.haptics = new.haptics
        if (bubbleShown && !holding) bubble.alpha = new.bubbleOpacity
        placeBubble(animate = false)
    }

    /** Shows or hides the floating icon. */
    fun want(show: Boolean) {
        bubbleWanted = show
        refreshBubble()
    }

    fun keyboard(bounds: Rect?) {
        val top = bounds?.takeIf { it.height() > screen().y / 8 }?.top
        if (top == keyboardTop) return
        keyboardTop = top
        placeBubble(animate = true)
        placePanel()
    }

    fun onScreenChanged() {
        placeBubble(animate = false)
        placePanel()
    }

    fun setLevel(level: Float) {
        panel.setLevel(level)
        if (holding) bubble.level = level
    }

    fun show(state: DictationState, languageLabel: String) {
        when (state) {
            is DictationState.Idle -> {
                dictating = false
                hidePanel()
            }
            is DictationState.Listening -> {
                dictating = true
                panel.showListening(state.text, state.settled, languageLabel, state.engineReady, buttons = !holding)
                showPanel()
            }
            is DictationState.Finishing -> {
                dictating = true
                panel.showFinishing(state.text)
                showPanel()
            }
            is DictationState.Done -> {
                dictating = false
                when (state.outcome) {
                    Outcome.Typed -> notice(R.drawable.ic_check, Palette.TURQUOISE_LIGHT, R.string.typed, R.string.undo, Action.Undo)
                    Outcome.Copied, Outcome.Kept -> notice(R.drawable.ic_copy, Palette.SAFFRON, R.string.copied_instead, null, Action.None)
                }
                if (settings.haptics) panel.performHapticFeedback(confirmHaptic)
            }
            is DictationState.Failed -> {
                dictating = false
                when (state.problem) {
                    Problem.NoMicrophonePermission -> notice(R.drawable.ic_mic_off, Palette.SAFFRON, R.string.problem_permission, R.string.open_app, Action.OpenApp)
                    Problem.MicrophoneBusy -> notice(R.drawable.ic_mic_off, Palette.SAFFRON, R.string.problem_busy, null, Action.None)
                    Problem.MicrophoneSilent -> notice(R.drawable.ic_mic_off, Palette.SAFFRON, R.string.problem_silent, null, Action.None)
                    Problem.Engine -> notice(R.drawable.ic_alert, Palette.CORAL, R.string.problem_engine, R.string.open_app, Action.OpenApp)
                    Problem.NothingHeard -> notice(R.drawable.ic_mic, Palette.WHITE_MUTED, R.string.problem_nothing, null, Action.None)
                }
            }
        }
        refreshBubble()
    }

    fun message(text: Int) {
        notice(R.drawable.ic_alert, Palette.SAFFRON, text, null, Action.None)
    }

    private val added = HashSet<View>()

    fun destroy() {
        glide?.cancel()
        panel.removeCallbacks(endNotice)
        listOf(bubble, panel, target).forEach { view ->
            view.animate().cancel()
            removeWindow(view)
        }
        bubbleShown = false
        panelShown = false
        targetShown = false
    }

    private fun addWindow(view: View, params: LayoutParams): Boolean {
        if (view in added) return true
        return try {
            windows.addView(view, params)
            added.add(view)
            true
        } catch (e: RuntimeException) {
            android.util.Log.w(TAG, "could not add overlay window", e)
            false
        }
    }

    private fun updateWindow(view: View, params: LayoutParams) {
        if (view !in added) return
        try {
            windows.updateViewLayout(view, params)
        } catch (e: RuntimeException) {
            android.util.Log.w(TAG, "could not update overlay window", e)
            added.remove(view)
        }
    }

    private fun removeWindow(view: View) {
        if (!added.remove(view)) return
        try {
            windows.removeViewImmediate(view)
        } catch (e: RuntimeException) {
            android.util.Log.w(TAG, "could not remove overlay window", e)
        }
    }

    private val confirmHaptic =
        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY

    // The dictation bar

    private fun showPanel() {
        panel.removeCallbacks(endNotice)
        panel.finishOnRight(settings.bubbleOnRight)
        if (panelShown) return
        panel.reset()
        panelShown = true
        panel.animate().cancel()
        placePanel()
        if (!addWindow(panel, panelParams)) {
            panelShown = false
            return
        }
        panel.alpha = 0f
        panel.scaleX = 0.94f
        panel.scaleY = 0.94f
        panel.translationY = res.dp(18f)
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(240)
            .setInterpolator(OvershootInterpolator(1.1f)).withEndAction(null).start()
    }

    private fun hidePanel() {
        panel.removeCallbacks(endNotice)
        if (!panelShown) return
        panelShown = false
        panel.animate().cancel()
        panel.animate().alpha(0f).translationY(res.dp(12f)).setDuration(150).setInterpolator(DecelerateInterpolator())
            .withEndAction { if (!panelShown) removeWindow(panel) }.start()
    }

    private fun notice(icon: Int, tint: Int, text: Int, actionLabel: Int?, kind: Action) {
        action = kind
        noticeSince = SystemClock.uptimeMillis()
        showPanel()
        panel.showNotice(icon, tint, context.getString(text), actionLabel?.let(context::getString))
        panel.postDelayed(endNotice, if (kind == Action.None) SHORT_NOTICE else LONG_NOTICE)
    }

    private fun placePanel() {
        val screen = screen()
        val width = minOf(screen.x, res.dpInt(440f))
        panelParams.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        panelParams.width = width
        panelParams.y = keyboardTop?.let { screen.y - it } ?: (bottomInset() + res.dpInt(20f))
        if (panelShown) updateWindow(panel, panelParams)
    }

    private inner class PanelEvents : PanelView.Listener {
        override fun onCancel() = listener.onCancel()
        override fun onFinish() = listener.onFinish()
        override fun onLanguage() = listener.onLanguage()
        override fun onAction() {
            // "Undo" appears where "Finish" was: a tap meant for that one must not take the text back.
            if (SystemClock.uptimeMillis() - noticeSince < TAP_GUARD) return
            when (action) {
                Action.Undo -> listener.onUndo()
                Action.OpenApp -> listener.onOpenApp()
                Action.None -> Unit
            }
            endNotice.run()
        }
    }

    // The floating icon

    private fun refreshBubble() {
        val show = if (holding) true else bubbleWanted && !dictating && !panelShown
        if (show == bubbleShown) return
        bubbleShown = show
        bubble.animate().cancel()
        if (show) {
            placeBubble(animate = false)
            if (!addWindow(bubble, bubbleParams)) {
                bubbleShown = false
                return
            }
            bubble.scaleX = 0.5f
            bubble.scaleY = 0.5f
            bubble.alpha = 0f
            bubble.animate().scaleX(1f).scaleY(1f).alpha(settings.bubbleOpacity).setDuration(260)
                .setInterpolator(OvershootInterpolator(1.6f)).withEndAction(null).start()
        } else {
            bubble.animate().scaleX(0.6f).scaleY(0.6f).alpha(0f).setDuration(140).setInterpolator(DecelerateInterpolator())
                .withEndAction { if (!bubbleShown) removeWindow(bubble) }.start()
        }
    }

    private fun bubbleSize() = ((res.dp(BubbleView.DISC_DP) * settings.bubbleScale / 2 + bubble.margin) * 2).toInt()

    private fun home(): Point {
        val screen = screen()
        val size = bubbleSize()
        val overhang = (bubble.margin * 0.4f).toInt()
        val x = if (settings.bubbleOnRight) screen.x - size + overhang else -overhang
        val top = topInset() + res.dpInt(8f)
        val bottom = (keyboardTop ?: (screen.y - bottomInset())) - size - res.dpInt(4f)
        val y = (screen.y * settings.bubbleHeight - size / 2f).toInt().coerceIn(top, bottom.coerceAtLeast(top))
        return Point(x, y)
    }

    private fun placeBubble(animate: Boolean) {
        if (targetShown) return // being dragged
        val to = home()
        glide?.cancel()
        if (!animate || !bubbleShown) return moveBubble(to.x, to.y)
        val fromX = bubbleParams.x
        val fromY = bubbleParams.y
        if (fromX == to.x && fromY == to.y) return
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = OvershootInterpolator(0.9f)
            addUpdateListener {
                val t = it.animatedValue as Float
                moveBubble((fromX + (to.x - fromX) * t).toInt(), (fromY + (to.y - fromY) * t).toInt())
            }
            start()
        }
    }

    @SuppressLint("RtlHardcoded") // x is counted from the left edge in every language
    private fun moveBubble(x: Int, y: Int) {
        bubbleParams.gravity = Gravity.TOP or Gravity.LEFT
        bubbleParams.x = x
        bubbleParams.y = y
        updateWindow(bubble, bubbleParams)
    }

    private inner class BubbleEvents : BubbleView.Listener {
        private var grabX = 0f
        private var grabY = 0f

        override fun onTap() = listener.onStart()

        override fun onHoldStart() {
            holding = true
            bubble.active = true
            bubble.alpha = 1f
            listener.onStart()
        }

        override fun onHoldEnd() {
            holding = false
            bubble.active = false
            bubble.level = 0f
            listener.onFinish()
            refreshBubble()
        }

        override fun onDragStart() {
            glide?.cancel()
            bubble.alpha = 1f
            grabX = Float.NaN
            showTarget()
        }

        override fun onDrag(rawX: Float, rawY: Float) {
            if (grabX.isNaN()) {
                grabX = rawX - bubbleParams.x
                grabY = rawY - bubbleParams.y
            }
            moveBubble((rawX - grabX).toInt(), (rawY - grabY).toInt())
            val screen = screen()
            val half = targetParams.height / 2f
            val near = hypot(rawX - screen.x / 2f, rawY - (screen.y - targetParams.y - half)) < half * 1.7f
            if (near != overTarget) {
                overTarget = near
                target.animate().scaleX(if (near) 1.25f else 1f).scaleY(if (near) 1.25f else 1f).setDuration(120).start()
                (target.background as GradientDrawable).setColor(if (near) Palette.CORAL else Palette.INK)
                if (near && settings.haptics) bubble.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }

        override fun onDragEnd(rawX: Float, rawY: Float) {
            val dropped = overTarget
            hideTarget()
            bubble.alpha = settings.bubbleOpacity
            if (dropped) {
                listener.onHidden()
                return
            }
            val screen = screen()
            val onRight = rawX > screen.x / 2f
            val height = ((bubbleParams.y + bubbleSize() / 2f) / screen.y).coerceIn(0.05f, 0.95f)
            settings = settings.copy(bubbleOnRight = onRight, bubbleHeight = height)
            placeBubble(animate = true)
            listener.onPlaced(onRight, height)
        }
    }

    // The "hide" target

    private fun showTarget() {
        overTarget = false
        targetShown = true
        target.animate().cancel()
        (target.background as GradientDrawable).setColor(Palette.INK)
        targetParams.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        targetParams.y = (keyboardTop?.let { screen().y - it } ?: bottomInset()) + res.dpInt(36f)
        updateWindow(target, targetParams)
        if (!addWindow(target, targetParams)) {
            targetShown = false
            return
        }
        target.scaleX = 0.4f
        target.scaleY = 0.4f
        target.alpha = 0f
        target.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(180).withEndAction(null).start()
    }

    private fun hideTarget() {
        targetShown = false
        target.animate().cancel()
        target.animate().scaleX(0.4f).scaleY(0.4f).alpha(0f).setDuration(140)
            .withEndAction { if (!targetShown) removeWindow(target) }.start()
    }

    // Geometry

    private fun screen(): Point {
        if (Build.VERSION.SDK_INT >= 30) return windows.currentWindowMetrics.bounds.let { Point(it.width(), it.height()) }
        @Suppress("DEPRECATION")
        return Point().also { windows.defaultDisplay.getRealSize(it) }
    }

    private fun bottomInset(): Int = systemBar(bottom = true)
    private fun topInset(): Int = systemBar(bottom = false)

    private fun systemBar(bottom: Boolean): Int {
        if (Build.VERSION.SDK_INT >= 30) {
            val insets = windows.currentWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            return if (bottom) insets.bottom else insets.top
        }
        return res.dpInt(if (bottom) 48f else 24f)
    }

    private fun params(width: Int, height: Int) = LayoutParams(
        width, height, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        title = "Begoo"
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    private companion object {
        const val TAG = "BegooOverlay"
        const val TARGET_DP = 60f
        const val TAP_GUARD = 700L
        const val SHORT_NOTICE = 2_600L
        const val LONG_NOTICE = 4_500L
    }
}
