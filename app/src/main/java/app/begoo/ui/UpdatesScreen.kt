package app.begoo.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.begoo.AppGraph
import app.begoo.BuildConfig
import app.begoo.R
import app.begoo.engine.Components
import app.begoo.engine.EngineComponent
import app.begoo.update.UpdatePart
import app.begoo.update.UpdateProblem
import app.begoo.update.UpdateState
import app.begoo.update.UpdateStep

@Composable
fun UpdatesScreen(graph: AppGraph, onBack: () -> Unit) {
    val s = graph.settings.loaded.collectAsStateWithLifecycle().value ?: return
    val state by graph.updater.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Page(stringResource(R.string.up_title), onBack) {
        Group(null) {
            ComponentRow(
                R.drawable.ic_voice, stringResource(R.string.up_model), stringResource(R.string.up_model_name, localDigits(state.active.model.version.toString())),
                state.active.model.builtIn, state.model?.let { it.version.toString() to it.download.size },
            )
            Line()
            ComponentRow(
                R.drawable.ic_cpu, stringResource(R.string.up_engine), stringResource(R.string.up_engine_name, localDigits(state.active.engine.label)),
                state.active.engine.builtIn,
                state.engine?.let { EngineComponent(it.build, "", false).label to it.downloads.getValue(Components.abi).size },
            )
            Line()
            Actions(graph, state, s.lastUpdateCheck)
        }
        state.app?.let { app ->
            Group(null) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.up_app, localDigits(app.versionName)), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Button({ context.openWeb(app.url) }) { Text(stringResource(R.string.up_app_action)) }
                }
            }
        }
        Group(null) {
            SwitchRow(stringResource(R.string.up_auto), s.autoCheckUpdates, stringResource(R.string.up_auto_body)) { v -> graph.settings.update { it.copy(autoCheckUpdates = v) } }
            if (s.autoCheckUpdates) {
                Line()
                ChoiceRow(
                    stringResource(R.string.up_interval),
                    listOf(1 to stringResource(R.string.daily), 7 to stringResource(R.string.weekly), 30 to stringResource(R.string.monthly)), s.updateIntervalDays,
                ) { v -> graph.settings.update { it.copy(updateIntervalDays = v) } }
                Line()
                SwitchRow(stringResource(R.string.up_auto_install), s.autoInstallUpdates) { v -> graph.settings.update { it.copy(autoInstallUpdates = v) } }
                Line()
                SwitchRow(stringResource(R.string.up_wifi), s.updateOnWifiOnly) { v -> graph.settings.update { it.copy(updateOnWifiOnly = v) } }
            }
        }
    }
}

@Composable
private fun ComponentRow(icon: Int, title: String, name: String, builtIn: Boolean, found: Pair<String, Long>?) {
    Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDisc(icon, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(name, style = MaterialTheme.typography.titleMedium)
            if (found == null) {
                Text(
                    stringResource(if (builtIn) R.string.up_builtin else R.string.up_downloaded),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val (version, size) = found
                Text(
                    stringResource(R.string.up_available, localDigits(version)) + "  ·  " + stringResource(R.string.up_size, localNumber(size / 1_000_000.0, 1)),
                    style = MaterialTheme.typography.bodySmall, color = LocalAccents.current.saffron,
                )
            }
        }
    }
}

@Composable
private fun Actions(graph: AppGraph, state: UpdateState, lastCheck: Long) {
    Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val step = state.step
        if (step != UpdateStep.Idle) {
            Text(
                stringResource(
                    when (step) {
                        is UpdateStep.Downloading -> if (step.part == UpdatePart.Model) R.string.up_downloading_model else R.string.up_downloading_engine
                        is UpdateStep.Testing -> R.string.up_testing
                        else -> R.string.up_checking
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            val bar = Modifier.fillMaxWidth().padding(top = 12.dp)
            if (step is UpdateStep.Downloading) LinearProgressIndicator({ step.progress }, bar) else LinearProgressIndicator(bar)
            return@Column
        }
        val message = when {
            state.problem == UpdateProblem.Offline -> R.string.up_offline
            state.problem == UpdateProblem.Failed -> R.string.up_failed
            state.problem == UpdateProblem.Unsuitable -> R.string.up_unsuitable
            lastCheck > 0 && !state.hasComponents -> R.string.up_current
            else -> null
        }
        if (message != null) {
            Text(
                stringResource(message), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium,
                color = if (state.problem == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            if (lastCheck > 0) stringResource(R.string.up_last, dateName(lastCheck)) else stringResource(R.string.up_never),
            Modifier.fillMaxWidth().padding(bottom = 14.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val wide = Modifier.fillMaxWidth().heightIn(min = 50.dp)
        if (state.hasComponents) {
            Button({ graph.updater.launch(install = true, check = false) }, wide, shape = MaterialTheme.shapes.medium) {
                Glyph(R.drawable.ic_download, Modifier.padding(end = 8.dp), MaterialTheme.colorScheme.onPrimary, 26.dp)
                Text(stringResource(R.string.up_install))
            }
        } else {
            FilledTonalButton({ graph.updater.launch(install = false) }, wide, shape = MaterialTheme.shapes.medium) {
                Glyph(R.drawable.ic_refresh, Modifier.padding(end = 8.dp), MaterialTheme.colorScheme.onSecondaryContainer, 26.dp)
                Text(stringResource(R.string.up_check))
            }
        }
    }
}

private class Credit(val name: String, val about: Int, val licence: String, val url: String)

private val Credits = listOf(
    Credit("Shenava Rizeh", R.string.about_model, "GPL-3.0-or-later", "https://huggingface.co/Reza2kn"),
    Credit("TinyASR", R.string.about_engine, "GPL-3.0-or-later", "https://github.com/dkaraush/tinyasr"),
    Credit("Silero VAD", R.string.about_vad, "MIT", "https://github.com/snakers4/silero-vad"),
    Credit("Vazirmatn", R.string.about_font, "OFL-1.1", "https://github.com/rastikerdar/vazirmatn"),
    Credit("Lucide", R.string.about_icons, "ISC", "https://lucide.dev"),
)

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    Page(stringResource(R.string.about_title), onBack) {
        Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            IconDisc(R.drawable.ic_begoo_mono, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, size = 92.dp)
            Text(stringResource(R.string.app_name), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.about_version, localDigits(BuildConfig.VERSION_NAME)),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text(stringResource(R.string.about_privacy_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.about_privacy_body), Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            stringResource(R.string.about_licence), Modifier.padding(start = 6.dp, end = 6.dp, top = 22.dp, bottom = 10.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(Modifier.fillMaxWidth()) {
            Credits.forEachIndexed { i, credit ->
                if (i > 0) Line()
                LinkRow(credit.name, credit.licence, stringResource(credit.about)) { context.openWeb(credit.url) }
            }
        }
    }
}
