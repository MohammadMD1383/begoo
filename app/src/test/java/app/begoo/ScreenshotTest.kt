package app.begoo

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import app.begoo.data.Settings
import app.begoo.data.Shortcut
import app.begoo.data.ThemeMode
import app.begoo.overlay.BubbleView
import app.begoo.overlay.ChipView
import app.begoo.overlay.NoticeView
import app.begoo.ui.App
import app.begoo.ui.BegooTheme
import app.begoo.ui.Inner
import app.begoo.ui.Onboarding
import app.begoo.ui.Setup
import app.begoo.ui.Tab
import app.begoo.ui.localized
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws every screen in both languages, light and dark. Pictures go to build/screenshots. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [36], qualifiers = "w400dp-h860dp-xhdpi")
class ScreenshotTest(private val language: String, private val theme: ThemeMode) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1}")
        fun variants() = listOf(arrayOf<Any>("fa", ThemeMode.Light), arrayOf<Any>("en", ThemeMode.Dark))
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val ready = Setup(microphone = true, typing = true, {}, {}, {})
    private val fresh = Setup(microphone = false, typing = false, {}, {}, {})

    private fun shoot(name: String, prepare: suspend (AppGraph) -> Unit = {}, content: @Composable (AppGraph) -> Unit) {
        org.robolectric.RuntimeEnvironment.setQualifiers(if (language == "fa") "+fa-rIR-ldrtl" else "+en-rUS-ldltr")
        val graph = (rule.activity.applicationContext as TestApp).fakeGraph
        runBlocking {
            graph.settings.apply { Settings(onboarded = true, theme = theme, totalWords = 1284, totalSpeechMillis = 9 * 60_000 + 30_000) }
            prepare(graph)
            graph.settings.loaded.first { it?.onboarded == true && it.theme == theme }
        }
        rule.activityRule.scenario.recreate()
        rule.setContent {
            BegooTheme(theme) { Surface(color = MaterialTheme.colorScheme.background) { content(graph) } }
        }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screenshots/$language-$name.png")
    }

    private suspend fun samples(graph: AppGraph) {
        graph.history.clear()
        graph.history.add("سلام مریم! فردا ساعت ۱۰ صبح جلسه داریم. لطفاً گزارش هفته رو هم با خودت بیار.", "fa", "Telegram", 6000)
        graph.history.add("Please move the meeting to Thursday, and let everyone know.", "en", "Gmail", 4000)
        graph.history.add("یادم باشه شیر و نون بخرم", "fa", null, 2000)
        graph.history.items.first { it.size == 3 }
        graph.dictionary.addWord("راستی‌کردار")
        graph.dictionary.addWord("GitHub")
        graph.dictionary.addWord("شناوا")
        graph.dictionary.putShortcut(null, Shortcut("آدرس خونه", "تهران، خیابان ولیعصر، پلاک ۱۲"))
        graph.dictionary.putShortcut(null, Shortcut("my email", "name@example.com"))
    }

    @Test fun home() = shoot("home", ::samples) { App(it, ready) }
    @Test fun homeNeedsSetup() = shoot("home-setup") { App(it, Setup(true, false, {}, {}, {})) }
    @Test fun history() = shoot("history", ::samples) { App(it, ready, Tab.History) }
    @Test fun dictionary() = shoot("dictionary", ::samples) { App(it, ready, Tab.Dictionary) }
    @Test fun settings() = shoot("settings") { App(it, ready, Tab.Settings) }
    @Test fun updates() = shoot("updates") { App(it, ready, startInner = Inner.Updates) }
    @Test fun about() = shoot("about") { App(it, ready, startInner = Inner.About) }
    @Test fun welcome() = shoot("welcome") { Onboarding(fresh) {} }
    @Test fun askMicrophone() = shoot("step-mic") { Onboarding(fresh, 1) {} }
    @Test fun askTyping() = shoot("step-typing") { Onboarding(fresh, 2) {} }
    @Test fun tryIt() = shoot("step-try") { Onboarding(ready, 3) {} }

    // The floating parts are plain views.

    private fun shootView(name: String, make: (Context) -> View) {
        val context = rule.activity.localized(language)
        rule.activity.runOnUiThread {
            val frame = FrameLayout(rule.activity).apply { setBackgroundColor(if (theme == ThemeMode.Dark) 0xFF20282A.toInt() else 0xFFE9ECE8.toInt()) }
            frame.addView(make(context), FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            rule.activity.setContentView(frame, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS)
        (rule.activity.findViewById<android.view.ViewGroup>(android.R.id.content)).getChildAt(0).captureRoboImage("build/screenshots/$language-$name.png")
    }

    private val noNoticeEvents = object : NoticeView.Listener {
        override fun onAction() = Unit
        override fun onDismiss() = Unit
    }

    @Test fun notice() = shootView("notice") { context ->
        NoticeView(context, noNoticeEvents).apply {
            show(R.drawable.ic_mic_off, 0xFFFFB545.toInt(), context.getString(R.string.problem_permission), context.getString(R.string.open_app))
        }
    }

    @Test fun chip() = shootView("chip") { context ->
        ChipView(context, {}, {}).apply { show(context.getString(R.string.undo), "", swipeable = true) }
    }

    @Test fun bubbleListening() = shootView("bubble-listening") { context ->
        BubbleView(context, noBubbleEvents).apply {
            active = true
            busy = true
            level = 0.7f
        }
    }

    @Test fun bubble() = shootView("bubble") { context -> BubbleView(context, noBubbleEvents) }

    private val noBubbleEvents = object : BubbleView.Listener {
        override fun onTap() = Unit
        override fun onHoldStart() = Unit
        override fun onHoldEnd() = Unit
        override fun onDragStart() = Unit
        override fun onDrag(rawX: Float, rawY: Float) = Unit
        override fun onDragEnd(rawX: Float, rawY: Float) = Unit
    }
}

/** The app without its start-up work. */
class TestApp : android.app.Application() {
    val fakeGraph by lazy { AppGraph(this) }
}
