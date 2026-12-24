package app.begoo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.begoo.AppGraph
import app.begoo.R
import app.begoo.data.Settings
import kotlin.math.roundToInt

/** Typing speed on a phone's keyboard, in words a minute, to compare speaking with. */
private const val THUMBS_WORDS_PER_MINUTE = 35.0

@Composable
fun HomeScreen(graph: AppGraph, setup: Setup, open: (Inner) -> Unit, seeHistory: () -> Unit) {
    val settings = graph.settings.loaded.collectAsStateWithLifecycle().value ?: return
    val history by graph.history.items.collectAsStateWithLifecycle()
    val updates by graph.updater.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = ContentWidth).fillMaxWidth().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.app_name), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                OfflineBadge()
            }
            if (setup.complete) Hero(settings) { on -> graph.settings.update { it.copy(bubbleEnabled = on) } } else SetupCard(setup)
            if (updates.hasComponents) {
                Card(Modifier.fillMaxWidth().padding(top = 12.dp), onClick = { open(Inner.Updates) }) {
                    CardRow(R.drawable.ic_download, R.string.update_ready, R.string.update_ready_body)
                }
            }
            Card(Modifier.fillMaxWidth().padding(top = 12.dp), onClick = { open(Inner.Note) }) {
                CardRow(R.drawable.ic_mic, R.string.home_note_title, R.string.home_note_body)
            }
            if (setup.complete && settings.bubbleEnabled) TryField()
            if (settings.totalWords > 0) Stats(settings)
            if (history.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.recent), Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    TextButton(seeHistory) { Text(stringResource(R.string.see_all)) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (item in history.take(3)) HistoryCard(item, { context.copyText(item.text) }, { context.shareText(item.text) }, null)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun OfflineBadge() {
    Row(
        Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
    ) {
        Glyph(R.drawable.ic_shield, tint = MaterialTheme.colorScheme.onPrimaryContainer, size = 15.dp)
        Text(stringResource(R.string.home_offline), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun Hero(settings: Settings, onToggle: (Boolean) -> Unit) {
    val accents = LocalAccents.current
    val on = settings.bubbleEnabled
    Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(accents.hero)) {
        // The mark, large and quiet, running off the edge.
        Glyph(R.drawable.ic_begoo_mono, Modifier.align(Alignment.BottomEnd).offset(34.dp, 38.dp).alpha(0.13f), accents.onHero, 176.dp)
        Column(Modifier.padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (on) R.string.home_ready_title else R.string.home_off_title),
                    Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.headlineSmall, color = accents.onHero,
                )
                Switch(
                    on, onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF0A7078), checkedTrackColor = Color.White,
                        uncheckedThumbColor = Color.White, uncheckedTrackColor = Color(0x33000000), uncheckedBorderColor = Color(0x99FFFFFF),
                    ),
                )
            }
            Text(
                stringResource(if (on) R.string.home_ready_body else R.string.home_off_body),
                Modifier.padding(top = 8.dp, end = 72.dp, bottom = 10.dp), style = MaterialTheme.typography.bodyLarge, color = accents.onHeroMuted,
            )
        }
    }
}

@Composable
private fun SetupCard(setup: Setup) {
    val accents = LocalAccents.current
    Card(Modifier.fillMaxWidth(), color = accents.saffronContainer) {
        Column(Modifier.padding(20.dp)) {
            Text(stringResource(R.string.home_setup_title), style = MaterialTheme.typography.titleLarge, color = accents.onSaffronContainer)
            Text(
                stringResource(if (setup.microphone) R.string.home_setup_access else R.string.home_setup_mic),
                Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge, color = accents.onSaffronContainer,
            )
            Button(
                if (setup.microphone) setup.openAccessibility else setup.askMicrophone,
                Modifier.padding(top = 14.dp),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(accents.onSaffronContainer, accents.saffronContainer),
            ) { Text(stringResource(if (setup.microphone) R.string.step_access_action else R.string.step_mic_action)) }
        }
    }
    if (setup.microphone) RestrictedHelp(setup, Modifier.padding(top = 8.dp))
}

@Composable
private fun CardRow(icon: Int, title: Int, body: Int) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDisc(icon, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, size = 48.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Glyph(R.drawable.ic_chevron, size = 18.dp)
    }
}

@Composable
private fun TryField() {
    var text by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(
        text, { text = it },
        Modifier.fillMaxWidth().padding(top = 12.dp),
        placeholder = { Text(stringResource(R.string.home_try)) },
        shape = MaterialTheme.shapes.large,
        minLines = 2,
        textStyle = MaterialTheme.typography.bodyLarge,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedBorderColor = Color.Transparent,
        ),
    )
}

@Composable
private fun Stats(settings: Settings) {
    val spoken = settings.totalSpeechMillis / 60_000.0
    val saved = (settings.totalWords / THUMBS_WORDS_PER_MINUTE - spoken).coerceAtLeast(0.0)
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
        Stat(localNumber(settings.totalWords), R.string.stat_words, Modifier.weight(1f))
        Stat(minutes(spoken), R.string.stat_speech, Modifier.weight(1f))
        Stat(minutes(saved), R.string.stat_saved, Modifier.weight(1f))
    }
}

@Composable
private fun minutes(value: Double) = if (value < 10) localNumber(value, 1) else localNumber(value.roundToInt())

@Composable
private fun Stat(value: String, label: Int, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
