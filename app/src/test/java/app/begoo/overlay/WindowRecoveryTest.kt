package app.begoo.overlay

import android.app.Application
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import app.begoo.typing.BegooAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WindowRecoveryTest {
    @Test fun repeatedLossAndRejectedMovesRecoverOnNextFocus() {
        val context = RuntimeEnvironment.getApplication()
        val root = FrameLayout(context)
        val manager = context.getSystemService(WindowManager::class.java)
        val windows = object : WindowManager by manager {
            override fun addView(view: View, params: android.view.ViewGroup.LayoutParams) {
                root.addView(view)
            }

            override fun removeViewImmediate(view: View) = root.removeView(view)

            override fun updateViewLayout(view: View, params: android.view.ViewGroup.LayoutParams) {
                throw IllegalArgumentException("window gone")
            }
        }
        val type = OverlayController.Listener::class.java
        val listener = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, _, _ -> null }
        val controller = OverlayController(BegooAccessibilityService(), context, listener as OverlayController.Listener, windows)
        controller.want(true)
        repeat(100) {
            assertEquals(1, root.childCount)
            if (it % 2 == 0) root.removeAllViews() else controller.onScreenChanged()
            controller.want(true)
            controller.want(true)
        }
        assertEquals(1, root.childCount)
        controller.destroy()
        assertEquals(0, root.childCount)
    }
}
