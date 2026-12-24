package app.begoo

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import app.begoo.dictation.DictationState
import app.begoo.dictation.Outcome
import app.begoo.overlay.BubbleView
import app.begoo.overlay.ChipView
import app.begoo.overlay.NoticeView
import app.begoo.overlay.OverlayController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class OverlayControllerTest {
    private class StubService : AccessibilityService() {
        override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
        override fun onInterrupt() = Unit
    }

    private val events = ArrayList<String>()
    private val listener = object : OverlayController.Listener {
        override fun onStart() { events += "start" }
        override fun onFinish() { events += "finish" }
        override fun onCancel() { events += "cancel" }
        override fun onLanguage() { events += "language" }
        override fun onUndo() { events += "undo" }
        override fun onOpenApp() { events += "open" }
        override fun onPlaced(onRight: Boolean, height: Float) { events += "placed" }
        override fun onHidden() { events += "hidden" }
        override fun onNoticeOver() { events += "over" }
    }

    private val service = Robolectric.buildService(StubService::class.java).create().get()
    private val overlay = OverlayController(service, service, listener)

    @Suppress("DEPRECATION")
    private val views get() = (shadowOf(service.getSystemService(WindowManager::class.java)) as ShadowWindowManagerImpl).views
    private inline fun <reified T : View> shown() = views.filterIsInstance<T>()

    private fun idle(millis: Long) = ShadowLooper.idleMainLooper(millis, TimeUnit.MILLISECONDS)

    private fun swipe(view: View, dx: Float) {
        val width = View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY)
        view.measure(width, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        touch(view, MotionEvent.ACTION_DOWN, 100f)
        for (i in 1..5) touch(view, MotionEvent.ACTION_MOVE, 100f + dx * i / 5)
        touch(view, MotionEvent.ACTION_UP, 100f + dx)
    }

    private fun touch(view: View, action: Int, x: Float) {
        idle(50)
        val now = SystemClock.uptimeMillis()
        MotionEvent.obtain(now, now, action, x, 30f, 0).also(view::dispatchTouchEvent).recycle()
    }

    private fun typed() {
        overlay.want(true)
        overlay.show(DictationState.Listening("سلام", 4, engineReady = true), "فا")
        idle(1000)
        overlay.show(DictationState.Done("سلام", Outcome.Typed), "فا")
        idle(300)
    }

    @Test fun `nothing but the icon and its chip shows while dictating and after typing`() {
        overlay.want(true)
        overlay.show(DictationState.Listening(), "فا")
        overlay.want(false) // another window can take the focus for a moment
        idle(300)
        assertEquals(1, shown<BubbleView>().size)
        assertTrue(shown<BubbleView>().single().active)
        assertEquals(1, shown<ChipView>().size)
        assertTrue(shown<NoticeView>().isEmpty())

        overlay.want(true)
        overlay.show(DictationState.Done("سلام", Outcome.Typed), "فا")
        idle(300)
        assertFalse(shown<BubbleView>().single().active)
        assertTrue(shown<NoticeView>().isEmpty())
        idle(5000)
        assertTrue(shown<ChipView>().isEmpty())
        assertEquals(listOf("over"), events)
    }

    @Test fun `tapping the icon starts, and tapping it again finishes`() {
        overlay.want(true)
        val bubble = shown<BubbleView>().single()
        bubble.performClick()
        overlay.show(DictationState.Listening(), "فا")
        bubble.performClick() // a double tap
        assertEquals(listOf("start"), events)
        idle(1000)
        bubble.performClick()
        assertEquals(listOf("start", "finish"), events)
    }

    @Test fun `the undo chip takes the text back`() {
        typed()
        val label = shown<ChipView>().single().getChildAt(0)
        label.performClick() // too soon to be meant
        assertTrue(events.isEmpty())
        idle(1000)
        label.performClick()
        assertEquals(listOf("undo", "over"), events)
    }

    @Test fun `the undo chip can be swiped away`() {
        typed()
        swipe(shown<ChipView>().single(), 300f)
        idle(300)
        assertTrue(shown<ChipView>().isEmpty())
        assertEquals(listOf("over"), events)
    }

    @Test fun `a notice can be swiped away, and stays after a small nudge`() {
        overlay.show(DictationState.Done("سلام", Outcome.Copied), "فا")
        val notice = shown<NoticeView>().single()
        swipe(notice, 40f)
        assertTrue(events.isEmpty())
        swipe(notice, -300f)
        idle(300)
        assertTrue(shown<NoticeView>().isEmpty())
        idle(5000)
        assertEquals(listOf("over"), events)
    }

    @Test fun `dropping the icon on the target while dictating throws the text away`() {
        overlay.want(true)
        overlay.show(DictationState.Listening(), "فا")
        val drag = shown<BubbleView>().single().listener
        val target = service.resources.displayMetrics
        drag.onDragStart()
        drag.onDrag(target.widthPixels / 2f, target.heightPixels / 2f)
        for (y in target.heightPixels / 2..target.heightPixels step 10) drag.onDrag(target.widthPixels / 2f, y.toFloat()).also {
            if (events.isEmpty() && y > target.heightPixels - 100) drag.onDragEnd(target.widthPixels / 2f, y.toFloat())
        }
        assertEquals("cancel", events.first())
        assertFalse("hidden" in events)
    }

    @Test fun `starting again during a hide animation keeps one of each window`() {
        overlay.show(DictationState.Listening(), "فا")
        // Simulates cancel -> immediate restart (e.g., switching language within the hide animation).
        overlay.show(DictationState.Idle, "فا")
        overlay.show(DictationState.Listening(), "EN")
        idle(300)
        assertEquals(1, shown<ChipView>().size)
        assertEquals(1, shown<BubbleView>().size)
        overlay.destroy()
        assertTrue(views.isEmpty())
    }

    @Test fun `destroy removes views that are mid-hide animation`() {
        overlay.want(true)
        overlay.show(DictationState.Listening(), "فا")
        overlay.show(DictationState.Done("سلام", Outcome.Copied), "فا")
        overlay.show(DictationState.Idle, "فا")
        overlay.destroy()
        idle(300)
        assertTrue(views.isEmpty())
    }
}
