package com.corejbh.coradian.ai

import android.content.Context
import com.corejbh.coradian.data.VaultStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Where model files live on this device.
 *
 * One folder, `files/models`, holding `.gguf` and `.bin` files by name. A
 * download writes to `<name>.part` and is renamed only after the bytes are all
 * there, so a dropped connection cannot leave a half file that looks loadable.
 * Nothing here talks about the user; the only outbound data is the repository
 * path of the file being fetched.
 */
class ModelStore(private val context: Context) {

    private val dir = File(context.filesDir, "models")

    data class DownloadProgress(val fileName: String, val bytes: Long, val total: Long) {
        val fraction: Float get() = if (total <= 0) 0f else (bytes.toDouble() / total).toFloat().coerceIn(0f, 1f)
    }

    fun directory(): File {
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun files(): List<File> =
        directory().listFiles { file ->
            file.isFile && !file.name.endsWith(".part") &&
                (file.name.endsWith(".gguf", true) || file.name.endsWith(".bin", true))
        }?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun file(name: String?): File? {
        if (name.isNullOrBlank()) return null
        val clean = File(name).name
        if (clean != name) return null
        val file = File(dir, clean)
        return if (file.isFile) file else null
    }

    /**
     * First `.gguf` on disk, used when the saved choice no longer exists. A model that is
     * there for comparison only is taken when there is nothing else.
     */
    fun firstModel(): File? = files().filter { it.name.endsWith(".gguf", true) }
        .minByOrNull { if (ModelCatalog.forComparison(it.name)) 1 else 0 }

    /** First `.bin` on disk, the whisper models' format. */
    fun firstWhisperModel(): File? = files().firstOrNull { it.name.endsWith(".bin", true) }

    fun delete(name: String): Boolean = file(name)?.delete() ?: false

    fun copyInto(file: File): File? = try {
        directory()
        var targetName = File(file.name).name
        var counter = 2
        while (File(dir, targetName).exists()) {
            val stem = targetName.substringBeforeLast('.')
            val ext = targetName.substringAfterLast('.', "")
            targetName = if (ext.isEmpty()) "$stem-$counter" else "$stem-$counter.$ext"
            counter++
        }
        val target = File(dir, targetName)
        file.inputStream().use { input -> FileOutputStream(target).use { input.copyTo(it) } }
        target
    } catch (_: Exception) {
        null
    }

    /**
     * Copies [input] into a model file. Used for a file the user opened through
     * the system picker, where only a stream is available.
     */
    fun importFile(name: String, input: InputStream): File? = try {
        directory()
        val safe = VaultStore.sanitizeFileStem(name.substringBeforeLast('.')) +
            "." + name.substringAfterLast('.', "gguf").lowercase(Locale.US)
        var targetName = safe
        var counter = 2
        while (File(dir, targetName).exists()) {
            targetName = "${safe.substringBeforeLast('.')}-$counter.${safe.substringAfterLast('.')}"
            counter++
        }
        val target = File(dir, targetName)
        FileOutputStream(target).use { output -> input.copyTo(output) }
        target
    } catch (_: Exception) {
        null
    }

    /**
     * Streams [candidate] into the models folder, reporting progress on the io
     * dispatcher. Cancelling the coroutine abort and removes the partial file.
     */
    suspend fun download(
        candidate: ModelCandidate,
        onProgress: (DownloadProgress) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val target = File(directory(), safeName(candidate.fileName))
        val part = File(directory(), "${target.name}.part")
        if (part.exists()) part.delete()
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(candidate.downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Coradian/1.1 (on-device model download)")
                // Hugging Face answers with a redirect to its CDN; asking for the
                // bytes avoids the HTML page a browser would land on.
                setRequestProperty("Accept", "application/octet-stream")
            }
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val contentType = connection.contentType.orEmpty()
            if (contentType.startsWith("text/html", true) ||
                contentType.startsWith("application/json", true) ||
                contentType.startsWith("application/xml", true)
            ) {
                throw IllegalStateException("HTTP $code $contentType")
            }
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: candidate.sizeBytes
            var written = 0L
            var lastReport = 0L
            connection.inputStream.use { input ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 200) {
                            lastReport = now
                            onProgress(DownloadProgress(target.name, written, total))
                        }
                    }
                }
            }
            onProgress(DownloadProgress(target.name, written, total))
            // A short file is a dropped connection, and a file without the GGUF
            // magic is an error page: neither is worth keeping under a name the
            // engine will later try to load.
            if (total > 0 && written < total) {
                part.delete()
                throw IllegalStateException("SHORT_FILE $written/$total")
            }
            if (target.name.endsWith(".gguf", true) && !hasGgufMagic(part)) {
                part.delete()
                throw IllegalStateException("NOT_GGUF")
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.delete()
                return@withContext null
            }
            target
        } catch (error: Exception) {
            part.delete()
            throw error
        } finally {
            connection?.disconnect()
        }
    }

    private fun hasGgufMagic(file: File): Boolean = try {
        file.inputStream().use { input ->
            val head = ByteArray(4)
            input.read(head) == 4 && String(head, Charsets.US_ASCII) == "GGUF"
        }
    } catch (_: Exception) {
        false
    }

    private fun safeName(name: String): String {
        val base = File(name).name
        return base.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "-")
    }
}
