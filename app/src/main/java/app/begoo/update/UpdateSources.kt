package app.begoo.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import app.begoo.engine.Version
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateFactory

data class Download(val url: String, val size: Long, val sha256: String) {
    init {
        require(url.startsWith("https://")) { "not an https address" }
        require(size > 0) { "no size" }
        require(sha256.length == 64 && sha256.all { it in '0'..'9' || it in 'a'..'f' }) { "bad checksum" }
    }
}

data class ModelRelease(val version: Version, val download: Download)
data class EngineRelease(val build: Long, val bridgeAbi: Int, val downloads: Map<String, Download>)
data class AppRelease(val versionCode: Int, val versionName: String, val url: String)

/** New versions of the model, straight from its author's page on Hugging Face. */
internal object HuggingFace {
    private const val SITE = "https://huggingface.co"
    private const val AUTHOR = "Reza2kn"

    /** Only the plain releases, "Shenava-Rizeh-v1.6", not the exports for other engines next to them. */
    private val RELEASE = Regex("""Reza2kn/Shenava-Rizeh-v(\d+(?:\.\d+)*)""")

    suspend fun latest(): ModelRelease? {
        val (id, version) = newest(Http.text("$SITE/api/models?author=$AUTHOR&search=Shenava-Rizeh&limit=100")) ?: return null
        val file = modelFile(Http.text("$SITE/api/models/$id/tree/main")) ?: return null
        return ModelRelease(version, Download("$SITE/$id/resolve/main/${file.path}", file.size, file.sha256))
    }

    fun newest(models: String): Pair<String, Version>? {
        val list = JSONArray(models)
        return (0 until list.length()).mapNotNull { i ->
            val id = list.getJSONObject(i).optString("id")
            val version = RELEASE.matchEntire(id)?.groupValues?.get(1)?.let(Version::parse)
            version?.let { id to it }
        }.maxByOrNull { it.second }
    }

    class ModelFile(val path: String, val size: Long, val sha256: String)

    /** The .tzf file at the top of the repository; its Git LFS id is its SHA-256. */
    fun modelFile(tree: String): ModelFile? {
        val list = JSONArray(tree)
        return (0 until list.length()).map { list.getJSONObject(it) }
            .filter { it.optString("path").matches(Regex("[A-Za-z0-9._-]+\\.tzf")) && it.has("lfs") }
            .minByOrNull { it.getString("path").length }
            ?.let { ModelFile(it.getString("path"), it.getJSONObject("lfs").getLong("size"), it.getJSONObject("lfs").getString("oid")) }
    }
}

/**
 * The project's own releases: engines built from tinyasr by its workflow, a mirror of the model for
 * networks that cannot reach Hugging Face, and new versions of the app. The list is signed with the
 * key the app itself is signed with, so nobody else can hand the app code to run.
 */
internal class ProjectReleases(private val context: Context, private val repository: String) {
    class Manifest(val engine: EngineRelease?, val model: ModelRelease?, val app: AppRelease?)

    suspend fun latest(): Manifest? {
        if (repository.isEmpty()) return null
        val base = "https://github.com/$repository/releases/download/components"
        val body: ByteArray
        val signature: ByteArray
        try {
            body = Http.bytes("$base/manifest.json")
            signature = Http.bytes("$base/manifest.json.sig")
        } catch (e: Http.Status) {
            if (e.code == 404) return null // nothing published yet
            throw e
        }
        if (!isSigned(body, signature)) throw IOException("the update list is not signed with this app's key")
        return try {
            parse(body.decodeToString(), base)
        } catch (e: JSONException) {
            throw IOException("the update list cannot be read", e)
        }
    }

    private fun isSigned(body: ByteArray, signature: ByteArray): Boolean = appKeys().any { verify(it, body, signature) }

    @Suppress("DEPRECATION", "PackageManagerGetSignatures")
    private fun appKeys(): List<PublicKey> {
        val packages = context.packageManager
        val certificates = if (Build.VERSION.SDK_INT >= 28) {
            packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
        } else {
            packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        val factory = CertificateFactory.getInstance("X.509")
        return certificates.orEmpty().map { factory.generateCertificate(ByteArrayInputStream(it.toByteArray())).publicKey }
    }

    companion object {
        fun verify(key: PublicKey, body: ByteArray, signature: ByteArray): Boolean = try {
            Signature.getInstance(if (key.algorithm == "EC") "SHA256withECDSA" else "SHA256withRSA").run {
                initVerify(key)
                update(body)
                verify(signature)
            }
        } catch (_: GeneralSecurityException) {
            false
        }

        fun parse(json: String, base: String): Manifest {
            val root = JSONObject(json)
            fun JSONObject.download() = Download("$base/${getString("file")}", getLong("size"), getString("sha256"))
            return Manifest(
                engine = root.optJSONObject("engine")?.let { e ->
                    val files = e.getJSONObject("files")
                    EngineRelease(e.getLong("build"), e.getInt("bridgeAbi"), files.keys().asSequence().associateWith { files.getJSONObject(it).download() })
                },
                model = root.optJSONObject("model")?.let { m -> Version.parse(m.getString("version"))?.let { ModelRelease(it, m.download()) } },
                app = root.optJSONObject("app")?.let { AppRelease(it.getInt("versionCode"), it.getString("versionName"), it.getString("url")) },
            )
        }
    }
}
