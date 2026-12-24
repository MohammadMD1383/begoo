package app.begoo.ui

import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.begoo.AppGraph
import app.begoo.R
import app.begoo.data.ThemeMode
import app.begoo.graph

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { graph.settings.loaded.value == null }
        enableEdgeToEdge()
        setContent {
            val settings by graph.settings.loaded.collectAsStateWithLifecycle()
            val now = settings ?: return@setContent
            val dark = now.theme == ThemeMode.Dark || (now.theme == ThemeMode.System && isSystemInDarkTheme())
            LaunchedEffect(dark) {
                val clear = android.graphics.Color.TRANSPARENT
                val bars = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                enableEdgeToEdge(bars, bars)
            }
            LaunchedEffect(now.appLanguage) { applyAppLanguage(now.appLanguage) }
            BegooTheme(now.theme) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    App(graph, rememberSetup())
                }
            }
        }
    }

    private fun applyAppLanguage(language: String) {
        val wanted = LocaleListCompat.forLanguageTags(language)
        if (AppCompatDelegate.getApplicationLocales() != wanted) AppCompatDelegate.setApplicationLocales(wanted)
    }
}

enum class Tab(val title: Int, val icon: Int) {
    Home(R.string.tab_home, R.drawable.ic_home),
    History(R.string.tab_history, R.drawable.ic_history),
    Dictionary(R.string.tab_dictionary, R.drawable.ic_dictionary),
    Settings(R.string.tab_settings, R.drawable.ic_settings),
}

/** Pages that open on top of the tabs. */
enum class Inner { Note, Updates, HiddenApps, About }

@Composable
fun App(graph: AppGraph, setup: Setup, startTab: Tab = Tab.Home, startInner: Inner? = null) {
    val settings = graph.settings.loaded.collectAsStateWithLifecycle().value ?: return
    if (!settings.onboarded) {
        Onboarding(setup) { graph.settings.update { it.copy(onboarded = true) } }
        return
    }
    var tab by rememberSaveable { mutableStateOf(startTab) }
    var inner by rememberSaveable { mutableStateOf(startInner) }
    BackHandler(inner == null && tab != Tab.Home) { tab = Tab.Home }
    BackHandler(inner != null) { inner = null }

    val towards = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    AnimatedContent(
        inner,
        transitionSpec = {
            val direction = if (targetState != null) towards else -towards
            (slideInHorizontally { it / 6 * direction } + fadeIn()) togetherWith (slideOutHorizontally { -it / 6 * direction } + fadeOut())
        },
        label = "page",
    ) { page ->
        val close = { inner = null }
        when (page) {
            null -> Tabs(graph, setup, tab, { tab = it }, { inner = it })
            Inner.Note -> NoteScreen(graph, setup, close)
            Inner.Updates -> UpdatesScreen(graph, close)
            Inner.HiddenApps -> HiddenAppsScreen(graph, close)
            Inner.About -> AboutScreen(close)
        }
    }
}

@Composable
private fun Tabs(graph: AppGraph, setup: Setup, tab: Tab, onTab: (Tab) -> Unit, open: (Inner) -> Unit) {
    val pages = rememberSaveableStateHolder()
    val updates by graph.updater.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            pages.SaveableStateProvider(tab) {
                when (tab) {
                    Tab.Home -> HomeScreen(graph, setup, open) { onTab(Tab.History) }
                    Tab.History -> HistoryScreen(graph)
                    Tab.Dictionary -> DictionaryScreen(graph.dictionary)
                    Tab.Settings -> SettingsScreen(graph, open)
                }
            }
        }
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
            for (item in Tab.entries) NavigationBarItem(
                selected = item == tab,
                onClick = { onTab(item) },
                icon = {
                    Box {
                        Icon(painterResource(item.icon), null, Modifier.size(22.dp))
                        if (item == Tab.Settings && (updates.hasComponents || updates.app != null)) {
                            Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-3).dp).size(8.dp).background(LocalAccents.current.coral, CircleShape))
                        }
                    }
                },
                label = { Text(stringResource(item.title)) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}
