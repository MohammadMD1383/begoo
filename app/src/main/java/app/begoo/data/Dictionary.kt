package app.begoo.data

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** "When I say [spoken], write [written]". */
data class Shortcut(val spoken: String, val written: String)

data class DictionaryEntries(
    /** Names and terms the recognizer should expect. */
    val words: List<String> = emptyList(),
    val shortcuts: List<Shortcut> = emptyList(),
)

/** The person's own words and shortcuts. */
class Dictionary(context: Context, private val scope: CoroutineScope) {
    private val file = AtomicFile(File(context.applicationContext.filesDir, "dictionary.json"))
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val _entries = MutableStateFlow(read())
    val entries: StateFlow<DictionaryEntries> = _entries

    fun addWord(word: String) = change { d ->
        val clean = word.trim()
        if (clean.isEmpty() || d.words.any { it.equals(clean, ignoreCase = true) }) d else d.copy(words = listOf(clean) + d.words)
    }

    fun removeWord(word: String) = change { it.copy(words = it.words - word) }

    fun putShortcut(old: Shortcut?, new: Shortcut) = change { d ->
        val clean = Shortcut(new.spoken.trim(), new.written.trim())
        if (clean.spoken.isEmpty() || clean.written.isEmpty()) return@change d
        val at = d.shortcuts.indexOf(old)
        val rest = d.shortcuts.filter { it != old && !it.spoken.equals(clean.spoken, ignoreCase = true) }.toMutableList()
        rest.add(if (at < 0) 0 else at.coerceAtMost(rest.size), clean)
        d.copy(shortcuts = rest)
    }

    fun removeShortcut(shortcut: Shortcut) = change { it.copy(shortcuts = it.shortcuts - shortcut) }

    private fun change(edit: (DictionaryEntries) -> DictionaryEntries) {
        _entries.update(edit)
        scope.launch(io) { write(_entries.value) }
    }

    private fun read(): DictionaryEntries = try {
        val json = JSONObject(file.readFully().decodeToString())
        val words = json.optJSONArray("words") ?: JSONArray()
        val shortcuts = json.optJSONArray("shortcuts") ?: JSONArray()
        DictionaryEntries(
            words = List(words.length()) { words.getString(it) },
            shortcuts = List(shortcuts.length()) { shortcuts.getJSONObject(it).run { Shortcut(getString("spoken"), getString("written")) } },
        )
    } catch (_: IOException) {
        DictionaryEntries()
    } catch (_: JSONException) {
        DictionaryEntries()
    }

    private fun write(entries: DictionaryEntries) {
        val json = JSONObject()
            .put("words", JSONArray(entries.words))
            .put("shortcuts", JSONArray(entries.shortcuts.map { JSONObject().put("spoken", it.spoken).put("written", it.written) }))
        val out = file.startWrite()
        try {
            out.write(json.toString().encodeToByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
        }
    }
}
