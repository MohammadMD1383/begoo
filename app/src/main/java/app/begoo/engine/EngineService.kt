package app.begoo.engine

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/**
 * Hosts the recognizer. Everything native happens on one thread, which the bridge pins to the
 * phone's fast cores.
 */
open class EngineService : Service() {
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
            task.run()
        }, "begoo-engine")
    }

    // Used on the worker only.
    private var engine = 0L
    private var loaded: Triple<String, String, String>? = null
    private var info: Bundle? = null
    private var session = 0L
    private var sessionId = NO_SESSION
    private var callback: IEngineCallback? = null
    private var heardBytes = 0L

    private val binder = object : IEngine.Stub() {
        override fun load(library: String, model: String, vad: String): Bundle = try {
            worker.submit(Callable { loadHere(library, model, vad) }).get()
        } catch (e: ExecutionException) {
            failure(e.cause ?: e)
        }

        override fun start(id: Int, language: String, beam: Int, lowCpu: Boolean, vocabulary: String, callback: IEngineCallback) {
            worker.execute { startHere(id, language, beam, lowCpu, vocabulary, callback) }
        }

        override fun push(id: Int, pcm: ByteArray) {
            worker.execute {
                if (id != sessionId) return@execute
                guarded(id) {
                    report(id, NativeEngine.nativeSessionPush(session, pcm.toShorts(), pcm.size / 2))
                    heardBytes += pcm.size
                    callback?.onProgress(id, heardBytes)
                }
            }
        }

        override fun finish(id: Int) {
            worker.execute {
                if (id != sessionId) return@execute
                guarded(id) {
                    report(id, NativeEngine.nativeSessionFinish(session))
                    val listener = callback
                    endSession()
                    listener?.onFinished(id)
                }
            }
        }

        override fun cancel(id: Int) {
            worker.execute { if (id == sessionId) endSession() }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        super.onDestroy()
        // A native library cannot be replaced inside a running process, and the model's memory should
        // go back to the phone at once; ending the process does both.
        Process.killProcess(Process.myPid())
    }

    @SuppressLint("UnsafeDynamicallyLoadedCode") // checked against a signed manifest before it gets here
    private fun loadHere(library: String, model: String, vad: String): Bundle {
        val wanted = Triple(library, model, vad)
        info?.let { if (loaded == wanted) return it }
        val started = SystemClock.elapsedRealtime()
        if (library.isEmpty()) System.loadLibrary(LIBRARY) else System.load(library)
        val abi = NativeEngine.nativeBridgeAbi()
        check(abi == NativeEngine.BRIDGE_ABI) { "engine interface $abi, expected ${NativeEngine.BRIDGE_ABI}" }

        endSession()
        if (engine != 0L) NativeEngine.nativeFree(engine)
        engine = 0L
        loaded = null
        info = null
        engine = open(model).use { m ->
            open(vad).use { v ->
                NativeEngine.nativeLoad(m.fd, m.offset, m.length, v.fd, v.offset, v.length)
            }
        }
        return Bundle().apply {
            putBoolean(KEY_OK, true)
            putLong(KEY_BUILD, NativeEngine.nativeBuild())
            putInt(KEY_VERSION, NativeEngine.nativeLibraryVersion())
            putInt(KEY_THREADS, NativeEngine.nativeThreads(engine))
            putString(KEY_LANGUAGES, NativeEngine.nativeLanguages(engine)?.decodeToString().orEmpty())
            putLong(KEY_LOAD_MS, SystemClock.elapsedRealtime() - started)
        }.also {
            loaded = wanted
            info = it
        }
    }

    private fun startHere(id: Int, language: String, beam: Int, lowCpu: Boolean, vocabulary: String, listener: IEngineCallback) {
        endSession()
        guarded(id, listener) {
            session = NativeEngine.nativeSessionNew(
                engine, language.encodeToByteArray(), beam, lowCpu, vocabulary.encodeToByteArray(),
            )
            sessionId = id
            callback = listener
            heardBytes = 0
        }
    }

    private fun report(id: Int, json: ByteArray?) {
        if (json != null && json.size > EMPTY_JSON) callback?.onEvents(id, json)
    }

    private fun endSession() {
        if (session != 0L) NativeEngine.nativeSessionFree(session)
        session = 0L
        sessionId = NO_SESSION
        callback = null
    }

    private inline fun guarded(id: Int, listener: IEngineCallback? = callback, block: () -> Unit) {
        try {
            block()
        } catch (e: RemoteException) {
            endSession() // the app went away
        } catch (e: IllegalStateException) {
            Log.w(TAG, "dictation failed", e)
            endSession()
            try {
                listener?.onError(id, e.message.orEmpty())
            } catch (_: RemoteException) {
            }
        }
    }

    private fun failure(e: Throwable): Bundle {
        Log.w(TAG, "engine could not load", e)
        return Bundle().apply {
            putBoolean(KEY_OK, false)
            putString(KEY_ERROR, e.message ?: e.javaClass.simpleName)
        }
    }

    /** A readable stretch of a file: a whole downloaded file, or an asset inside the APK. */
    private class Source(val fd: Int, val offset: Long, val length: Long, private val owner: Closeable, private val pfd: Closeable) : Closeable {
        override fun close() {
            pfd.close()
            owner.close()
        }
    }

    private fun open(name: String): Source {
        if (name.startsWith(ASSET)) {
            val asset = assets.openFd(name.removePrefix(ASSET))
            val pfd = asset.parcelFileDescriptor
            return Source(pfd.fd, asset.startOffset, asset.length, asset, pfd)
        }
        val file = File(name)
        val stream = FileInputStream(file)
        val pfd = android.os.ParcelFileDescriptor.dup(stream.fd)
        return Source(pfd.fd, 0, file.length(), stream, pfd)
    }

    companion object {
        const val ASSET = "asset:"
        const val KEY_OK = "ok"
        const val KEY_ERROR = "error"
        const val KEY_BUILD = "build"
        const val KEY_VERSION = "version"
        const val KEY_THREADS = "threads"
        const val KEY_LANGUAGES = "languages"
        const val KEY_LOAD_MS = "loadMs"

        private const val TAG = "BegooEngine"
        private const val LIBRARY = "begoo_engine"
        private const val NO_SESSION = -1
        private const val EMPTY_JSON = 2 // "[]"

        private fun ByteArray.toShorts(): ShortArray =
            ShortArray(size / 2) { ((this[it * 2].toInt() and 0xff) or (this[it * 2 + 1].toInt() shl 8)).toShort() }
    }
}

/** The same service in a throwaway process, for trying an update before it goes live. */
class ProbeEngineService : EngineService()
