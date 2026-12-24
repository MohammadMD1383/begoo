package app.begoo.ui

import android.content.Intent
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.begoo.AppGraph
import app.begoo.BuildConfig
import app.begoo.R
import app.begoo.data.Accuracy
import app.begoo.data.BubbleVisibility
import app.begoo.data.Digits
import app.begoo.data.Settings
import app.begoo.data.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(graph: AppGraph, open: (Inner) -> Unit) {
    val s = graph.settings.loaded.collectAsStateWithLifecycle().value ?: return
    val updates by graph.updater.state.collectAsStateWithLifecycle()
    fun set(change: (Settings) -> Settings) = graph.settings.update(change)
    val percent: @Composable (Float) -> String = { localNumber((it * 100).roundToInt()) + if (currentLocale().language == "fa") "٪" else "%" }

    Page(stringResource(R.string.tab_settings)) {
        Group(stringResource(R.string.set_speech)) {
            ChoiceRow(stringResource(R.string.set_language), listOf("fa" to stringResource(R.string.persian), "en" to stringResource(R.string.english)), s.language) { v -> set { it.copy(language = v) } }
            Line()
            ChoiceRow(
                stringResource(R.string.set_accuracy),
                listOf(Accuracy.Best to stringResource(R.string.accuracy_best), Accuracy.Saver to stringResource(R.string.accuracy_saver)), s.accuracy,
            ) { v -> set { it.copy(accuracy = v) } }
            Line()
            SwitchRow(stringResource(R.string.set_auto_punctuation), s.autoPunctuation, stringResource(R.string.set_auto_punctuation_body)) { v -> set { it.copy(autoPunctuation = v) } }
            Line()
            SwitchRow(stringResource(R.string.set_commands), s.voiceCommands, stringResource(R.string.set_commands_body)) { v -> set { it.copy(voiceCommands = v) } }
            Line()
            SwitchRow(stringResource(R.string.set_spoken_punctuation), s.spokenPunctuation, stringResource(R.string.set_spoken_punctuation_body)) { v -> set { it.copy(spokenPunctuation = v) } }
            Line()
            ChoiceRow(
                stringResource(R.string.set_digits),
                listOf(Digits.AsHeard to stringResource(R.string.digits_heard), Digits.Persian to "۱۲۳", Digits.Latin to "123"), s.digits,
            ) { v -> set { it.copy(digits = v) } }
            Line()
            ChoiceRow(
                stringResource(R.string.set_auto_stop),
                listOf(5, 10, 20).map { it to stringResource(R.string.seconds, localNumber(it)) } + (0 to stringResource(R.string.never)), s.autoStopSeconds,
            ) { v -> set { it.copy(autoStopSeconds = v) } }
        }

        Group(stringResource(R.string.set_icon)) {
            SwitchRow(stringResource(R.string.set_icon_enabled), s.bubbleEnabled) { v -> set { it.copy(bubbleEnabled = v) } }
            Line()
            ChoiceRow(
                stringResource(R.string.set_icon_when),
                listOf(BubbleVisibility.TextFields to stringResource(R.string.icon_fields), BubbleVisibility.Always to stringResource(R.string.icon_always)), s.bubbleVisibility,
            ) { v -> set { it.copy(bubbleVisibility = v) } }
            Line()
            SliderRow(stringResource(R.string.set_icon_size), s.bubbleScale, 0.75f..1.4f, percent) { v -> set { it.copy(bubbleScale = v) } }
            Line()
            SliderRow(stringResource(R.string.set_icon_opacity), s.bubbleOpacity, 0.35f..1f, percent) { v -> set { it.copy(bubbleOpacity = v) } }
            Line()
            LinkRow(
                stringResource(R.string.set_hidden_apps),
                if (s.hiddenApps.isEmpty()) stringResource(R.string.none) else localNumber(s.hiddenApps.size),
            ) { open(Inner.HiddenApps) }
        }

        Group(stringResource(R.string.set_typing)) {
            SwitchRow(stringResource(R.string.set_type_live), s.typeLive, stringResource(R.string.set_type_live_body)) { v -> set { it.copy(typeLive = v) } }
            Line()
            SwitchRow(stringResource(R.string.set_haptics), s.haptics) { v -> set { it.copy(haptics = v) } }
            Line()
            SwitchRow(stringResource(R.string.set_pause_media), s.pauseMedia) { v -> set { it.copy(pauseMedia = v) } }
        }

        Group(stringResource(R.string.set_privacy)) {
            SwitchRow(stringResource(R.string.set_keep_history), s.keepHistory, stringResource(R.string.set_keep_history_body)) { v -> set { it.copy(keepHistory = v) } }
        }

        Group(stringResource(R.string.set_app)) {
            LinkRow(stringResource(R.string.set_updates), badge = updates.hasComponents || updates.app != null) { open(Inner.Updates) }
            Line()
            ChoiceRow(stringResource(R.string.set_app_language), listOf("" to stringResource(R.string.system), "fa" to "فارسی", "en" to "English"), s.appLanguage) { v -> set { it.copy(appLanguage = v) } }
            Line()
            ChoiceRow(
                stringResource(R.string.set_theme),
                listOf(ThemeMode.System to stringResource(R.string.system), ThemeMode.Light to stringResource(R.string.theme_light), ThemeMode.Dark to stringResource(R.string.theme_dark)), s.theme,
            ) { v -> set { it.copy(theme = v) } }
            Line()
            LinkRow(stringResource(R.string.set_about), localDigits(BuildConfig.VERSION_NAME)) { open(Inner.About) }
        }
    }
}

private class InstalledApp(val id: String, val name: String, val icon: Drawable)

@Composable
fun HiddenAppsScreen(graph: AppGraph, onBack: () -> Unit) {
    val settings = graph.settings.loaded.collectAsStateWithLifecycle().value ?: return
    val packages = LocalContext.current.packageManager
    val own = LocalContext.current.packageName
    val apps by produceState(emptyList<InstalledApp>()) {
        value = withContext(Dispatchers.IO) {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            packages.queryIntentActivities(launcher, 0).map { it.activityInfo }.filter { it.packageName != own }.distinctBy { it.packageName }
                .map { InstalledApp(it.packageName, it.applicationInfo.loadLabel(packages).toString(), it.applicationInfo.loadIcon(packages)) }
                .sortedWith(compareBy(Collator.getInstance()) { it.name })
        }
    }
    Page(stringResource(R.string.apps_title), onBack) {
        Text(
            stringResource(R.string.apps_body), Modifier.padding(horizontal = 6.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (apps.isNotEmpty()) Group(null) {
            apps.forEachIndexed { i, app ->
                if (i > 0) Line()
                val hidden = app.id in settings.hiddenApps
                Row(
                    Modifier.fillMaxWidth().toggleable(hidden, role = Role.Switch) { on ->
                        graph.settings.update { it.copy(hiddenApps = if (on) it.hiddenApps + app.id else it.hiddenApps - app.id) }
                    }.padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val icon = androidx.compose.runtime.remember(app.id) { BitmapPainter(app.icon.toBitmap(96, 96).asImageBitmap()) }
                    Image(icon, null, Modifier.size(38.dp))
                    Text(app.name, Modifier.weight(1f).padding(horizontal = 14.dp), style = MaterialTheme.typography.titleMedium)
                    Switch(hidden, onCheckedChange = null)
                }
            }
        }
    }
}
