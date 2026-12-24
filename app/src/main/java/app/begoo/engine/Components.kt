package app.begoo.engine

import android.content.Context
import android.os.Build
import app.begoo.BuildConfig
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** A version such as "1.6", ordered part by part. */
data class Version(val parts: List<Int>) : Comparable<Version> {
    override fun compareTo(other: Version): Int {
        for (i in 0 until maxOf(parts.size, other.parts.size)) {
            val d = parts.getOrElse(i) { 0 }.compareTo(other.parts.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    override fun toString() = parts.joinToString(".")

    companion object {
        fun parse(text: String): Version? =
            text.split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.isNotEmpty() }?.let(::Version)
    }
}

data class ModelComponent(val version: Version, val sha256: String, val path: String, val builtIn: Boolean)

data class EngineComponent(val build: Long, val path: String, val builtIn: Boolean) {
    /** Builds are numbered by the date of the engine's source: 2026122301 is the first of 2026-12-23. */
    val label: String
        get() = build.toString().let { if (it.length == 10) "${it.take(4)}.${it.substring(4, 6)}.${it.substring(6, 8)}" else it }
}

data class ActiveComponents(val engine: EngineComponent, val model: ModelComponent)

/**
 * Which engine and model are in use. The ones inside the APK are always there to fall back on; a
 * downloaded one replaces them while it is newer and works.
 */
class Components(context: Context) {
    private val root = File(context.filesDir, "components")
    private val index = File(root, "index.json")

    val vad: String get() = EngineService.ASSET + "model/silero_vad.onnx"

    @Synchronized
    fun active(): ActiveComponents {
        val state = read()
        return ActiveComponents(
            engine = state.optJSONObject(ENGINE)?.toEngine()?.takeIf { it.build > builtInEngine.build } ?: builtInEngine,
            model = state.optJSONObject(MODEL)?.toModel()
                ?.takeIf { it.version > builtInModel.version || (it.version == builtInModel.version && it.sha256 != builtInModel.sha256) }
                ?: builtInModel,
        )
    }

    /** Where a download with this checksum goes. */
    fun fileFor(sha256: String, name: String): File = File(File(root, sha256.take(16)), name)

    @Synchronized
    fun activateModel(version: Version, sha256: String, file: File) = change {
        put(MODEL, JSONObject().put("version", version.toString()).put("sha256", sha256).put("path", file.relativeTo(root).path))
    }

    @Synchronized
    fun activateEngine(build: Long, sha256: String, file: File) = change {
        put(ENGINE, JSONObject().put("build", build).put("sha256", sha256).put("path", file.relativeTo(root).path))
    }

    /** Takes a downloaded engine or model that failed out of use, and remembers not to offer it again. */
    @Synchronized
    fun reject(sha256: String) = change {
        put(REJECTED, (optJSONObject(REJECTED) ?: JSONObject()).put(sha256, active().engine.build))
        for (key in listOf(ENGINE, MODEL)) if (optJSONObject(key)?.optString("sha256") == sha256) remove(key)
    }

    /** True if this file failed before with the engine in use now; a newer engine gives it another chance. */
    @Synchronized
    fun isRejected(sha256: String): Boolean {
        val rejected = read().optJSONObject(REJECTED) ?: return false
        return rejected.has(sha256) && rejected.optLong(sha256) >= active().engine.build
    }

    /** Back to what the APK carries. Returns false if that is what was in use anyway. */
    @Synchronized
    fun rejectDownloaded(): Boolean {
        val state = read()
        val hashes = listOf(ENGINE, MODEL).mapNotNull { state.optJSONObject(it)?.optString("sha256") }
        val now = active()
        if (now.engine.builtIn && now.model.builtIn) return false
        hashes.forEach(::reject)
        return true
    }

    /** Deletes downloads that are no longer in use. */
    @Synchronized
    fun clean() {
        val state = read()
        val used = listOf(ENGINE, MODEL).mapNotNull { state.optJSONObject(it)?.optString("path")?.substringBefore('/') }
        root.listFiles()?.filter { it.isDirectory && it.name !in used }?.forEach { it.deleteRecursively() }
    }

    private fun JSONObject.toEngine(): EngineComponent? {
        val file = File(root, optString("path"))
        return if (file.isFile) EngineComponent(optLong("build"), file.path, builtIn = false) else null
    }

    private fun JSONObject.toModel(): ModelComponent? {
        val file = File(root, optString("path"))
        val version = Version.parse(optString("version")) ?: return null
        return if (file.isFile) ModelComponent(version, optString("sha256"), file.path, builtIn = false) else null
    }

    private fun read(): JSONObject = try {
        if (index.isFile) JSONObject(index.readText()) else JSONObject()
    } catch (_: JSONException) {
        JSONObject()
    } catch (_: IOException) {
        JSONObject()
    }

    private inline fun change(edit: JSONObject.() -> Unit) {
        val state = read().apply(edit)
        root.mkdirs()
        val next = File(root, "index.json.new")
        next.writeText(state.toString())
        if (!next.renameTo(index)) throw IOException("cannot save ${index.path}")
    }

    companion object {
        private const val ENGINE = "engine"
        private const val MODEL = "model"
        private const val REJECTED = "rejected"

        val builtInModel = ModelComponent(
            Version.parse(BuildConfig.MODEL_VERSION)!!, BuildConfig.MODEL_SHA256,
            EngineService.ASSET + BuildConfig.MODEL_ASSET, builtIn = true,
        )
        val builtInEngine = EngineComponent(BuildConfig.ENGINE_BUILD, "", builtIn = true)

        /** The processor type this process runs as. */
        val abi: String
            get() {
                val wide = android.os.Process.is64Bit()
                return (if (wide) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS).first()
            }
    }
}
