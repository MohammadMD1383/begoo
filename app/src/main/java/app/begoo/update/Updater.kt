package app.begoo.update

import android.content.Context
import android.util.Log
import app.begoo.BuildConfig
import app.begoo.data.Accuracy
import app.begoo.data.SettingsStore
import app.begoo.dictation.TextPolisher
import app.begoo.engine.ActiveComponents
import app.begoo.engine.Components
import app.begoo.engine.EngineClient
import app.begoo.engine.EngineConnection
import app.begoo.engine.EngineException
import app.begoo.engine.NativeEngine
import app.begoo.engine.ProbeEngineService
import app.begoo.engine.RecognitionListener
import app.begoo.engine.RecognizerEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONException
import java.io.File
import java.io.IOException

enum class UpdatePart { Model, Engine }

sealed interface UpdateStep {
    data object Idle : UpdateStep
    data object Checking : UpdateStep
    data class Downloading(val part: UpdatePart, val progress: Float) : UpdateStep
    data class Testing(val part: UpdatePart) : UpdateStep
}

enum class UpdateProblem { Offline, Failed, Unsuitable }

data class UpdateState(
    val step: UpdateStep = UpdateStep.Idle,
    val model: ModelRelease? = null,
    val engine: EngineRelease? = null,
    val app: AppRelease? = null,
    val problem: UpdateProblem? = null,
    val active: ActiveComponents,
) {
    val hasComponents: Boolean get() = model != null || engine != null
}

/**
 * Looks for a newer model and engine and installs them. A download is only used after it has
 * transcribed a test recording correctly in a separate process.
 */
class Updater(
    private val context: Context,
    private val components: Components,
    private val engine: EngineClient,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
) {
    private val project = ProjectReleases(context, BuildConfig.UPDATE_REPO)
    private val busy = Mutex()
    private val _state = MutableStateFlow(UpdateState(active = components.active()))
    val state: StateFlow<UpdateState> = _state

    /** Check now, and install what is found if [install]. For the buttons in the app. */
    fun launch(install: Boolean, check: Boolean = true) {
        scope.launch {
            if (check) check()
            if (install) installAll()
        }
    }

    /** Returns false if no source could be reached. */
    suspend fun check(): Boolean = busy.withLock {
        _state.update { it.copy(step = UpdateStep.Checking, problem = null) }
        val fromAuthor = ask("Hugging Face") { HuggingFace.latest() }
        val fromProject = ask("project releases") { project.latest() }
        val reached = fromAuthor.isSuccess || (fromProject.isSuccess && fromProject.getOrNull() != null)
        val active = components.active()
        val manifest = fromProject.getOrNull()

        // The author's page decides; the mirror is for when it is out of reach.
        val model = (if (fromAuthor.isSuccess) fromAuthor.getOrNull() else manifest?.model?.takeIf { it.version > active.model.version })?.takeIf {
            isNewer(it, active) && !components.isRejected(it.download.sha256)
        }
        val newEngine = manifest?.engine?.takeIf { release ->
            val download = release.downloads[Components.abi]
            release.build > active.engine.build && release.bridgeAbi == NativeEngine.BRIDGE_ABI &&
                download != null && !components.isRejected(download.sha256)
        }
        _state.update {
            UpdateState(
                model = model,
                engine = newEngine,
                app = manifest?.app?.takeIf { app -> app.versionCode > BuildConfig.VERSION_CODE },
                problem = if (reached) null else UpdateProblem.Offline,
                active = active,
            )
        }
        if (reached) settings.apply { it.copy(lastUpdateCheck = System.currentTimeMillis()) }
        reached
    }

    /** Installs what the last check found: the engine first, since a new model may need it. */
    suspend fun installAll() = busy.withLock {
        val found = _state.value
        val before = components.active()
        val problems = listOfNotNull(
            found.engine?.let { install(UpdatePart.Engine) { installEngine(it) } },
            found.model?.let { install(UpdatePart.Model) { installModel(it) } },
        )
        val after = components.active()
        if (after != before) {
            engine.reload()
            components.clean()
        }
        _state.update { it.copy(step = UpdateStep.Idle, problem = problems.firstOrNull(), active = after) }
    }

    /** Null if it worked. */
    private suspend fun install(part: UpdatePart, block: suspend () -> Unit): UpdateProblem? = try {
        block()
        _state.update { if (part == UpdatePart.Model) it.copy(model = null) else it.copy(engine = null) }
        null
    } catch (e: Unsuitable) {
        Log.w(TAG, "$part update did not pass the test", e)
        _state.update { if (part == UpdatePart.Model) it.copy(model = null) else it.copy(engine = null) }
        UpdateProblem.Unsuitable
    } catch (e: IOException) {
        Log.w(TAG, "$part update failed", e)
        UpdateProblem.Failed
    }

    private suspend fun installEngine(release: EngineRelease) {
        val download = release.downloads.getValue(Components.abi)
        val file = fetch(UpdatePart.Engine, download, "libbegoo_engine.so")
        // Android only loads code that nobody can write to any more.
        if (!file.setReadOnly()) throw IOException("cannot protect ${file.name}")
        test(UpdatePart.Engine, download.sha256, library = file.path, model = components.active().model.path)
        components.activateEngine(release.build, download.sha256, file)
    }

    private suspend fun installModel(release: ModelRelease) {
        val file = fetch(UpdatePart.Model, release.download, "model.tzf")
        test(UpdatePart.Model, release.download.sha256, library = components.active().engine.path, model = file.path)
        components.activateModel(release.version, release.download.sha256, file)
    }

    private suspend fun fetch(part: UpdatePart, download: Download, name: String): File {
        _state.update { it.copy(step = UpdateStep.Downloading(part, 0f)) }
        val file = components.fileFor(download.sha256, name)
        val needed = download.size + SPARE_BYTES
        if (context.filesDir.usableSpace < needed) throw IOException("not enough free space")
        Http.download(download.url, file, download.size, download.sha256) { progress ->
            _state.update { it.copy(step = UpdateStep.Downloading(part, progress)) }
        }
        return file
    }

    private class Unsuitable(message: String, cause: Throwable? = null) : IOException(message, cause)

    private suspend fun test(part: UpdatePart, sha256: String, library: String, model: String) {
        _state.update { it.copy(step = UpdateStep.Testing(part)) }
        try {
            val heard = withTimeout(TEST_TIMEOUT) { transcribeSample(library, model) }
            val score = similarity(heard, SAMPLE_TEXT)
            if (score < TEST_PASS) throw Unsuitable("heard \"$heard\" (${(score * 100).toInt()}%)")
        } catch (e: EngineException) {
            components.reject(sha256)
            throw Unsuitable("could not run", e)
        } catch (e: TimeoutCancellationException) {
            components.reject(sha256)
            throw Unsuitable("took too long", e)
        } catch (e: Unsuitable) {
            components.reject(sha256)
            throw e
        }
    }

    private suspend fun transcribeSample(library: String, model: String): String {
        val connection = EngineConnection.open(context, ProbeEngineService::class.java)
        try {
            val info = connection.load(library, model, components.vad)
            if (SAMPLE_LANGUAGE !in info.languages) throw Unsuitable("languages: ${info.languages}")
            val done = CompletableDeferred<String>()
            val text = StringBuilder()
            val recognition = connection.start(SAMPLE_LANGUAGE, Accuracy.Best.beam, false, "", object : RecognitionListener {
                override fun onEvents(events: List<RecognizerEvent>) {
                    for (e in events) if (e is RecognizerEvent.Commit) text.append(e.text).append(' ')
                }

                override fun onFinished() {
                    done.complete(text.toString())
                }

                override fun onError(error: EngineException) {
                    done.completeExceptionally(error)
                }
            })
            val pcm = context.assets.open("selftest/fa.wav").use { it.readBytes() }.drop(WAV_HEADER).toByteArray()
            pcm.asList().chunked(PUSH_BYTES).forEach { recognition.push(it.toByteArray()) }
            recognition.finish()
            return done.await()
        } finally {
            connection.close()
        }
    }

    private inline fun <T> ask(source: String, block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: IOException) {
        Log.i(TAG, "$source: ${e.message}")
        Result.failure(e)
    } catch (e: JSONException) {
        Log.w(TAG, "$source: unexpected answer", e)
        Result.failure(e)
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "$source: unexpected answer", e)
        Result.failure(e)
    }

    companion object {
        private const val TAG = "BegooUpdater"
        private const val SPARE_BYTES = 50L shl 20
        private const val TEST_TIMEOUT = 90_000L
        private const val TEST_PASS = 0.7f
        private const val WAV_HEADER = 44
        private const val PUSH_BYTES = 6400
        private const val SAMPLE_LANGUAGE = "fa"
        private const val SAMPLE_TEXT = "سلام، امروز هوا خیلی خوب است."

        fun isNewer(release: ModelRelease, active: ActiveComponents): Boolean =
            release.version > active.model.version ||
                // The author replaced the file of the version in use.
                (release.version == active.model.version && release.download.sha256 != active.model.sha256)

        /** The share of [expected]'s words found in [heard], in order. */
        fun similarity(heard: String, expected: String): Float {
            val plain = TextPolisher(voiceCommands = false, autoPunctuation = false)
            val a = plain.polish(expected).split(' ')
            val b = plain.polish(heard).split(' ')
            val best = Array(a.size + 1) { IntArray(b.size + 1) }
            for (i in a.indices) for (j in b.indices) {
                best[i + 1][j + 1] = if (a[i] == b[j]) best[i][j] + 1 else maxOf(best[i][j + 1], best[i + 1][j])
            }
            return best[a.size][b.size].toFloat() / a.size
        }
    }
}
