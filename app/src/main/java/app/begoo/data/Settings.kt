package app.begoo.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException

enum class ThemeMode { System, Light, Dark }
enum class BubbleVisibility { TextFields, Always }
enum class Digits { AsHeard, Persian, Latin }

/** How much work goes into each re-decode: the search width, and whether to spare the processor. */
enum class Accuracy(val beam: Int, val lowCpu: Boolean) {
    Best(4, false),
    Saver(2, true),
}

data class Settings(
    val onboarded: Boolean = false,
    val theme: ThemeMode = ThemeMode.System,
    /** Language of the app itself: "" follows the phone. */
    val appLanguage: String = "",

    val language: String = "fa",
    val accuracy: Accuracy = Accuracy.Best,
    val voiceCommands: Boolean = true,
    val spokenPunctuation: Boolean = false,
    val autoPunctuation: Boolean = true,
    val digits: Digits = Digits.AsHeard,
    val autoStopSeconds: Int = 10,

    val bubbleEnabled: Boolean = true,
    val bubbleVisibility: BubbleVisibility = BubbleVisibility.TextFields,
    val bubbleScale: Float = 1f,
    val bubbleOpacity: Float = 0.9f,
    val bubbleOnRight: Boolean = true,
    val bubbleHeight: Float = 0.55f,
    val hiddenApps: Set<String> = emptySet(),

    val typeLive: Boolean = true,
    val haptics: Boolean = true,
    val pauseMedia: Boolean = true,
    val keepHistory: Boolean = true,

    val autoCheckUpdates: Boolean = true,
    val updateIntervalDays: Int = 7,
    val autoInstallUpdates: Boolean = true,
    val updateOnWifiOnly: Boolean = true,
    val lastUpdateCheck: Long = 0,

    val totalWords: Int = 0,
    val totalSpeechMillis: Long = 0,
)

private val Context.store: DataStore<Preferences> by preferencesDataStore("settings")

class SettingsStore(context: Context, private val scope: CoroutineScope) {
    private val store = context.applicationContext.store

    private val flow: Flow<Settings> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it.toSettings() }

    /** Null until the settings are read from storage. */
    val loaded: StateFlow<Settings?> = flow.stateIn(scope, SharingStarted.Eagerly, null)

    /** What is known right now; the defaults for the first moments of the process. */
    val now: Settings get() = loaded.value ?: Settings()

    suspend fun current(): Settings = flow.first()

    fun update(change: (Settings) -> Settings) {
        scope.launch { apply(change) }
    }

    suspend fun apply(change: (Settings) -> Settings) {
        store.edit { prefs -> prefs.write(change(prefs.toSettings())) }
    }

    private object Keys {
        val onboarded = booleanPreferencesKey("onboarded")
        val theme = stringPreferencesKey("theme")
        val appLanguage = stringPreferencesKey("app_language")
        val language = stringPreferencesKey("language")
        val accuracy = stringPreferencesKey("accuracy")
        val voiceCommands = booleanPreferencesKey("voice_commands")
        val spokenPunctuation = booleanPreferencesKey("spoken_punctuation")
        val autoPunctuation = booleanPreferencesKey("auto_punctuation")
        val digits = stringPreferencesKey("digits")
        val autoStop = intPreferencesKey("auto_stop_seconds")
        val bubbleEnabled = booleanPreferencesKey("bubble_enabled")
        val bubbleVisibility = stringPreferencesKey("bubble_visibility")
        val bubbleScale = floatPreferencesKey("bubble_scale")
        val bubbleOpacity = floatPreferencesKey("bubble_opacity")
        val bubbleOnRight = booleanPreferencesKey("bubble_on_right")
        val bubbleHeight = floatPreferencesKey("bubble_height")
        val hiddenApps = stringSetPreferencesKey("hidden_apps")
        val typeLive = booleanPreferencesKey("type_live")
        val haptics = booleanPreferencesKey("haptics")
        val pauseMedia = booleanPreferencesKey("pause_media")
        val keepHistory = booleanPreferencesKey("keep_history")
        val autoCheck = booleanPreferencesKey("auto_check_updates")
        val updateInterval = intPreferencesKey("update_interval_days")
        val autoInstall = booleanPreferencesKey("auto_install_updates")
        val wifiOnly = booleanPreferencesKey("update_wifi_only")
        val lastCheck = longPreferencesKey("last_update_check")
        val totalWords = intPreferencesKey("total_words")
        val totalSpeech = longPreferencesKey("total_speech_millis")
    }

    private inline fun <reified E : Enum<E>> Preferences.enum(key: Preferences.Key<String>, default: E): E =
        enumValues<E>().find { it.name == this[key] } ?: default

    private fun Preferences.toSettings(): Settings {
        val d = Settings()
        return Settings(
            onboarded = this[Keys.onboarded] ?: d.onboarded,
            theme = enum(Keys.theme, d.theme),
            appLanguage = this[Keys.appLanguage] ?: d.appLanguage,
            language = this[Keys.language] ?: d.language,
            accuracy = enum(Keys.accuracy, d.accuracy),
            voiceCommands = this[Keys.voiceCommands] ?: d.voiceCommands,
            spokenPunctuation = this[Keys.spokenPunctuation] ?: d.spokenPunctuation,
            autoPunctuation = this[Keys.autoPunctuation] ?: d.autoPunctuation,
            digits = enum(Keys.digits, d.digits),
            autoStopSeconds = this[Keys.autoStop] ?: d.autoStopSeconds,
            bubbleEnabled = this[Keys.bubbleEnabled] ?: d.bubbleEnabled,
            bubbleVisibility = enum(Keys.bubbleVisibility, d.bubbleVisibility),
            bubbleScale = this[Keys.bubbleScale] ?: d.bubbleScale,
            bubbleOpacity = this[Keys.bubbleOpacity] ?: d.bubbleOpacity,
            bubbleOnRight = this[Keys.bubbleOnRight] ?: d.bubbleOnRight,
            bubbleHeight = this[Keys.bubbleHeight] ?: d.bubbleHeight,
            hiddenApps = this[Keys.hiddenApps] ?: d.hiddenApps,
            typeLive = this[Keys.typeLive] ?: d.typeLive,
            haptics = this[Keys.haptics] ?: d.haptics,
            pauseMedia = this[Keys.pauseMedia] ?: d.pauseMedia,
            keepHistory = this[Keys.keepHistory] ?: d.keepHistory,
            autoCheckUpdates = this[Keys.autoCheck] ?: d.autoCheckUpdates,
            updateIntervalDays = this[Keys.updateInterval] ?: d.updateIntervalDays,
            autoInstallUpdates = this[Keys.autoInstall] ?: d.autoInstallUpdates,
            updateOnWifiOnly = this[Keys.wifiOnly] ?: d.updateOnWifiOnly,
            lastUpdateCheck = this[Keys.lastCheck] ?: d.lastUpdateCheck,
            totalWords = this[Keys.totalWords] ?: d.totalWords,
            totalSpeechMillis = this[Keys.totalSpeech] ?: d.totalSpeechMillis,
        )
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.write(s: Settings) {
        this[Keys.onboarded] = s.onboarded
        this[Keys.theme] = s.theme.name
        this[Keys.appLanguage] = s.appLanguage
        this[Keys.language] = s.language
        this[Keys.accuracy] = s.accuracy.name
        this[Keys.voiceCommands] = s.voiceCommands
        this[Keys.spokenPunctuation] = s.spokenPunctuation
        this[Keys.autoPunctuation] = s.autoPunctuation
        this[Keys.digits] = s.digits.name
        this[Keys.autoStop] = s.autoStopSeconds
        this[Keys.bubbleEnabled] = s.bubbleEnabled
        this[Keys.bubbleVisibility] = s.bubbleVisibility.name
        this[Keys.bubbleScale] = s.bubbleScale
        this[Keys.bubbleOpacity] = s.bubbleOpacity
        this[Keys.bubbleOnRight] = s.bubbleOnRight
        this[Keys.bubbleHeight] = s.bubbleHeight
        this[Keys.hiddenApps] = s.hiddenApps
        this[Keys.typeLive] = s.typeLive
        this[Keys.haptics] = s.haptics
        this[Keys.pauseMedia] = s.pauseMedia
        this[Keys.keepHistory] = s.keepHistory
        this[Keys.autoCheck] = s.autoCheckUpdates
        this[Keys.updateInterval] = s.updateIntervalDays
        this[Keys.autoInstall] = s.autoInstallUpdates
        this[Keys.wifiOnly] = s.updateOnWifiOnly
        this[Keys.lastCheck] = s.lastUpdateCheck
        this[Keys.totalWords] = s.totalWords
        this[Keys.totalSpeech] = s.totalSpeechMillis
    }
}
