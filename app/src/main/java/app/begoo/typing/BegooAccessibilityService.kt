package app.begoo.typing

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.InputMethod
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.text.InputType
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.EditorInfo
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.CoroutineExceptionHandler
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

    private val errors = CoroutineExceptionHandler { _, e -> Log.w(TAG, "service coroutine failed", e) }
    private var scope: CoroutineScope? = null

    /** Everything that waits for another app happens here, in order. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val typing = Dispatchers.IO.limitedParallelism(1)

    private lateinit var graph: AppGraph
    private var overlay: OverlayController? = null
    private var overlayLanguage: String? = null
    private var field: Field? = null
    private var looking: Job? = null
    private var receiverRegistered = false
    private var inForeground = false
    private var foregroundLanguage: String? = null

    /** The app the icon was dragged away in; it stays away until another app is opened. */
    private var dismissedIn: String? = null
    private var foreground: String? = null

    /** The dictation started from the floating icon, if any. */
    private var sink: FieldSink? = null
    private var switchingLanguage: Job? = null

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (sink != null && ::graph.isInitialized) graph.dictation.stop()
            look()
        }
    }

    override fun onServiceConnected() {
        teardown()
        graph = applicationContext.graph
        val activeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + errors)
        scope = activeScope
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                serviceInfo?.let { info ->
                    info.flags = info.flags or AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR
                    serviceInfo = info
                }
            } catch (e: RuntimeException) {
                Log.w(TAG, "input method unavailable, using accessibility nodes", e)
            }
        }
        promoteToForeground(graph.settings.now.appLanguage)
        ContextCompat.registerReceiver(
            this,
            screenOff,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        receiverRegistered = true
        activeScope.launch {
            graph.settings.loaded.filterNotNull().collect { settings ->
                if (overlay == null || overlayLanguage != settings.appLanguage) {
                    overlay?.destroy()
                    overlayLanguage = settings.appLanguage
                    overlay = OverlayController(this@BegooAccessibilityService, localized(settings.appLanguage), OverlayEvents())
                }
                if (!inForeground || foregroundLanguage != settings.appLanguage) {
                    promoteToForeground(settings.appLanguage)
                }
                overlay?.apply(settings)
                refreshIcon()
            }
        }
        activeScope.launch {
            graph.dictation.state.collect { state ->
                if (switchingLanguage?.isActive == true && state is DictationState.Idle) return@collect
                if (sink != null) showDictation(state)
                if (graph.dictation.state.value is DictationState.Idle) sink = null
                refreshIcon()
            }
        }
        activeScope.launch {
            graph.dictation.level.collect { if (sink != null) overlay?.setLevel(it) }
        }
        _running.value = true
        look()
    }

    private fun promoteToForeground(language: String) {
        try {
            val localizedContext = localized(language)
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    localizedContext.getString(R.string.service_channel),
                    NotificationManager.IMPORTANCE_MIN,
                ).apply {
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                },
            )
            val openApp = PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(localizedContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_begoo_mono)
                .setContentTitle(localizedContext.getString(R.string.service_notification_title))
                .setContentText(localizedContext.getString(R.string.service_notification_body))
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
                .setContentIntent(openApp)
                .build()
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            inForeground = true
            foregroundLanguage = language
        } catch (e: RuntimeException) {
            Log.w(TAG, "could not start foreground service", e)
        }
    }

    private fun showDictation(state: DictationState) {
        overlay?.show(state, languageLabel(graph.settings.now.language))
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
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

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Closing the app window from Recents must not stop the accessibility service.
        if (_running.value) {
            if (!inForeground) promoteToForeground(foregroundLanguage ?: overlayLanguage.orEmpty())
            look()
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        _running.value = false
        switchingLanguage?.cancel()
        switchingLanguage = null
        if (sink != null && ::graph.isInitialized) graph.dictation.cancel()
        sink = null
        overlay?.destroy()
        overlay = null
        overlayLanguage = null
        if (inForeground) {
            try {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            } catch (e: RuntimeException) {
                Log.w(TAG, "could not stop foreground service", e)
            }
            inForeground = false
            foregroundLanguage = null
        }
        if (receiverRegistered) {
            try {
                unregisterReceiver(screenOff)
            } catch (_: IllegalArgumentException) {
            }
            receiverRegistered = false
        }
        scope?.cancel()
        scope = null
        looking = null
        lookAgain = false
        field = null
        dismissedIn = null
        foreground = null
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
        val activeScope = scope ?: return
        if (looking?.isActive == true) {
            lookAgain = true
            return
        }
        looking = activeScope.launch {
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

    private fun findField(): Field? = try {
        if (getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return null
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val editor = if (Build.VERSION.SDK_INT >= 33) inputMethod?.takeIf { it.currentInputStarted }?.currentInputEditorInfo else null
        val type = editor?.inputType ?: focused?.inputType ?: 0
        if (focused?.isPassword == true || isPassword(type)) return null
        val editable = focused?.isEditable == true
        if (!editable && (editor == null || editor.inputType == InputType.TYPE_NULL)) return null
        Field(
            app = (focused?.packageName ?: editor?.packageName)?.toString(),
            multiline = focused?.isMultiLine == true || type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0,
            node = focused.takeIf { editable },
        )
    } catch (e: RuntimeException) {
        Log.w(TAG, "could not inspect focused field", e)
        null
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

    private fun keyboardBounds(): Rect? = try {
        windows
            .firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            ?.let { window -> Rect().also(window::getBoundsInScreen) }
    } catch (e: RuntimeException) {
        Log.w(TAG, "could not inspect windows", e)
        null
    }

    private fun iconAllowed(): Boolean {
        if (!::graph.isInitialized) return false
        val settings = graph.settings.now
        if (!settings.bubbleEnabled) return false
        val app = field?.app ?: foreground
        return app == null || (app != dismissedIn && app !in settings.hiddenApps)
    }

    private fun refreshIcon() {
        if (!::graph.isInitialized) return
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
            job = scope?.launch {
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
            getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
            return Outcome.Copied
        }

        override fun onCancelled() {
            latest = null
            scope?.launch {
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
            val activeScope = scope ?: return
            // One recognition has one language, so this begins again in the other one.
            val next = if (graph.settings.now.language == "fa") "en" else "fa"
            switchingLanguage = activeScope.launch {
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
            try {
                startActivity(Intent(this@BegooAccessibilityService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: RuntimeException) {
                Log.w(TAG, "could not open app", e)
            }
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
        private const val TAG = "BegooAccessibility"
        private const val CHANNEL_ID = "service"
        private const val NOTIFICATION_ID = 1
        private const val LOOK_DELAY = 70L
        private val _running = MutableStateFlow(false)

        /** True while Android has the service connected. */
        val running: StateFlow<Boolean> = _running

        fun languageLabel(code: String) = if (code == "fa") "فا" else code.uppercase()
    }
}
