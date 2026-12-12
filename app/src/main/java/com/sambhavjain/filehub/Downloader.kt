package com.sambhavjain.filehub

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.*
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

enum class DlState { RUNNING, PAUSED, DONE, FAILED, CANCELLED }

class DlTask(val url: String) {
    var name by mutableStateOf("Connecting...")
    var state by mutableStateOf(DlState.RUNNING)
    var done by mutableLongStateOf(0L)
    var total by mutableLongStateOf(-1L)
    var error by mutableStateOf<String?>(null)
    var dest: File? = null
    var part: File? = null
    var job: Job? = null
}

object Downloader {
    val tasks = mutableStateListOf<DlTask>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start(ctx: Context, url: String): String? {
        val u = url.trim()
        if (!u.startsWith("https://", true)) return "Only secure https:// links are supported."
        if (runCatching { URL(u) }.isFailure) return "This link is not valid."
        val t = DlTask(u)
        tasks.add(0, t)
        run(ctx.applicationContext, t)
        return null
    }

    fun pause(t: DlTask) { if (t.state == DlState.RUNNING) { t.state = DlState.PAUSED; t.job?.cancel() } }
    fun resume(ctx: Context, t: DlTask) { if (t.state == DlState.PAUSED || t.state == DlState.FAILED) { t.state = DlState.RUNNING; t.error = null; run(ctx.applicationContext, t) } }
    fun cancel(t: DlTask) {
        t.job?.cancel(); t.state = DlState.CANCELLED
        t.part?.delete()
    }
    fun clearFinished() { tasks.removeAll { it.state == DlState.DONE || it.state == DlState.CANCELLED } }

    private fun run(ctx: Context, t: DlTask) {
        t.job = scope.launch {
            try { download(ctx, t) }
            catch (e: CancellationException) { /* paused or cancelled */ }
            catch (e: Exception) { if (t.state == DlState.RUNNING) { t.state = DlState.FAILED; t.error = e.message ?: "Download failed" } }
        }
    }

    private fun nameFrom(con: HttpURLConnection, url: String): String {
        val cd = con.getHeaderField("Content-Disposition")
        var n: String? = null
        if (cd != null) {
            Regex("filename\\*=(?:UTF-8'')?([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let { n = runCatching { URLDecoder.decode(it.groupValues[1].trim('"', ' '), "UTF-8") }.getOrNull() }
            if (n == null) Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(cd)?.let { n = it.groupValues[1] }
        }
        if (n == null) n = runCatching { URLDecoder.decode(URL(url).path.substringAfterLast('/'), "UTF-8") }.getOrNull()
        val clean = (n ?: "").replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return clean.ifEmpty { "download" }
    }

    private fun download(ctx: Context, t: DlTask) {
        val dir = Repo.downloads.also { it.mkdirs() }
        val existing = t.part?.length() ?: 0L
        val con = URL(t.url).openConnection() as HttpURLConnection
        con.connectTimeout = 20000; con.readTimeout = 30000
        con.setRequestProperty("User-Agent", "FileHub/1.0")
        if (existing > 0) con.setRequestProperty("Range", "bytes=$existing-")
        try {
            val code = con.responseCode
            if (code !in 200..299) throw IllegalStateException("Server answered $code")
            if (t.dest == null) {
                var f = File(dir, nameFrom(con, t.url))
                var i = 1
                while (f.exists()) { f = File(dir, f.nameWithoutExtension + " ($i)" + (if (f.extension.isEmpty()) "" else "." + f.extension)); i++ }
                t.dest = f; t.part = File(dir, ".${f.name}.part"); t.name = f.name
            }
            val part = t.part!!
            val resumed = code == 206
            if (!resumed) part.delete()
            val start = if (resumed) existing else 0L
            val len = con.contentLengthLong
            t.total = if (len > 0) len + start else -1L
            t.done = start
            RandomAccessFile(part, "rw").use { raf ->
                raf.seek(start)
                con.inputStream.use { ins ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val r = ins.read(buf)
                        if (r < 0) break
                        raf.write(buf, 0, r)
                        t.done += r
                        if (t.job?.isActive == false) throw CancellationException()
                    }
                }
            }
            if (!part.renameTo(t.dest!!)) throw IllegalStateException("Could not save the file")
            Repo.scan(ctx, t.dest!!.absolutePath)
            t.state = DlState.DONE
        } finally { con.disconnect() }
    }
}
