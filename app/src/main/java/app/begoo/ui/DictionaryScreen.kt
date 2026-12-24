package app.begoo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.begoo.R
import app.begoo.data.Dictionary
import app.begoo.data.Shortcut

/** An open dialog; [Shortcuts.old] is null for a new shortcut. */
private sealed interface Editing {
    data object Word : Editing
    data class Shortcuts(val old: Shortcut?) : Editing
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DictionaryScreen(dictionary: Dictionary) {
    val entries by dictionary.entries.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Editing?>(null) }

    Page(stringResource(R.string.tab_dictionary)) {
        Segments(listOf(0 to stringResource(R.string.dict_words), 1 to stringResource(R.string.dict_shortcuts)), tab) { tab = it }
        Text(
            stringResource(if (tab == 0) R.string.dict_words_body else R.string.dict_shortcuts_body),
            Modifier.padding(horizontal = 6.dp, vertical = 14.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            { editing = if (tab == 0) Editing.Word else Editing.Shortcuts(null) },
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(bottom = 4.dp), shape = MaterialTheme.shapes.medium,
        ) {
            Glyph(R.drawable.ic_plus, tint = MaterialTheme.colorScheme.onPrimary, size = 20.dp)
            Text(stringResource(if (tab == 0) R.string.dict_add_word else R.string.dict_add_shortcut), Modifier.padding(start = 8.dp))
        }
        if (tab == 0) {
            FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                for (word in entries.words) WordChip(word) { dictionary.removeWord(word) }
            }
        } else {
            Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
                for (shortcut in entries.shortcuts) ShortcutCard(shortcut, { editing = Editing.Shortcuts(shortcut) }) { dictionary.removeShortcut(shortcut) }
            }
        }
    }

    when (val open = editing) {
        null -> Unit
        Editing.Word -> EditDialog(
            R.string.dict_add_word, listOf(Input(R.string.dict_word)), { editing = null },
        ) { (word) -> dictionary.addWord(word) }
        is Editing.Shortcuts -> EditDialog(
            if (open.old == null) R.string.dict_add_shortcut else R.string.edit,
            listOf(
                Input(R.string.dict_spoken, open.old?.spoken.orEmpty(), R.string.dict_spoken_example),
                Input(R.string.dict_written, open.old?.written.orEmpty(), R.string.dict_written_example, lines = 3),
            ),
            { editing = null },
        ) { (spoken, written) -> dictionary.putShortcut(open.old, Shortcut(spoken, written)) }
    }
}

@Composable
private fun WordChip(word: String, onRemove: () -> Unit) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(word, style = MaterialTheme.typography.titleMedium)
            IconButton(onRemove, Modifier.size(44.dp)) { Glyph(R.drawable.ic_close, size = 16.dp, description = stringResource(R.string.delete)) }
        }
    }
}

@Composable
private fun ShortcutCard(shortcut: Shortcut, onEdit: () -> Unit, onRemove: () -> Unit) {
    Card(Modifier.fillMaxWidth(), onClick = onEdit) {
        Row(Modifier.padding(start = 18.dp, top = 10.dp, bottom = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(shortcut.spoken, style = MaterialTheme.typography.titleMedium)
                Text(
                    shortcut.written, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onRemove) { Glyph(R.drawable.ic_trash, size = 18.dp, description = stringResource(R.string.delete)) }
        }
    }
}

private class Input(val label: Int, val value: String = "", val example: Int? = null, val lines: Int = 1)

@Composable
private fun EditDialog(title: Int, inputs: List<Input>, onClose: () -> Unit, onSave: (List<String>) -> Unit) {
    val values = remember { inputs.map { mutableStateOf(it.value) } }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    val complete = values.all { it.value.isNotBlank() }
    val save = {
        if (complete) {
            onSave(values.map { it.value })
            onClose()
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                inputs.forEachIndexed { i, input ->
                    val last = i == inputs.lastIndex
                    OutlinedTextField(
                        values[i].value, { values[i].value = it },
                        Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                        label = { Text(stringResource(input.label)) },
                        placeholder = input.example?.let { { Text(stringResource(it), color = MaterialTheme.colorScheme.outline) } },
                        singleLine = input.lines == 1,
                        maxLines = input.lines,
                        shape = MaterialTheme.shapes.small,
                        textStyle = MaterialTheme.typography.bodyLarge,
                        keyboardOptions = KeyboardOptions(imeAction = if (input.lines > 1) ImeAction.Default else if (last) ImeAction.Done else ImeAction.Next),
                        keyboardActions = KeyboardActions(onDone = { save() }),
                    )
                }
            }
        },
        confirmButton = { TextButton(save, enabled = complete) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
