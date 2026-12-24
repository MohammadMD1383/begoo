package app.begoo

import android.app.NotificationManager
import android.content.Intent
import app.begoo.typing.BegooAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = BegooApp::class, sdk = [34])
class BegooAccessibilityServiceTest {
    private fun connect(service: BegooAccessibilityService) {
        val method = BegooAccessibilityService::class.java.getDeclaredMethod("onServiceConnected")
        method.isAccessible = true
        method.invoke(service)
    }

    @Test fun `service promotes itself to foreground on connect and stops foreground on unbind`() {
        val controller = Robolectric.buildService(BegooAccessibilityService::class.java).create()
        val service = controller.get()

        connect(service)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)

        assertTrue(BegooAccessibilityService.running.value)
        val shadow = shadowOf(service)
        assertNotNull(shadow.lastForegroundNotification)
        assertFalse(shadow.isForegroundStopped)

        val channel = service.getSystemService(NotificationManager::class.java).getNotificationChannel("service")
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_MIN, channel.importance)

        service.onUnbind(null)
        assertFalse(BegooAccessibilityService.running.value)
        assertTrue(shadow.isForegroundStopped)
    }

    @Test fun `removing the app task from recents keeps the accessibility service active`() {
        val controller = Robolectric.buildService(BegooAccessibilityService::class.java).create()
        val service = controller.get()

        connect(service)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)

        service.onTaskRemoved(Intent())
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)

        assertTrue(BegooAccessibilityService.running.value)
        val shadow = shadowOf(service)
        assertNotNull(shadow.lastForegroundNotification)
        assertFalse(shadow.isForegroundStopped)

        controller.destroy()
        assertFalse(BegooAccessibilityService.running.value)
    }

    @Test fun `reconnecting after unbind restores the service cleanly`() {
        val controller = Robolectric.buildService(BegooAccessibilityService::class.java).create()
        val service = controller.get()

        connect(service)
        assertTrue(BegooAccessibilityService.running.value)

        service.onUnbind(null)
        assertFalse(BegooAccessibilityService.running.value)

        connect(service)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        assertTrue(BegooAccessibilityService.running.value)
        assertFalse(shadowOf(service).isForegroundStopped)

        controller.destroy()
        assertFalse(BegooAccessibilityService.running.value)
    }

    @Test fun `null accessibility events and input method callbacks do not crash`() {
        val controller = Robolectric.buildService(BegooAccessibilityService::class.java).create()
        val service = controller.get()

        connect(service)
        service.onAccessibilityEvent(null)
        service.onCreateInputMethod().onStartInput(android.view.inputmethod.EditorInfo(), false)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)

        assertTrue(BegooAccessibilityService.running.value)
        controller.destroy()
    }
}
