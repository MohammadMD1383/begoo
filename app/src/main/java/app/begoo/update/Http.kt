package app.begoo.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** The little HTTP the updater needs. Requests carry nothing about the person or the phone. */
internal object Http {
    private const val TIMEOUT = 20_000
    private const val MAX_TEXT = 4 shl 20

    class Status(val code: Int, url: String) : IOException("HTTP $code from ${URL(url).host}")

    suspend fun bytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        open(url).use { http ->
            http.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > MAX_TEXT) throw IOException("unexpectedly long answer from ${URL(url).host}")
                }
                out.toByteArray()
            }
        }
    }

    suspend fun text(url: String): String = bytes(url).decodeToString()

    /** Downloads to [file], going on from where an earlier try stopped, and checks size and SHA-256. */
    suspend fun download(url: String, file: File, size: Long, sha256: String, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        if (file.isFile && file.length() == size && sha256(file) == sha256) return@withContext
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        if (part.length() >= size) part.delete()
        val have = part.length()
        open(url, from = have).use { http ->
            val resumed = http.responseCode == HttpURLConnection.HTTP_PARTIAL
            var done = if (resumed) have else 0L
            http.inputStream.use { input ->
                FileOutputStream(part, resumed).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        done += n
                        if (done > size) break
                        out.write(buffer, 0, n)
                        onProgress(done.toFloat() / size)
                    }
                }
            }
            if (done < size) throw IOException("the download was cut off")
        }
        if (part.length() != size || sha256(part) != sha256) {
            part.delete()
            throw IOException("the downloaded file is damaged")
        }
        file.delete()
        if (!part.renameTo(file)) throw IOException("cannot save ${file.name}")
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun open(url: String, from: Long = 0): HttpURLConnection {
        val http = URL(url).openConnection() as HttpURLConnection
        http.connectTimeout = TIMEOUT
        http.readTimeout = TIMEOUT
        http.setRequestProperty("User-Agent", "Begoo")
        if (from > 0) http.setRequestProperty("Range", "bytes=$from-")
        val code = http.responseCode
        if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
            http.disconnect()
            throw Status(code, url)
        }
        return http
    }

    private inline fun <T> HttpURLConnection.use(block: (HttpURLConnection) -> T): T = try {
        block(this)
    } finally {
        disconnect()
    }
}
