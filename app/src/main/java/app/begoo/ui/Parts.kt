package app.begoo.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.begoo.R
import java.text.NumberFormat
import java.util.Locale

/** The widest a column of text or settings gets, on tablets and unfolded phones. */
val ContentWidth = 640.dp

@Composable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/** A number in the digits of the app's language. */
@Composable
fun localNumber(value: Number, fractionDigits: Int = 0): String =
    NumberFormat.getInstance(currentLocale()).apply { maximumFractionDigits = fractionDigits }.format(value)

/** Digits inside a version or date text, in the app's language. */
@Composable
fun localDigits(text: String): String = if (currentLocale().language != "fa") text else text.map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

@Composable
fun Glyph(@DrawableRes icon: Int, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, size: Dp = 22.dp, description: String? = null) {
    Icon(painterResource(icon), description, modifier.size(size), tint)
}

/** An icon on a soft disc. */
@Composable
fun IconDisc(@DrawableRes icon: Int, container: Color, tint: Color, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    Box(modifier.size(size).background(container, CircleShape), Alignment.Center) { Glyph(icon, tint = tint, size = size * 0.48f) }
}

/** A page that scrolls as a whole, under a large title, or a back arrow for inner pages. */
@Composable
fun Page(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        PageTitle(title, onBack, actions)
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = ContentWidth).fillMaxWidth().padding(horizontal = 20.dp), content = content)
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars).padding(bottom = 24.dp))
            Spacer(Modifier.size(24.dp))
        }
    }
}

@Composable
fun PageTitle(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.widthIn(max = ContentWidth).fillMaxWidth().heightIn(min = 64.dp)
            .padding(start = if (onBack == null) 20.dp else 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onBack) { Glyph(R.drawable.ic_arrow_back, tint = MaterialTheme.colorScheme.onSurface, description = stringResource(R.string.back)) }
            Spacer(Modifier.width(4.dp))
        }
        Text(
            title,
            Modifier.weight(1f),
            style = if (onBack == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, color: Color = MaterialTheme.colorScheme.surfaceContainerLow, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.large
    if (onClick == null) {
        Surface(modifier, shape, color) { Column(content = content) }
    } else {
        Surface(onClick, modifier, shape = shape, color = color) { Column(content = content) }
    }
}

/** A titled group of settings. */
@Composable
fun Group(title: String?, content: @Composable ColumnScope.() -> Unit) {
    if (title != null) {
        Text(
            title,
            Modifier.padding(start = 6.dp, top = 22.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    } else {
        Spacer(Modifier.size(12.dp))
    }
    Card(Modifier.fillMaxWidth(), content = content)
}

@Composable
fun Line() = HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)

private val RowPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)

@Composable
private fun RowTexts(title: String, body: String?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, body: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowTexts(title, body, Modifier.weight(1f).padding(end = 14.dp))
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
fun LinkRow(title: String, value: String? = null, body: String? = null, badge: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowTexts(title, body, Modifier.weight(1f).padding(end = 12.dp))
        if (badge) Box(Modifier.padding(end = 8.dp).size(9.dp).background(LocalAccents.current.coral, CircleShape))
        if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Glyph(R.drawable.ic_chevron, Modifier.padding(start = 6.dp), size = 18.dp)
    }
}

/** A setting with a few choices, all visible. */
@Composable
fun <T> ChoiceRow(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(RowPadding)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Segments(options, selected, Modifier.padding(top = 10.dp), onSelect)
    }
}

@Composable
fun <T> Segments(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    Row(
        modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(15.dp)).padding(4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((value, label) in options) {
            val on = value == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .selectable(on, remember { MutableInteractionSource() }, ripple(), role = Role.RadioButton) { onSelect(value) }
                    .heightIn(min = 40.dp).padding(horizontal = 6.dp),
                Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun SliderRow(title: String, value: Float, range: ClosedFloatingPointRange<Float>, label: @Composable (Float) -> String, onChange: (Float) -> Unit) {
    var shown by remember(value) { mutableFloatStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(RowPadding)) {
        Row {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(label(shown), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(shown, { shown = it }, valueRange = range, onValueChangeFinished = { onChange(shown) })
    }
}

/** What a list shows when it has nothing to show. */
@Composable
fun EmptyState(@DrawableRes icon: Int, title: String, body: String?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconDisc(icon, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, size = 72.dp)
        Text(title, Modifier.padding(top = 18.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (body != null) {
            Text(body, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}
