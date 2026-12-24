package app.begoo.dictation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import app.begoo.data.Dictionary
import app.begoo.data.History
import app.begoo.data.SettingsStore
import app.begoo.engine.EngineClient
import app.begoo.engine.EngineConnection
import app.begoo.engine.EngineException
import app.begoo.engine.RecognitionListener
import app.begoo.engine.RecognizerEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

enum class Problem { NoMicrophonePermission, MicrophoneBusy, MicrophoneSilent, Engine, NothingHeard }

/** What became of a finished dictation. */
enum class Outcome { Typed, Copied, Kept }

sealed interface DictationState {
    data object Idle : DictationState

    /** [text] is everything heard so far; the part after [settled] characters may still change. */
    data class Listening(val text: String = "", val settled: Int = 0, val engineReady: Boolean = false) : DictationState
    data class Finishing(val text: String) : DictationState
    data class Done(val text: String, val outcome: Outcome) : DictationState
    data class Failed(val problem: Problem) : DictationState
}

val DictationState.isActive: Boolean
    get() = this is DictationState.Listening || this is DictationState.Finishing

/** Where dictated text goes. Called on the main thread. */
interface DictationSink {
    val multiline: Boolean

    /** The app being typed into, for the history. */
    val app: String?

    /** [settled] will not change any more; [live] is that plus the words that are most likely right. */
    fun onText(settled: String, live: String) {}
    suspend fun onFinished(text: String): Outcome
    fun onCancelled() {}
}

/** Runs one dictation at a time: microphone to engine to text to [DictationSink]. */
class Dictation(
    private val context: Context,
    private val scope: CoroutineScope,
    private val engine: EngineClient,
    private val settings: SettingsStore,
    private val history: History,
    private val dictionary: Dictionary,
) {
    private sealed interface Message {
        class Audio(val pcm: ByteArray) : Message
        data object EndOfAudio : Message
        class Events(val attempt: Int, val events: List<RecognizerEvent>) : Message
        class Progress(val attempt: Int, val bytes: Long) : Message
        class Finished(val attempt: Int) : Message
        class EngineError(val attempt: Int, val error: EngineException) : Message
        class AudioError(val error: IOException) : Message
    }

    private val _state = MutableStateFlow<DictationState>(DictationState.Idle)
    val state: StateFlow<DictationState> = _state

    private val _level = MutableStateFlow(0f)

    /** Loudness of the microphone, 0..1. */
    val level: StateFlow<Float> = _level

    private var session: Session? = null

    /** Main thread. False if a dictation is running already. */
    fun start(sink: DictationSink): Boolean {
        if (session != null) return false
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            _state.value = DictationState.Failed(Problem.NoMicrophonePermission)
            return false
        }
        session = Session(sink).also { it.start() }
        return true
    }

    /** Stops listening and finishes the text. */
    fun stop() {
        session?.stop()
    }

    /** Stops listening and throws the text away. */
    fun cancel() {
        session?.cancel()
    }

    /** Clears a [DictationState.Done] or [DictationState.Failed] that has been shown. */
    fun acknowledge() {
        if (session == null) _state.value = DictationState.Idle
    }

    private inner class Session(private val sink: DictationSink) : AudioCapture.Listener {
        private val options = settings.now
        private val inbox = Channel<Message>(Channel.UNLIMITED)
        private val capture = AudioCapture(context, this)
        private val focus = if (options.pauseMedia) MediaPause(context) else null
        private val entries = dictionary.entries.value
        private val polisher = TextPolisher(
            voiceCommands = options.voiceCommands,
            spokenPunctuation = options.spokenPunctuation,
            autoPunctuation = options.autoPunctuation,
            digits = options.digits,
            multiline = sink.multiline,
            shortcuts = entries.shortcuts,
        )

        /** Everything recorded, to start over with if the engine process dies. */
        private val recorded = ArrayList<ByteArray>()
        private var recordedBytes = 0L
        private var audibleAudio = false

        /** How far the engine is; on a slow phone, or while the model loads, that is behind the microphone. */
        private var heardBytes = 0L
        private var lastChangeAt = 0L

        private var committed = ""
        private var partial = ""
        private var attempt = 0
        private var stopping = false
        private var audioEnded = false
        private var connection: EngineConnection? = null
        private var recognition: EngineConnection.Recognition? = null
        private var job: Job? = null
        private var watchdog: Job? = null

        fun start() {
            _state.value = DictationState.Listening()
            focus?.begin()
            capture.start()
            job = scope.launch(Dispatchers.Main.immediate) {
                var end: DictationState = DictationState.Idle
                try {
                    end = run()
                } finally {
                    withContext(NonCancellable) { close() }
                    _state.value = end
                }
            }
        }

        fun stop() {
            if (stopping) return
            stopping = true
            _state.value = DictationState.Finishing(fullText())
            scope.launch(Dispatchers.IO) {
                capture.stop()
                inbox.send(Message.EndOfAudio)
            }
        }

        fun cancel() {
            job?.cancel()
            sink.onCancelled()
        }

        override fun onAudio(pcm: ByteArray, level: Float) {
            _level.value = level
            inbox.trySend(Message.Audio(pcm))
        }

        override fun onAudioError(error: IOException) {
            inbox.trySend(Message.AudioError(error))
        }

        private suspend fun run(): DictationState {
            try {
                connect()
            } catch (_: EngineException) {
                return DictationState.Failed(Problem.Engine)
            }
            for (message in inbox) {
                when (message) {
                    is Message.Audio -> onRecorded(message.pcm)

                    is Message.EndOfAudio -> {
                        audioEnded = true
                        askToFinish()
                    }

                    is Message.Events -> if (message.attempt == attempt) onEvents(message.events)

                    is Message.Progress -> if (message.attempt == attempt) onProgress(message.bytes)

                    is Message.Finished -> if (message.attempt == attempt) return complete()

                    is Message.EngineError -> if (message.attempt == attempt && !startOver()) {
                        // What was heard before the engine gave up is still worth keeping.
                        return if (fullText().isEmpty()) DictationState.Failed(Problem.Engine) else complete()
                    }

                    is Message.AudioError -> return if (fullText().isEmpty()) DictationState.Failed(Problem.MicrophoneBusy) else complete()
                }
            }
            return DictationState.Idle
        }

        private suspend fun connect() {
            val opened = engine.acquire()
            connection = opened
            val current = attempt
            recognition = opened.start(
                options.language, options.accuracy.beam, options.accuracy.lowCpu, entries.words.joinToString("\n"),
                object : RecognitionListener {
                    override fun onEvents(events: List<RecognizerEvent>) {
                        inbox.trySend(Message.Events(current, events))
                    }

                    override fun onProgress(bytes: Long) {
                        inbox.trySend(Message.Progress(current, bytes))
                    }

                    override fun onFinished() {
                        inbox.trySend(Message.Finished(current))
                    }

                    override fun onError(error: EngineException) {
                        inbox.trySend(Message.EngineError(current, error))
                    }
                },
            )
            show()
        }

        /** The same audio again with a new engine process, then with the built-in engine. False after that. */
        private suspend fun startOver(): Boolean {
            if (recordedBytes > REPLAY_LIMIT || attempt > 1 || (attempt == 1 && !engine.fallBack())) return false
            attempt++
            engine.restart()
            if (connection != null) engine.release()
            connection = null
            recognition = null
            heardBytes = 0
            lastChangeAt = 0
            committed = ""
            partial = ""
            return try {
                connect()
                recorded.forEach { recognition?.push(it) }
                if (audioEnded) askToFinish()
                true
            } catch (_: EngineException) {
                false
            }
        }

        private fun onRecorded(pcm: ByteArray) {
            recordedBytes += pcm.size
            if (recordedBytes <= REPLAY_LIMIT) recorded.add(pcm) else recorded.clear()
            if (!audibleAudio) audibleAudio = pcm.any { it.toInt() != 0 }
            recognition?.push(pcm)
        }

        private fun onProgress(bytes: Long) {
            heardBytes = bytes
            if (audioEnded) return expectAnswer()
            val quiet = AudioCapture.millis(heardBytes) - lastChangeAt
            if (options.autoStopSeconds > 0 && quiet > options.autoStopSeconds * 1000L) stop()
        }

        private fun askToFinish() {
            recognition?.finish()
            expectAnswer()
        }

        /** Gives up on an engine that shows no sign of life for a while. */
        private fun expectAnswer() {
            watchdog?.cancel()
            val current = attempt
            watchdog = scope.launch {
                delay(ANSWER_TIMEOUT)
                inbox.send(Message.EngineError(current, EngineException("no answer")))
            }
        }

        private fun onEvents(events: List<RecognizerEvent>) {
            val before = committed.length + partial.length
            for (event in events) when (event) {
                is RecognizerEvent.Commit -> {
                    committed = join(committed, event.text)
                    partial = ""
                }
                is RecognizerEvent.Replace -> committed = event.text
                is RecognizerEvent.Partial -> partial = event.text
            }
            if (committed.length + partial.length != before) lastChangeAt = AudioCapture.millis(heardBytes)
            show()
        }

        private fun show() {
            val settled = polisher.polish(committed)
            val text = fullText()
            if (!stopping) {
                _state.value = DictationState.Listening(text, settled.length.coerceAtMost(text.length), engineReady = recognition != null)
            }
            // The newest word is often a guess at half a word, so it is not typed yet.
            sink.onText(settled, polisher.polish(join(committed, partial.substringBeforeLast(' ', ""))))
        }

        private fun fullText() = polisher.polish(join(committed, partial))

        private suspend fun complete(): DictationState {
            stopping = true
            val text = fullText()
            if (text.isBlank()) {
                sink.onCancelled()
                return DictationState.Failed(if (audibleAudio) Problem.NothingHeard else Problem.MicrophoneSilent)
            }
            _state.value = DictationState.Finishing(text)
            val outcome = sink.onFinished(text)
            val millis = AudioCapture.millis(recordedBytes)
            if (options.keepHistory) history.add(text, options.language, sink.app, millis)
            settings.update { it.copy(totalWords = it.totalWords + countWords(text), totalSpeechMillis = it.totalSpeechMillis + millis) }
            return DictationState.Done(text, outcome)
        }

        private suspend fun close() {
            withContext(Dispatchers.IO) { capture.stop() }
            watchdog?.cancel()
            recognition?.cancel()
            if (connection != null) engine.release()
            focus?.end()
            _level.value = 0f
            session = null
        }

        private fun join(a: String, b: String) = if (a.isEmpty()) b else if (b.isEmpty()) a else if (b.startsWith("\n")) a + b else "$a $b"
    }

    /** Asks music and videos to pause while someone is speaking. */
    private class MediaPause(context: Context) {
        private val audio = context.getSystemService(AudioManager::class.java)
        private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .build()

        fun begin() {
            audio.requestAudioFocus(request)
        }

        fun end() {
            audio.abandonAudioFocusRequest(request)
        }
    }

    private companion object {
        const val REPLAY_LIMIT = 10L * 60 * AudioCapture.RATE * 2
        const val ANSWER_TIMEOUT = 45_000L
    }
}
