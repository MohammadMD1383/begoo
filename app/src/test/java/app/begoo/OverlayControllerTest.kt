package app.begoo

import android.accessibilityservice.AccessibilityService
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import app.begoo.dictation.DictationState
import app.begoo.dictation.Outcome
import app.begoo.overlay.OverlayController
import app.begoo.overlay.PanelView
import org.junit.Assert.assertEquals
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

    private val noEvents = object : OverlayController.Listener {
        override fun onStart() = Unit
        override fun onFinish() = Unit
        override fun onCancel() = Unit
        override fun onLanguage() = Unit
        override fun onUndo() = Unit
        override fun onOpenApp() = Unit
        override fun onPlaced(onRight: Boolean, height: Float) = Unit
        override fun onHidden() = Unit
        override fun onNoticeOver() = Unit
    }

    @Suppress("DEPRECATION")
    private fun windowViews(service: AccessibilityService) =
        (shadowOf(service.getSystemService(WindowManager::class.java)) as ShadowWindowManagerImpl).views

    @Test fun `re-showing the panel during its hide animation does not crash`() {
        val service = Robolectric.buildService(StubService::class.java).create().get()
        val overlay = OverlayController(service, service, noEvents)

        overlay.show(DictationState.Listening(), "فا")
        assertEquals(1, windowViews(service).count { it is PanelView })

        // Simulates cancel -> immediate restart (e.g., switching language within the 150ms hide animation).
        overlay.show(DictationState.Idle, "فا")
        overlay.show(DictationState.Listening(), "EN")
        assertEquals(1, windowViews(service).count { it is PanelView })
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)

        assertEquals(1, windowViews(service).count { it is PanelView })
        overlay.destroy()
        assertTrue(windowViews(service).none { it is PanelView })
    }

    @Test fun `showing a notice during the hide animation does not crash`() {
        val service = Robolectric.buildService(StubService::class.java).create().get()
        val overlay = OverlayController(service, service, noEvents)

        overlay.show(DictationState.Listening(), "فا")
        overlay.show(DictationState.Idle, "فا")
        overlay.show(DictationState.Done("سلام", Outcome.Typed), "فا")
        assertEquals(1, windowViews(service).count { it is PanelView })
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)

        assertEquals(1, windowViews(service).count { it is PanelView })
        overlay.destroy()
        assertTrue(windowViews(service).none { it is PanelView })
    }

    @Test fun `destroy removes views that are mid-hide animation`() {
        val service = Robolectric.buildService(StubService::class.java).create().get()
        val overlay = OverlayController(service, service, noEvents)

        overlay.want(true)
        overlay.show(DictationState.Listening(), "فا")
        overlay.show(DictationState.Idle, "فا")
        overlay.destroy()
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)

        assertTrue(windowViews(service).isEmpty())
    }
}
