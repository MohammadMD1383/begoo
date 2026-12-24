package app.begoo.typing

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.InputMethod
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.text.InputType
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.EditorInfo
import androidx.annotation.RequiresApi
import app.begoo.AppGraph
import app.begoo.R
import app.begoo.data.BubbleVisibility
import app.begoo.dictation.DictationSink
import app.begoo.dictation.DictationState
import app.begoo.dictation.Outcome
import app.begoo.dictation.isActive
import app.begoo.graph
import app.begoo.overlay.OverlayController
import app.begoo.ui.MainActivity
import app.begoo.ui.localized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Knows which text field has the cursor, shows the floating icon there, and types what is dictated. */
class BegooAccessibilityService : AccessibilityService() {
    /** The place text would go right now. */
    private data class Field(
        val app: String?,
        val multiline: Boolean,
        val node: AccessibilityNodeInfo?,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Everything that waits for another app happens here, in order. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val typing = Dispatchers.IO.limitedParallelism(1)

    private lateinit var graph: AppGraph
    private var overlay: OverlayController? = null
    private var overlayLanguage: String? = null
    private var field: Field? = null
    private var looking: Job? = null

    /** The app the icon was dragged away in; it stays away until another app is opened. */
    private var dismissedIn: String? = null
    private var foreground: String? = null

    /** The dictation started from the floating icon, if any. */
    private var sink: FieldSink? = null
    private var switchingLanguage: Job? = null

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (sink != null) graph.dictation.stop()
            look()
        }
    }

    override fun onServiceConnected() {
        graph = applicationContext.graph
        if (Build.VERSION.SDK_INT >= 33) {
            serviceInfo = serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR }
        }
        registerReceiver(screenOff, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        scope.launch {
            graph.settings.loaded.filterNotNull().collect { settings ->
                if (overlay == null || overlayLanguage != settings.appLanguage) {
                    overlay?.destroy()
                    overlayLanguage = settings.appLanguage
                    overlay = OverlayController(this@BegooAccessibilityService, localized(settings.appLanguage), OverlayEvents())
                }
                overlay?.apply(settings)
                refreshIcon()
            }
        }
        scope.launch {
            graph.dictation.state.collect { state ->
                if (switchingLanguage?.isActive == true && state is DictationState.Idle) return@collect
                if (sink != null) showDictation(state)
                if (graph.dictation.state.value is DictationState.Idle) sink = null
                refreshIcon()
            }
        }
        scope.launch {
            graph.dictation.level.collect { if (sink != null) overlay?.setLevel(it) }
        }
        _running.value = true
        look()
    }

    private fun showDictation(state: DictationState) {
        overlay?.show(state, languageLabel(graph.settings.now.language))
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val app = event.packageName?.toString()
            // Keyboards and system panels come and go over an app without leaving it.
            if (app != null && app != packageName && event.isFullScreen) {
                if (app != foreground) dismissedIn = null
                foreground = app
            }
        }
        look()
    }

    override fun onInterrupt() = Unit

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay?.onScreenChanged()
        look()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        _running.value = false
        if (sink != null) graph.dictation.cancel()
        overlay?.destroy()
        overlay = null
        try {
            unregisterReceiver(screenOff)
        } catch (_: IllegalArgumentException) {
        }
        scope.cancel()
        return super.onUnbind(intent)
    }

    // Finding the text field

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onCreateInputMethod(): InputMethod = object : InputMethod(this) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
            super.onStartInput(attribute, restarting)
            look()
        }

        override fun onFinishInput() {
            super.onFinishInput()
            look()
        }
    }

    /** Events come in bursts; one look a moment after the last is enough, and one soon after the first. */
    private fun look() {
        if (looking?.isActive == true) {
            lookAgain = true
            return
        }
        looking = scope.launch {
            do {
                lookAgain = false
                delay(LOOK_DELAY)
                val (found, keyboard) = withContext(typing) { findField() to keyboardBounds() }
                overlay?.keyboard(keyboard)
                val appeared = field == null && found != null
                field = found
                refreshIcon()
                if (appeared && iconAllowed()) graph.engine.warmUp()
            } while (lookAgain)
        }
    }

    private var lookAgain = false

    private fun findField(): Field? {
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) return null
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val editor = if (Build.VERSION.SDK_INT >= 33) inputMethod?.takeIf { it.currentInputStarted }?.currentInputEditorInfo else null
        val type = editor?.inputType ?: focused?.inputType ?: 0
        if (focused?.isPassword == true || isPassword(type)) return null
        val editable = focused?.isEditable == true
        if (!editable && (editor == null || editor.inputType == InputType.TYPE_NULL)) return null
        return Field(
            app = (focused?.packageName ?: editor?.packageName)?.toString(),
            multiline = focused?.isMultiLine == true || type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0,
            node = focused.takeIf { editable },
        )
    }

    private fun isPassword(type: Int): Boolean {
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun keyboardBounds(): Rect? = windows
        .firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        ?.let { window -> Rect().also(window::getBoundsInScreen) }

    private fun iconAllowed(): Boolean {
        val settings = graph.settings.now
        if (!settings.bubbleEnabled) return false
        val app = field?.app ?: foreground
        return app == null || (app != dismissedIn && app !in settings.hiddenApps)
    }

    private fun refreshIcon() {
        val always = graph.settings.now.bubbleVisibility == BubbleVisibility.Always
        val busyElsewhere = sink == null && graph.dictation.state.value.isActive
        overlay?.want(iconAllowed() && !busyElsewhere && (field != null || always))
    }

    // Typing

    private fun access(field: Field): FieldAccess? {
        if (Build.VERSION.SDK_INT >= 33 && connection() != null) return ConnectionAccess(::connection)
        return field.node?.let(::NodeAccess)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun connection(): InputMethod.AccessibilityInputConnection? = inputMethod
        ?.takeIf { it.currentInputStarted && !isPassword(it.currentInputEditorInfo?.inputType ?: 0) }
        ?.currentInputConnection

    private inner class FieldSink(private val target: Field?) : DictationSink {
        override val multiline = target?.multiline ?: true
        override val app = target?.app?.let(::appName)

        private val writer = target?.let(::access)?.let { FieldWriter(it, wordByWord = graph.settings.now.typeLive) }
        private var latest: Pair<String, String>? = null
        private var job: Job? = null

        override fun onText(settled: String, live: String) {
            if (writer == null) return
            // While one update is on its way, only the newest of those after it matters.
            latest = settled to live
            if (job?.isActive == true) return
            job = scope.launch {
                while (true) {
                    val (sure, all) = latest ?: break
                    latest = null
                    withContext(typing) { writer.show(sure, all) }
                }
            }
        }

        override suspend fun onFinished(text: String): Outcome {
            latest = null
            job?.join()
            val typed = withContext(typing) { writer?.finish(text) ?: false }
            if (typed) return Outcome.Typed
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
            return Outcome.Copied
        }

        override fun onCancelled() {
            latest = null
            scope.launch {
                job?.join()
                withContext(typing) { writer?.undo() }
            }
        }

        fun undo() = onCancelled()
    }

    private fun appName(id: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(id, 0)).toString()
    } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
        id
    }

    private inner class OverlayEvents : OverlayController.Listener {
        private var last: FieldSink? = null

        override fun onStart() {
            val new = FieldSink(field)
            if (graph.dictation.state.value !is DictationState.Idle) graph.dictation.acknowledge()
            sink = new
            last = new
            if (!graph.dictation.start(new)) showDictation(graph.dictation.state.value)
        }

        override fun onFinish() = graph.dictation.stop()
        override fun onCancel() {
            switchingLanguage?.cancel()
            graph.dictation.cancel()
        }

        override fun onUndo() {
            last?.undo()
        }

        override fun onLanguage() {
            if (switchingLanguage?.isActive == true) return
            // One recognition has one language, so this begins again in the other one.
            val next = if (graph.settings.now.language == "fa") "en" else "fa"
            switchingLanguage = scope.launch {
                try {
                    graph.dictation.cancel()
                    graph.settings.apply { it.copy(language = next) }
                    graph.settings.loaded.filterNotNull().first { it.language == next }
                    graph.dictation.state.first { !it.isActive }
                    onStart()
                } finally {
                    switchingLanguage = null
                    if (graph.dictation.state.value is DictationState.Idle && sink != null) {
                        showDictation(DictationState.Idle)
                        sink = null
                        refreshIcon()
                    }
                }
            }
        }

        override fun onOpenApp() {
            startActivity(Intent(this@BegooAccessibilityService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        override fun onPlaced(onRight: Boolean, height: Float) =
            graph.settings.update { it.copy(bubbleOnRight = onRight, bubbleHeight = height) }

        override fun onHidden() {
            dismissedIn = field?.app ?: foreground
            refreshIcon()
        }

        override fun onNoticeOver() {
            sink = null
            graph.dictation.acknowledge()
        }
    }

    companion object {
        private const val LOOK_DELAY = 70L
        private val _running = MutableStateFlow(false)

        /** True while Android has the service connected. */
        val running: StateFlow<Boolean> = _running

        fun languageLabel(code: String) = if (code == "fa") "فا" else code.uppercase()
    }
}
