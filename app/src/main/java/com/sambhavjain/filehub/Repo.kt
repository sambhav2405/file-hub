package com.sambhavjain.filehub

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

object Repo {
    val root: File get() = Environment.getExternalStorageDirectory()
    val downloads: File get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    fun storage(): Pair<Long, Long> {
        val s = StatFs(root.path)
        return s.totalBytes to s.availableBytes
    }

    fun item(f: File, deep: Boolean = true): FileItem {
        val d = f.isDirectory
        return FileItem(f.absolutePath, f.name, if (d) 0 else f.length(), f.lastModified() / 1000, d,
            if (d && deep) (f.list()?.size ?: 0) else 0)
    }

    fun list(dir: File): List<FileItem> =
        (dir.listFiles() ?: emptyArray()).map { item(it) }

    private const val BASE = "_size > 0 AND _data NOT LIKE '%/.%' AND _data NOT LIKE '%/Android/data/%' AND _data NOT LIKE '%/Android/obb/%' AND _data NOT LIKE '%/File Hub/.trash/%'"
    private fun ext(vararg e: String) = "(" + e.joinToString(" OR ") { "_data LIKE '%.$it'" } + ")"
    val DOC_EXT = arrayOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "rtf", "odt", "ods", "md")

    fun categoryWhere(c: Category): String = when (c) {
        Category.IMAGES -> "media_type = 1"
        Category.VIDEOS -> "media_type = 3"
        Category.AUDIO -> "media_type = 2"
        Category.DOCUMENTS -> ext(*DOC_EXT)
        Category.DOWNLOADS -> "_data LIKE '${downloads.absolutePath}/%'"
        Category.APPS -> ext("apk")
        Category.ARCHIVES -> ext("zip", "rar", "7z", "tar", "gz")
    }

    fun query(ctx: Context, where: String, args: Array<String>? = null, order: String = "date_modified DESC", limit: Int = 0): List<FileItem> {
        val out = ArrayList<FileItem>()
        val b = Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "$BASE AND ($where)")
            if (args != null) putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, order)
            if (limit > 0) putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        runCatching {
            ctx.contentResolver.query(MediaStore.Files.getContentUri("external"),
                arrayOf("_data", "_size", "date_modified"), b, null)?.use { c ->
                while (c.moveToNext()) {
                    val p = c.getString(0) ?: continue
                    val f = File(p)
                    if (!f.isFile) continue
                    out += FileItem(p, f.name, c.getLong(1), c.getLong(2), false)
                }
            }
        }
        return out
    }

    class Stat(val count: Int, val size: Long)

    /** Real count and total size: stale database rows (files that no longer exist) are skipped. */
    fun stats(ctx: Context, c: Category): Stat {
        var n = 0; var sz = 0L
        val b = Bundle().apply { putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "$BASE AND (${categoryWhere(c)})") }
        runCatching {
            ctx.contentResolver.query(MediaStore.Files.getContentUri("external"), arrayOf("_data", "_size"), b, null)?.use { cur ->
                while (cur.moveToNext()) {
                    val p = cur.getString(0) ?: continue
                    if (File(p).isFile) { n++; sz += cur.getLong(1) }
                }
            }
        }
        return Stat(n, sz)
    }

    fun count(ctx: Context, c: Category): Int = runCatching {
        val b = Bundle().apply { putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "$BASE AND (${categoryWhere(c)})") }
        ctx.contentResolver.query(MediaStore.Files.getContentUri("external"), arrayOf("_id"), b, null)?.use { it.count } ?: 0
    }.getOrDefault(0)

    fun category(ctx: Context, c: Category) = query(ctx, categoryWhere(c))
    fun recent(ctx: Context) = query(ctx, "media_type IN (1,2,3) OR ${ext(*DOC_EXT)} OR ${ext("apk", "zip")}", limit = 25)
    fun search(ctx: Context, q: String) = query(ctx, "_display_name LIKE ? ESCAPE '\\'",
        arrayOf("%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"), limit = 300)

    fun scan(ctx: Context, vararg paths: String) {
        MediaScannerConnection.scanFile(ctx, paths, null, null)
    }

    fun uriFor(ctx: Context, f: File) = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)

    fun share(ctx: Context, files: List<File>) {
        val fs = files.filter { it.isFile }
        if (fs.isEmpty()) return
        val i = if (fs.size == 1) Intent(Intent.ACTION_SEND).apply {
            type = mimeOf(fs[0].name); putExtra(Intent.EXTRA_STREAM, uriFor(ctx, fs[0]))
        } else Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"; putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(fs.map { uriFor(ctx, it) }))
        }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openWith(ctx: Context, f: File) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(ctx, f), mimeOf(f.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(Intent.createChooser(i, "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun rename(ctx: Context, f: File, newName: String): Boolean {
        val n = newName.trim()
        if (n.isEmpty() || n.contains('/') || n.contains('\\')) return false
        val t = File(f.parentFile, n)
        if (t.exists()) return false
        val ok = f.renameTo(t)
        if (ok) scan(ctx, f.absolutePath, t.absolutePath)
        return ok
    }

    fun deleteForever(ctx: Context, files: List<File>): Int {
        var n = 0
        for (f in files) if (f.deleteRecursively()) n++
        scan(ctx, *files.map { it.absolutePath }.toTypedArray())
        return n
    }

    fun dirSize(f: File): Long = if (f.isFile) f.length() else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    // ---- Recycle bin (kept in the app's own folder, so other apps do not see it) ----
    private fun trashDir(ctx: Context) = File(ctx.getExternalFilesDir(null), "recycle").also { it.mkdirs() }
    private fun idx(ctx: Context) = File(trashDir(ctx), "index.json")

    class TrashEntry(val id: String, val orig: String, val name: String, val time: Long, val size: Long, val dir: Boolean)

    fun trashList(ctx: Context): List<TrashEntry> = runCatching {
        val a = JSONArray(idx(ctx).takeIf { it.exists() }?.readText() ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            TrashEntry(it.getString("id"), it.getString("orig"), it.getString("name"), it.getLong("time"), it.getLong("size"), it.getBoolean("dir"))
        }.filter { File(trashDir(ctx), it.id).exists() }
    }.getOrDefault(emptyList())

    private fun saveTrash(ctx: Context, l: List<TrashEntry>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("orig", it.orig).put("name", it.name).put("time", it.time).put("size", it.size).put("dir", it.dir)) }
        idx(ctx).writeText(a.toString())
    }

    fun moveToTrash(ctx: Context, files: List<File>): Int {
        val list = trashList(ctx).toMutableList()
        var n = 0
        for (f in files) {
            if (!f.exists()) continue
            val id = "${System.nanoTime()}"
            val dest = File(trashDir(ctx), id)
            val size = dirSize(f)
            val ok = f.renameTo(dest) || runCatching {
                f.copyRecursively(dest, true) && f.deleteRecursively()
            }.getOrDefault(false)
            if (ok) { list += TrashEntry(id, f.absolutePath, f.name, System.currentTimeMillis() / 1000, size, dest.isDirectory); n++ }
        }
        saveTrash(ctx, list)
        scan(ctx, *files.map { it.absolutePath }.toTypedArray())
        return n
    }

    fun restore(ctx: Context, es: List<TrashEntry>): Int {
        var n = 0
        val rest = trashList(ctx).toMutableList()
        for (e in es) {
            val src = File(trashDir(ctx), e.id)
            var t = File(e.orig)
            t.parentFile?.mkdirs()
            if (t.exists()) t = File(t.parentFile, t.nameWithoutExtension + " (restored)" + (if (t.extension.isEmpty()) "" else "." + t.extension))
            val ok = src.renameTo(t) || runCatching { src.copyRecursively(t, true) && src.deleteRecursively() }.getOrDefault(false)
            if (ok) { rest.removeAll { it.id == e.id }; n++; scan(ctx, t.absolutePath) }
        }
        saveTrash(ctx, rest)
        return n
    }

    fun purge(ctx: Context, es: List<TrashEntry>) {
        es.forEach { File(trashDir(ctx), it.id).deleteRecursively() }
        saveTrash(ctx, trashList(ctx).filter { t -> es.none { it.id == t.id } })
    }

    // ---- Clean suggestions ----
    fun largeFiles(ctx: Context) = query(ctx, "_size >= 50000000", order = "_size DESC", limit = 100)

    fun duplicates(ctx: Context): List<List<FileItem>> {
        val all = query(ctx, "_size >= 100000 AND (media_type IN (1,2,3) OR ${ext(*DOC_EXT)} OR ${ext("apk", "zip")})", order = "_size DESC", limit = 5000)
        val out = ArrayList<List<FileItem>>()
        for ((_, g) in all.groupBy { it.size }) {
            if (g.size < 2) continue
            val byHash = g.groupBy { hash(it.file) }
            byHash.forEach { (h, l) -> if (h != null && l.size > 1) out += l.sortedBy { it.modified } }
        }
        return out.sortedByDescending { it[0].size * (it.size - 1) }
    }

    private fun hash(f: File): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-1")
        f.inputStream().use { s ->
            val buf = ByteArray(1 shl 16)
            var total = 0L
            while (total < 64L shl 20) { val r = s.read(buf); if (r < 0) break; md.update(buf, 0, r); total += r }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private val JUNK_EXT = setOf("tmp", "temp", "log", "bak", "old", "crdownload", "part", "thumbdata3", "cache")
    fun junk(): List<FileItem> {
        val out = ArrayList<FileItem>()
        var seen = 0
        root.walkTopDown().onEnter { d ->
            !(d.name == "Android" && d.parentFile == root) && seen < 300000
        }.forEach { f ->
            seen++
            if (seen > 300000) return@forEach
            if (f.isFile) {
                val e = f.extension.lowercase()
                if (e in JUNK_EXT || f.name.startsWith(".thumbdata")) out += item(f, false)
            } else if (f.isDirectory && (f.name == ".thumbnails" || (f.name == "cache" && f.parentFile?.name == "DCIM")) ) {
                out += FileItem(f.absolutePath, f.name, dirSize(f), f.lastModified() / 1000, true)
            } else if (f.isDirectory && f != root && f.list()?.isEmpty() == true && !f.name.startsWith(".")) {
                out += FileItem(f.absolutePath, f.name + " (empty folder)", 0, f.lastModified() / 1000, true)
            }
        }
        return out.sortedByDescending { it.size }
    }
}
