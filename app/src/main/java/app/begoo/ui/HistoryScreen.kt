package app.begoo.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.begoo.AppGraph
import app.begoo.R
import app.begoo.data.HistoryItem
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

@Composable
fun HistoryScreen(graph: AppGraph) {
    val items by graph.history.items.collectAsStateWithLifecycle()
    val settings by graph.settings.loaded.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var clearing by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val deleted = stringResource(R.string.deleted)
    val undo = stringResource(R.string.undo)

    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            PageTitle(stringResource(R.string.tab_history)) {
                if (items.isNotEmpty()) IconButton({ clearing = true }) { Glyph(R.drawable.ic_trash, description = stringResource(R.string.history_clear)) }
            }
            if (items.isEmpty()) {
                EmptyState(
                    R.drawable.ic_history, stringResource(R.string.history_empty_title),
                    stringResource(if (settings?.keepHistory != false) R.string.history_empty_body else R.string.history_off_body),
                )
                return@Column
            }
            val shown = remember(items, query) { items.filter { matches(it, query) } }
            LazyColumn(
                Modifier.widthIn(max = ContentWidth).fillMaxWidth(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "search") { SearchField(query) { query = it } }
                if (shown.isEmpty()) item(key = "none") { EmptyState(R.drawable.ic_search, stringResource(R.string.history_no_match), null) }
                for ((day, group) in shown.groupBy { dayOf(it.createdAt) }) {
                    item(key = day) {
                        Text(dayName(day), Modifier.padding(start = 6.dp, top = 12.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    items(group, key = { it.id }) { item ->
                        HistoryCard(
                            item, { context.copyText(item.text) }, { context.shareText(item.text) },
                            onDelete = {
                                graph.history.delete(item.id)
                                scope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    if (snackbar.showSnackbar(deleted, undo, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) graph.history.restore(item)
                                }
                            },
                            Modifier.animateItem(),
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text(stringResource(R.string.history_clear)) },
        text = { Text(stringResource(R.string.history_clear_confirm)) },
        confirmButton = {
            TextButton({ graph.history.clear(); clearing = false }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ clearing = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Search the way people type: Arabic and Persian forms of a letter, and half-spaces, are the same. */
private fun String.forSearch() = lowercase().replace('ي', 'ی').replace('ك', 'ک').replace("\u200c", "").replace(" ", "")

private fun matches(item: HistoryItem, query: String) =
    query.isBlank() || item.text.forSearch().contains(query.forSearch()) || item.app.orEmpty().forSearch().contains(query.forSearch())

@Composable
fun SearchField(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        query, onChange, Modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(R.string.history_search)) },
        leadingIcon = { Glyph(R.drawable.ic_search, size = 20.dp) },
        trailingIcon = if (query.isEmpty()) null else ({ IconButton({ onChange("") }) { Glyph(R.drawable.ic_close, size = 18.dp, description = stringResource(R.string.close)) } }),
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        textStyle = MaterialTheme.typography.bodyLarge,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedBorderColor = Color.Transparent,
        ),
    )
}

@Composable
fun HistoryCard(item: HistoryItem, onCopy: () -> Unit, onShare: () -> Unit, onDelete: (() -> Unit)?, modifier: Modifier = Modifier) {
    var open by rememberSaveable(item.id) { mutableStateOf(false) }
    Card(modifier.fillMaxWidth(), onClick = { open = !open }) {
        Text(
            item.text, Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp),
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(localDigits(timeOf(item.createdAt)), item.app).joinToString("  ·  "), Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            IconButton(onCopy) { Glyph(R.drawable.ic_copy, size = 18.dp, description = stringResource(R.string.copy)) }
            IconButton(onShare) { Glyph(R.drawable.ic_share, size = 18.dp, description = stringResource(R.string.share)) }
            if (onDelete != null) IconButton(onDelete) { Glyph(R.drawable.ic_trash, size = 18.dp, description = stringResource(R.string.delete)) }
        }
    }
}

@Composable
private fun timeOf(millis: Long): String = DateFormat.getTimeFormat(LocalContext.current).format(Date(millis))

/** Midnight at the start of the day. */
private fun dayOf(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

@Composable
private fun dayName(day: Long): String {
    val today = dayOf(System.currentTimeMillis())
    return when {
        day == today -> stringResource(R.string.today)
        day == dayOf(today - 1) -> stringResource(R.string.yesterday)
        else -> dateName(day)
    }
}

/** A date such as "3 Dey" or "24 December": the Solar Hijri calendar in Persian. */
@Composable
fun dateName(millis: Long): String {
    val locale = currentLocale()
    if (locale.language != "fa") return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "dMMMM"), locale).format(Date(millis))
    val calendar = android.icu.util.ULocale("fa_IR@calendar=persian")
    return android.icu.text.SimpleDateFormat("d MMMM", calendar).format(Date(millis))
}
