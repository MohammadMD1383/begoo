package app.begoo.overlay

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.begoo.graph
import app.begoo.typing.BegooAccessibilityService
import app.begoo.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** Quick Settings switch for the floating icon. */
class BubbleTileService : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).apply {
            launch {
                graph.settings.loaded.filterNotNull().collect { settings ->
                    qsTile?.apply {
                        state = if (settings.bubbleEnabled && BegooAccessibilityService.running.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                        updateTile()
                    }
                }
            }
        }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
    }

    override fun onClick() {
        if (BegooAccessibilityService.running.value) {
            graph.settings.update { it.copy(bubbleEnabled = !it.bubbleEnabled) }
        } else {
            openApp() // the icon cannot work before the app is set up
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
