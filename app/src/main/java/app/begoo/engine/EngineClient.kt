package app.begoo.engine

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.DeadObjectException
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class EngineException(message: String, cause: Throwable? = null) : IOException(message, cause)

data class EngineInfo(
    val build: Long,
    val libraryVersion: Int,
    val threads: Int,
    val languages: List<String>,
    val loadMillis: Long,
)

interface RecognitionListener {
    /** On a binder thread. */
    fun onEvents(events: List<RecognizerEvent>)

    /** [bytes] of audio have been worked through, and their events reported. */
    fun onProgress(bytes: Long) {}
    fun onFinished()
    fun onError(error: EngineException)
}

/** A bound engine process. Losing the process fails the running dictation and closes the connection. */
class EngineConnection private constructor(private val context: Context) : ServiceConnection {
    private val bound = CompletableDeferred<IEngine>()
    private val ids = AtomicInteger()

    @Volatile private var service: IEngine? = null
    @Volatile private var listener: RecognitionListener? = null
    @Volatile var closed = false
        private set

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        val engine = IEngine.Stub.asInterface(binder)
        service = engine
        bound.complete(engine)
    }

    override fun onServiceDisconnected(name: ComponentName?) = lost()
    override fun onBindingDied(name: ComponentName?) = lost()

    private fun lost() {
        val error = EngineException("the engine process ended")
        bound.completeExceptionally(error)
        close()
        listener?.onError(error)
        listener = null
    }

    suspend fun load(library: String, model: String, vad: String): EngineInfo {
        val engine = bound.await()
        val result = withContext(Dispatchers.IO) {
            try {
                engine.load(library, model, vad)
            } catch (e: RemoteException) {
                throw EngineException("the engine crashed while loading", e)
            }
        }
        if (!result.getBoolean(EngineService.KEY_OK)) throw EngineException(result.getString(EngineService.KEY_ERROR).orEmpty())
        return EngineInfo(
            build = result.getLong(EngineService.KEY_BUILD),
            libraryVersion = result.getInt(EngineService.KEY_VERSION),
            threads = result.getInt(EngineService.KEY_THREADS),
            languages = result.getString(EngineService.KEY_LANGUAGES).orEmpty().split(',').filter { it.isNotEmpty() },
            loadMillis = result.getLong(EngineService.KEY_LOAD_MS),
        )
    }

    fun start(language: String, beam: Int, lowCpu: Boolean, vocabulary: String, listener: RecognitionListener): Recognition {
        val id = ids.incrementAndGet()
        this.listener = listener
        val callback = object : IEngineCallback.Stub() {
            override fun onEvents(id: Int, json: ByteArray) = listener.onEvents(RecognizerEvent.parse(json.decodeToString()))

            override fun onProgress(id: Int, bytes: Long) = listener.onProgress(bytes)

            override fun onFinished(id: Int) {
                this@EngineConnection.listener = null
                listener.onFinished()
            }

            override fun onError(id: Int, message: String) {
                this@EngineConnection.listener = null
                listener.onError(EngineException(message))
            }
        }
        call { it.start(id, language, beam, lowCpu, vocabulary, callback) }
        return Recognition(id)
    }

    fun close() {
        if (closed) return
        closed = true
        service = null
        bound.completeExceptionally(EngineException("the engine was stopped"))
        try {
            context.unbindService(this)
        } catch (e: RuntimeException) {
            Log.w("BegooEngineClient", "could not unbind engine", e)
        }
    }

    private inline fun call(block: (IEngine) -> Unit) {
        try {
            block(service ?: throw DeadObjectException())
        } catch (_: RemoteException) {
            // The process is gone; lost() reports it.
        }
    }

    inner class Recognition(private val id: Int) {
        fun push(pcm: ByteArray) = call { it.push(id, pcm) }
        fun finish() = call { it.finish(id) }
        fun cancel() {
            listener = null
            call { it.cancel(id) }
        }
    }

    companion object {
        fun open(context: Context, service: Class<out EngineService>): EngineConnection {
            val connection = EngineConnection(context.applicationContext)
            val flags = Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
            if (!context.applicationContext.bindService(Intent(context, service), connection, flags)) {
                connection.close()
                throw EngineException("the engine service is not available")
            }
            return connection
        }
    }
}

/**
 * The engine the app dictates with: started when it is likely to be needed, stopped after a while
 * without use, and put back to the built-in version if a downloaded one fails.
 */
class EngineClient(
    private val context: Context,
    private val components: Components,
    private val scope: CoroutineScope,
) {
    sealed interface State {
        data object Off : State
        data object Loading : State
        data class Ready(val info: EngineInfo, val components: ActiveComponents) : State
        data class Failed(val message: String) : State
    }

    private val lock = Mutex()
    private var connection: EngineConnection? = null
    private var idle: Job? = null
    private var users = 0

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state

    /** Loads the engine ahead of a dictation, so that the first words are not delayed. */
    fun warmUp() {
        scope.launch {
            try {
                connect()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Focus starts this in the application scope. Never let a failed preload kill the service.
                Log.w(TAG, "warm-up failed", e)
            }
            restIfUnused()
        }
    }

    /** A loaded engine, kept alive until [release]. */
    suspend fun acquire(): EngineConnection {
        lock.withLock { users++ }
        return try {
            connect()
        } catch (e: Exception) { // cancellation too, or the engine would never rest again
            release()
            throw e
        }
    }

    fun release() {
        scope.launch {
            lock.withLock { users = (users - 1).coerceAtLeast(0) }
            restIfUnused()
        }
    }

    /** Lets a newly installed engine or model take over: now, or once the running dictation is over. */
    suspend fun reload() = lock.withLock {
        if (users == 0) disconnect() else reloadWhenIdle = true
    }

    /** Ends an engine that crashed or hangs, so that the next [acquire] starts a new one. */
    suspend fun restart() = lock.withLock { disconnect() }

    /** Gives up on a downloaded engine or model that keeps failing. False if the built-in ones were in use. */
    suspend fun fallBack(): Boolean = lock.withLock { components.rejectDownloaded() }

    private var reloadWhenIdle = false

    /** Loading goes on if the caller is cancelled: whoever is next finds it done. */
    private suspend fun connect(): EngineConnection = scope.async { connectNow() }.await()

    private suspend fun connectNow(): EngineConnection = lock.withLock {
        idle?.cancel()
        connection?.takeIf { !it.closed && _state.value is State.Ready }?.let { return it }
        _state.value = State.Loading
        try {
            loadWithFallback()
        } catch (e: Exception) {
            disconnect()
            if (e is CancellationException) throw e
            _state.value = State.Failed(e.message.orEmpty())
            throw if (e is EngineException) e else EngineException("could not load engine", e)
        }
    }

    private suspend fun loadWithFallback(): EngineConnection =
        try {
            load()
        } catch (first: EngineException) {
            disconnect()
            if (!components.rejectDownloaded()) throw first
            Log.w(TAG, "downloaded engine or model failed; using the built-in ones", first)
            load()
        }

    private suspend fun load(): EngineConnection {
        val opened = EngineConnection.open(context, EngineService::class.java)
        connection = opened
        val active = components.active()
        // Closing the connection ends the process, which also ends a load that hangs.
        val watchdog = scope.launch {
            delay(LOAD_TIMEOUT)
            opened.close()
        }
        val info = try {
            opened.load(active.engine.path, active.model.path, components.vad)
        } finally {
            watchdog.cancel()
        }
        _state.value = State.Ready(info, active)
        return opened
    }

    private fun disconnect() {
        connection?.close()
        connection = null
        reloadWhenIdle = false
        _state.value = State.Off
    }

    private suspend fun restIfUnused() = lock.withLock {
        if (users > 0) return@withLock
        if (reloadWhenIdle) {
            disconnect()
            return@withLock
        }
        idle?.cancel()
        idle = scope.launch {
            delay(IDLE_MILLIS)
            lock.withLock { if (users == 0) disconnect() }
        }
    }

    private companion object {
        const val TAG = "BegooEngineClient"
        const val LOAD_TIMEOUT = 60_000L
        const val IDLE_MILLIS = 5 * 60_000L
    }
}
