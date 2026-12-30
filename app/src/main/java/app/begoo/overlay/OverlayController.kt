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
import android.os.Handler
import android.os.Looper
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
import app.begoo.dictation.isActive
import kotlin.math.hypot

/** The windows the app draws over other apps: the floating icon with its chip, notices, the "hide" target. */
class OverlayController(
    service: AccessibilityService,
    private val context: Context,
    private val listener: Listener,
    private val windows: WindowManager = service.getSystemService(WindowManager::class.java),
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

    private enum class Chip { Language, Undo }

    private val res = context.resources
    private var settings = Settings()

    private val bubble = BubbleView(context, BubbleEvents())
    private val bubbleParams = params(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    private var bubbleShown = false
    private var bubbleWanted = false
    private var glide: ValueAnimator? = null

    private val chip = ChipView(context, ::onChip) { endNotice.run() }
    private val chipParams = params(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    /** What the chip offers, or null while it is away. */
    private var chipKind: Chip? = null
    private var chipText = ""

    private val notice = NoticeView(context, NoticeEvents())
    private val noticeParams = params(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
    private var noticeShown = false

    private val timer = Handler(Looper.getMainLooper())

    /** When dictation last began or ended, to tell a late tap from one that is meant. */
    private var changedAt = 0L

    /** Ends a notice or the offer to undo, whether time is up or it was sent away. */
    private val endNotice: Runnable = Runnable {
        cancelEnd()
        hideNotice()
        hideChip()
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
        set(value) {
            if (field == value) return
            field = value
            changedAt = SystemClock.uptimeMillis()
            bubble.active = value
            bubble.keepScreenOn = value
            if (bubbleShown) bubble.animate().alpha(restingAlpha()).setDuration(120).start()
        }

    /** Top edge of the keyboard, or null while there is none. */
    private var keyboardTop: Int? = null

    fun apply(new: Settings) {
        settings = new
        bubble.scale = new.bubbleScale
        bubble.haptics = new.haptics
        chip.haptics = new.haptics
        notice.haptics = new.haptics
        if (bubbleShown) bubble.alpha = restingAlpha()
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
        placeNotice()
    }

    fun onScreenChanged() {
        placeBubble(animate = false)
        placeNotice()
    }

    fun setLevel(level: Float) {
        if (dictating) bubble.level = level
    }

    fun show(state: DictationState, languageLabel: String) {
        cancelEnd()
        dictating = state.isActive
        bubble.busy = state is DictationState.Finishing || (state is DictationState.Listening && !state.engineReady)
        when (state) {
            is DictationState.Idle, is DictationState.Finishing -> {
                hideNotice()
                hideChip()
            }
            is DictationState.Listening -> {
                hideNotice()
                if (holding) hideChip() else showChip(Chip.Language, languageLabel, context.getString(R.string.switch_language))
            }
            is DictationState.Done -> {
                when (state.outcome) {
                    // The words are in the field for all to see; only the way back is worth a button.
                    Outcome.Typed -> {
                        hideNotice()
                        val undo = context.getString(R.string.undo)
                        showChip(Chip.Undo, undo, undo)
                        timer.postDelayed(endNotice, LONG_NOTICE)
                    }
                    Outcome.Copied, Outcome.Kept -> notice(R.drawable.ic_copy, Palette.SAFFRON, R.string.copied_instead)
                }
                if (settings.haptics) bubble.performHapticFeedback(confirmHaptic)
            }
            is DictationState.Failed -> when (state.problem) {
                Problem.NoMicrophonePermission -> notice(R.drawable.ic_mic_off, Palette.SAFFRON, R.string.problem_permission, openApp = true)
                Problem.MicrophoneBusy -> notice(R.drawable.ic_mic_off, Palette.SAFFRON, R.string.problem_busy)
                Problem.MicrophoneSilent -> notice(R.drawable.ic_mic_off, Palette.SAFFRON, R.string.problem_silent)
                Problem.Engine -> notice(R.drawable.ic_alert, Palette.CORAL, R.string.problem_engine, openApp = true)
                Problem.NothingHeard -> notice(R.drawable.ic_mic, Palette.WHITE_MUTED, R.string.problem_nothing)
            }
        }
        refreshBubble()
    }

    private val added = HashSet<View>()

    fun destroy() {
        glide?.cancel()
        cancelEnd()
        listOf(bubble, chip, notice, target).forEach { view ->
            view.animate().cancel()
            removeWindow(view)
        }
        bubbleShown = false
        chipKind = null
        noticeShown = false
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
            removeWindow(view)
            if (view === bubble) bubbleShown = false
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

    private fun cancelEnd() = timer.removeCallbacks(endNotice)

    // Notices

    private fun notice(icon: Int, tint: Int, text: Int, openApp: Boolean = false) {
        hideChip()
        notice.show(icon, tint, context.getString(text), if (openApp) context.getString(R.string.open_app) else null)
        showNotice()
        timer.postDelayed(endNotice, if (openApp) LONG_NOTICE else SHORT_NOTICE)
    }

    private fun showNotice() {
        if (noticeShown) return
        noticeShown = true
        notice.animate().cancel()
        placeNotice()
        if (!addWindow(notice, noticeParams)) {
            noticeShown = false
            return
        }
        notice.alpha = 0f
        notice.translationY = res.dp(18f)
        notice.animate().alpha(1f).translationY(0f).setDuration(240)
            .setInterpolator(OvershootInterpolator(1.1f)).withEndAction(null).start()
    }

    private fun hideNotice() {
        if (!noticeShown) return
        noticeShown = false
        notice.animate().cancel()
        notice.animate().alpha(0f).translationY(res.dp(12f)).setDuration(150).setInterpolator(DecelerateInterpolator())
            .withEndAction { if (!noticeShown) removeWindow(notice) }.start()
    }

    private fun placeNotice() {
        val screen = screen()
        noticeParams.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        noticeParams.width = minOf(screen.x, res.dpInt(440f))
        noticeParams.y = keyboardTop?.let { screen.y - it } ?: (bottomInset() + res.dpInt(20f))
        if (noticeShown) updateWindow(notice, noticeParams)
    }

    private inner class NoticeEvents : NoticeView.Listener {
        override fun onAction() {
            listener.onOpenApp()
            endNotice.run()
        }

        override fun onDismiss() = endNotice.run()
    }

    // The chip beside the icon

    private fun showChip(kind: Chip, text: String, description: String) {
        if (kind == chipKind && text == chipText) return
        val isNew = chipKind == null
        chipKind = kind
        chipText = text
        chip.show(text, description, swipeable = kind == Chip.Undo)
        placeChip()
        if (!addWindow(chip, chipParams)) {
            chipKind = null
            return
        }
        chip.animate().cancel()
        if (isNew) chip.alpha = 0f
        chip.animate().alpha(1f).setDuration(180).withEndAction(null).start()
    }

    private fun hideChip() {
        if (chipKind == null) return
        chipKind = null
        chip.animate().cancel()
        chip.animate().alpha(0f).setDuration(120).withEndAction { if (chipKind == null) removeWindow(chip) }.start()
    }

    /** Above the icon, or below it where there is no room. */
    @SuppressLint("RtlHardcoded") // x is counted from the left edge in every language
    private fun placeChip() {
        if (chipKind == null) return
        val any = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        chip.measure(any, any)
        val size = bubbleSize()
        val x = bubbleParams.x + (size - chip.measuredWidth) / 2
        val above = bubbleParams.y - chip.measuredHeight + (bubble.margin / 2).toInt()
        chipParams.gravity = Gravity.TOP or Gravity.LEFT
        chipParams.x = x.coerceIn(0, (screen().x - chip.measuredWidth).coerceAtLeast(0))
        chipParams.y = if (above >= topInset()) above else bubbleParams.y + size - (bubble.margin / 2).toInt()
        updateWindow(chip, chipParams)
    }

    private fun onChip() {
        // "Undo" appears where the language was: a tap meant for that one must not take the text back.
        if (chipKind == Chip.Undo && SystemClock.uptimeMillis() - changedAt < TAP_GUARD) return
        when (chipKind) {
            Chip.Language -> listener.onLanguage()
            Chip.Undo -> {
                listener.onUndo()
                endNotice.run()
            }
            null -> Unit
        }
    }

    // The floating icon

    private fun refreshBubble() {
        val show = holding || dictating || (bubbleWanted && !noticeShown)
        if (show == bubbleShown) {
            if (!show || bubble.parent != null) return
            // Android detached the window without a hide request. Forget its old registration.
            removeWindow(bubble)
        }
        bubbleShown = false
        bubble.animate().cancel()
        if (show) {
            placeBubble(animate = false)
            if (!addWindow(bubble, bubbleParams)) {
                bubbleShown = false
                return
            }
            bubbleShown = true
            bubble.scaleX = 0.5f
            bubble.scaleY = 0.5f
            bubble.alpha = 0f
            bubble.animate().scaleX(1f).scaleY(1f).alpha(restingAlpha()).setDuration(260)
                .setInterpolator(OvershootInterpolator(1.6f)).withEndAction(null).start()
        } else {
            hideChip() // it belongs to the icon
            bubble.animate().scaleX(0.6f).scaleY(0.6f).alpha(0f).setDuration(140).setInterpolator(DecelerateInterpolator())
                .withEndAction { if (!bubbleShown) removeWindow(bubble) }.start()
        }
    }

    private fun restingAlpha() = if (holding || dictating) 1f else settings.bubbleOpacity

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
        placeChip()
    }

    private inner class BubbleEvents : BubbleView.Listener {
        private var grabX = 0f
        private var grabY = 0f

        /** The drag began while dictating: dropping the icon on the target throws that text away. */
        private var discards = false

        override fun onTap() {
            if (!dictating) return listener.onStart()
            // The second half of a double tap is not a wish to stop.
            if (SystemClock.uptimeMillis() - changedAt >= DOUBLE_TAP) listener.onFinish()
        }

        override fun onHoldStart() {
            holding = true
            bubble.alpha = 1f
            if (!dictating) listener.onStart()
        }

        override fun onHoldEnd() {
            holding = false
            bubble.alpha = restingAlpha()
            listener.onFinish()
            refreshBubble()
        }

        override fun onDragStart() {
            glide?.cancel()
            discards = dictating
            bubble.alpha = 1f
            grabX = Float.NaN
            showTarget()
            chip.visibility = View.INVISIBLE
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
            chip.visibility = View.VISIBLE
            bubble.alpha = restingAlpha()
            if (dropped && discards) {
                if (dictating) {
                    listener.onCancel()
                } else {
                    listener.onUndo()
                    endNotice.run()
                }
                placeBubble(animate = true)
                return
            }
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
        return try {
            if (Build.VERSION.SDK_INT >= 30) return windows.currentWindowMetrics.bounds.let { Point(it.width(), it.height()) }
            @Suppress("DEPRECATION")
            Point().also { windows.defaultDisplay.getRealSize(it) }
        } catch (e: RuntimeException) {
            android.util.Log.w(TAG, "display unavailable", e)
            res.displayMetrics.let { Point(it.widthPixels, it.heightPixels) }
        }
    }

    private fun bottomInset(): Int = systemBar(bottom = true)
    private fun topInset(): Int = systemBar(bottom = false)

    private fun systemBar(bottom: Boolean): Int {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val insets = windows.currentWindowMetrics.windowInsets
                    .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                return if (bottom) insets.bottom else insets.top
            } catch (e: RuntimeException) {
                android.util.Log.w(TAG, "insets unavailable", e)
            }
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
        const val DOUBLE_TAP = 350L
        const val SHORT_NOTICE = 2_600L
        const val LONG_NOTICE = 4_500L
    }
}
