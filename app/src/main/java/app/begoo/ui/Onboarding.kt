package app.begoo.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.begoo.R

private const val WELCOME = 0
private const val MICROPHONE = 1
private const val TYPING = 2
private const val TRY = 3

/** Welcome, the two permissions, and a first try. */
@Composable
fun Onboarding(setup: Setup, startStep: Int = WELCOME, onDone: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(startStep) }
    BackHandler(step > WELCOME) { step-- }
    // Moving on by itself once Android says yes.
    LaunchedEffect(setup.microphone) { if (setup.microphone && step == MICROPHONE) step = TYPING }
    LaunchedEffect(setup.typing) { if (setup.typing && step == TYPING) step = TRY }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Dots(step, Modifier.padding(top = 20.dp))
        AnimatedContent(
            step,
            Modifier.weight(1f).widthIn(max = 480.dp),
            transitionSpec = { (fadeIn() + slideInVertically { it / 12 }) togetherWith fadeOut() },
            label = "step",
        ) { shown ->
            when (shown) {
                WELCOME -> Step(
                    R.drawable.ic_begoo_mono, R.string.welcome_title, R.string.welcome_body,
                    primary = R.string.welcome_start to {
                        step = if (!setup.microphone) MICROPHONE else if (!setup.typing) TYPING else TRY
                    },
                    large = true,
                )
                MICROPHONE -> Step(
                    R.drawable.ic_mic, R.string.step_mic_title, R.string.step_mic_body,
                    primary = R.string.step_mic_action to setup.askMicrophone,
                    secondary = R.string.skip to { step = TYPING },
                )
                TYPING -> Step(
                    R.drawable.ic_keyboard, R.string.step_access_title, R.string.step_access_body,
                    primary = R.string.step_access_action to setup.openAccessibility,
                    secondary = R.string.skip to { step = TRY },
                ) { RestrictedHelp(setup, Modifier.padding(top = 24.dp)) }
                else -> Step(
                    R.drawable.ic_voice, R.string.step_try_title, R.string.step_try_body,
                    primary = R.string.finish_setup to onDone,
                ) { TryIt() }
            }
        }
    }
}

@Composable
private fun Dots(step: Int, modifier: Modifier) {
    Row(modifier, Arrangement.spacedBy(6.dp)) {
        repeat(TRY + 1) { i ->
            Box(
                Modifier.size(width = if (i == step) 22.dp else 7.dp, height = 7.dp)
                    .background(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape),
            )
        }
    }
}

@Composable
private fun Step(
    @DrawableRes icon: Int,
    title: Int,
    body: Int,
    primary: Pair<Int, () -> Unit>,
    secondary: Pair<Int, () -> Unit>? = null,
    large: Boolean = false,
    extra: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier.size(if (large) 132.dp else 96.dp).background(LocalAccents.current.hero, RoundedCornerShape(if (large) 44.dp else 34.dp)),
                Alignment.Center,
            ) { Glyph(icon, tint = LocalAccents.current.onHero, size = if (large) 80.dp else 44.dp) }
            Text(
                stringResource(title),
                Modifier.padding(top = 28.dp),
                style = if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(body),
                Modifier.padding(top = 10.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            extra()
            Spacer(Modifier.height(16.dp))
        }
        Button(primary.second, Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.medium) {
            Text(stringResource(primary.first), style = MaterialTheme.typography.titleMedium)
        }
        if (secondary != null) {
            TextButton(secondary.second, Modifier.padding(top = 4.dp)) { Text(stringResource(secondary.first)) }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** Android 13 and newer lock the accessibility switch of apps from outside the store. */
@Composable
fun RestrictedHelp(setup: Setup, modifier: Modifier = Modifier) {
    if (android.os.Build.VERSION.SDK_INT < 33) return
    var open by rememberSaveable { mutableStateOf(false) }
    if (!open) {
        TextButton({ open = true }, modifier) { Text(stringResource(R.string.restricted_title)) }
        return
    }
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Text(stringResource(R.string.restricted_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.restricted_body), Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(setup.openAppInfo, Modifier.align(Alignment.End)) { Text(stringResource(R.string.restricted_action)) }
        }
    }
}

@Composable
private fun TryIt() {
    var text by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(
        text, { text = it },
        Modifier.fillMaxWidth().padding(top = 24.dp),
        placeholder = { Text(stringResource(R.string.step_try_placeholder)) },
        minLines = 3,
        shape = MaterialTheme.shapes.medium,
        textStyle = MaterialTheme.typography.bodyLarge,
    )
    Text(
        stringResource(R.string.step_try_tips),
        Modifier.padding(top = 14.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}
