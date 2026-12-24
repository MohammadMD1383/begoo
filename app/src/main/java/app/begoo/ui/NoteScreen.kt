package app.begoo.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.begoo.AppGraph
import app.begoo.R
import app.begoo.dictation.DictationSink
import app.begoo.dictation.DictationState
import app.begoo.dictation.Outcome
import app.begoo.dictation.Problem
import app.begoo.dictation.isActive
import app.begoo.overlay.WaveView

/** Dictation inside the app: speak, correct, copy or share. Needs no accessibility permission. */
@Composable
fun NoteScreen(graph: AppGraph, setup: Setup, onBack: () -> Unit) {
    val state by graph.dictation.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var note by rememberSaveable { mutableStateOf("") }
    val sink = remember {
        object : DictationSink {
            override val multiline = true
            override val app: String? = null
            override suspend fun onFinished(text: String): Outcome {
                note = if (note.isBlank()) text else note.trimEnd() + " " + text
                return Outcome.Kept
            }
        }
    }
    val begin: () -> Unit = {
        if (setup.microphone) {
            graph.dictation.acknowledge()
            graph.dictation.start(sink)
        } else {
            setup.askMicrophone()
        }
    }
    // Opening the page means wanting to speak.
    LaunchedEffect(setup.microphone) { if (setup.microphone && note.isEmpty() && !state.isActive) begin() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { graph.dictation.stop() }
    DisposableEffect(Unit) {
        onDispose {
            graph.dictation.stop()
            graph.dictation.acknowledge()
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        PageTitle(stringResource(R.string.note_title), onBack) {
            if (note.isNotBlank() && !state.isActive) {
                IconButton({ context.copyText(note) }) { Glyph(R.drawable.ic_copy, description = stringResource(R.string.copy)) }
                IconButton({ context.shareText(note) }) { Glyph(R.drawable.ic_share, description = stringResource(R.string.share)) }
                IconButton({ note = "" }) { Glyph(R.drawable.ic_trash, description = stringResource(R.string.delete)) }
            }
        }
        val scroll = rememberScrollState()
        val live = when (val s = state) {
            is DictationState.Listening -> s.text to s.settled
            is DictationState.Finishing -> s.text to s.text.length
            else -> null
        }
        LaunchedEffect(live?.first?.length) { if (live != null) scroll.animateScrollTo(scroll.maxValue) }
        Box(Modifier.weight(1f).widthIn(max = ContentWidth).fillMaxWidth().padding(horizontal = 24.dp).verticalScroll(scroll)) {
            val style = MaterialTheme.typography.titleLarge.copy(
                color = MaterialTheme.colorScheme.onBackground, lineHeight = MaterialTheme.typography.headlineSmall.lineHeight,
                fontWeight = MaterialTheme.typography.bodyLarge.fontWeight, textDirection = TextDirection.Content,
            )
            if (live == null) {
                BasicTextField(
                    note, { note = it }, Modifier.fillMaxWidth(),
                    textStyle = style, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                )
                if (note.isEmpty()) Text(stringResource(R.string.note_hint), style = style, color = MaterialTheme.colorScheme.outline)
            } else {
                val (text, settled) = live
                val faint = MaterialTheme.colorScheme.outline
                val hint = stringResource(R.string.note_hint)
                Text(
                    buildAnnotatedString {
                        if (note.isNotBlank()) append(note.trimEnd() + " ")
                        append(text.take(settled))
                        withStyle(SpanStyle(color = faint)) { append(text.drop(settled)) }
                        if (length == 0) withStyle(SpanStyle(color = faint)) { append(hint) }
                    },
                    Modifier.fillMaxWidth(), style = style,
                )
            }
        }
        Controls(graph, state, begin)
    }
}

@Composable
private fun Controls(graph: AppGraph, state: DictationState, begin: () -> Unit) {
    val level by graph.dictation.level.collectAsStateWithLifecycle()
    val listening = state is DictationState.Listening
    val finishing = state is DictationState.Finishing
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 20.dp, top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().height(44.dp).padding(horizontal = 32.dp)) {
            if (state.isActive) {
                AndroidView(::WaveView, Modifier.fillMaxSize()) {
                    it.thinking = finishing || (state as? DictationState.Listening)?.engineReady == false
                    it.level = level
                }
            }
        }
        val message = when (state) {
            is DictationState.Listening -> if (state.engineReady) R.string.note_listening else R.string.note_preparing
            is DictationState.Finishing -> R.string.note_finishing
            is DictationState.Failed -> when (state.problem) {
                Problem.NoMicrophonePermission -> R.string.problem_permission
                Problem.MicrophoneBusy -> R.string.problem_busy
                Problem.MicrophoneSilent -> R.string.problem_silent
                Problem.Engine -> R.string.problem_engine
                Problem.NothingHeard -> R.string.problem_nothing
            }
            is DictationState.Done -> R.string.note_again
            DictationState.Idle -> R.string.note_start
        }
        Text(stringResource(message), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

        val pulse by animateFloatAsState(if (listening) 1f + level * 0.35f else 1f, label = "pulse")
        val color by animateColorAsState(if (listening) LocalAccents.current.coral else MaterialTheme.colorScheme.primary, label = "button")
        Box(Modifier.size(112.dp), Alignment.Center) {
            Box(Modifier.size(80.dp).scale(pulse).background(color.copy(alpha = if (listening) 0.22f else 0f), CircleShape))
            Row(
                Modifier.size(76.dp).clip(CircleShape).background(color)
                    .clickable(enabled = !finishing, role = Role.Button) { if (listening) graph.dictation.stop() else begin() },
                Arrangement.Center, Alignment.CenterVertically,
            ) {
                Glyph(
                    if (listening) R.drawable.ic_stop else R.drawable.ic_begoo_mono,
                    tint = MaterialTheme.colorScheme.onPrimary, size = if (listening) 28.dp else 44.dp,
                    description = stringResource(if (listening) R.string.note_stop else R.string.note_start),
                )
            }
        }
    }
}
