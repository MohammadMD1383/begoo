package app.begoo

import android.app.Application
import android.content.Context
import app.begoo.data.Dictionary
import app.begoo.data.History
import app.begoo.data.SettingsStore
import app.begoo.dictation.Dictation
import app.begoo.engine.Components
import app.begoo.engine.EngineClient
import app.begoo.update.UpdateWorker
import app.begoo.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class BegooApp : Application() {
    /** Created on first use: the engine processes never need it. */
    val graph by lazy { AppGraph(this) }

    override fun onCreate() {
        super.onCreate()
        if (isMainProcess()) graph.start()
    }

    private fun isMainProcess(): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 28) return getProcessName() == packageName
        val pid = android.os.Process.myPid()
        val name = getSystemService(android.app.ActivityManager::class.java).runningAppProcesses?.find { it.pid == pid }?.processName
        return name == null || name == packageName
    }
}

/** The app's long-lived parts and how they fit together. */
class AppGraph(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(context, scope)
    val history = History(context, scope)
    val dictionary = Dictionary(context, scope)
    val components = Components(context)
    val engine = EngineClient(context, components, scope)
    val dictation = Dictation(context, scope, engine, settings, history, dictionary)
    val updater = Updater(context, components, engine, settings, scope)

    fun start() {
        scope.launch {
            settings.loaded.filterNotNull()
                .map { UpdateWorker.Plan(it.autoCheckUpdates, it.updateIntervalDays, it.updateOnWifiOnly) }
                .distinctUntilChanged()
                .collect { UpdateWorker.schedule(context, it) }
        }
    }
}

val Context.graph: AppGraph get() = (applicationContext as BegooApp).graph
