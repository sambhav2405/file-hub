package com.sambhavjain.filehub

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.*
import android.text.style.*
import java.io.File
import java.io.OutputStream

class Saved(val uri: Uri, val name: String, val mime: String, val size: Long = 0)

object Conv {
    fun nameOf(ctx: Context, uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    fun baseName(n: String) = n.substringBeforeLast('.')

    /** Writes a new file into <collection>/File Hub via MediaStore. The original is never touched; duplicates get "(1)". */
    fun save(ctx: Context, name: String, mime: String, kind: Kind, sub: String = "", write: (OutputStream) -> Unit): Saved {
        val (collection, dir) = when (kind) {
            Kind.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
            Kind.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
            Kind.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC
            else -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_DOCUMENTS
        }
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (sub.isEmpty()) "$dir/File Hub" else "$dir/File Hub/$sub")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val r = ctx.contentResolver
        val uri = r.insert(collection, cv) ?: throw IllegalStateException("Could not create the output file")
        try {
            r.openOutputStream(uri)!!.use { write(it) }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            r.update(uri, done, null, null)
        } catch (e: Throwable) { runCatching { r.delete(uri, null, null) }; throw e }
        val finalName = r.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
        val sz = r.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L
        return Saved(uri, finalName, mime, sz)
    }

    fun sizeOf(ctx: Context, uri: Uri): Long = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else 0L }
    }.getOrNull() ?: 0L

    fun pathOf(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    // ---------- images ----------
    fun decode(ctx: Context, uri: Uri, maxSide: Int): Bitmap {
        val src = ImageDecoder.createSource(ctx.contentResolver, uri)
        return ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val m = maxOf(info.size.width, info.size.height)
            if (maxSide > 0 && m > maxSide) {
                val s = maxSide.toFloat() / m
                dec.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
            }
        }
    }

    enum class PageSize(val label: String, val w: Int, val h: Int) { A4("A4", 595, 842), LETTER("Letter", 612, 792), FIT("Fit to image", 0, 0) }

    fun imagesToPdf(ctx: Context, uris: List<Uri>, size: PageSize, margin: Int, maxSide: Int, onProgress: (Float) -> Unit): Saved {
        val doc = PdfDocument()
        try {
            uris.forEachIndexed { i, u ->
                val bmp = decode(ctx, u, maxSide)
                var pw = size.w; var ph = size.h
                if (size == PageSize.FIT) { pw = 595; ph = (595f * bmp.height / bmp.width).toInt().coerceAtLeast(50) }
                else if (bmp.width > bmp.height) { val t = pw; pw = ph; ph = t }
                val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, i + 1).create())
                val box = RectF(margin.toFloat(), margin.toFloat(), (pw - margin).toFloat(), (ph - margin).toFloat())
                val s = minOf(box.width() / bmp.width, box.height() / bmp.height)
                val w = bmp.width * s; val h = bmp.height * s
                val l = box.left + (box.width() - w) / 2; val t = box.top + (box.height() - h) / 2
                page.canvas.drawBitmap(bmp, null, RectF(l, t, l + w, t + h), Paint(Paint.FILTER_BITMAP_FLAG))
                doc.finishPage(page); bmp.recycle()
                onProgress((i + 1f) / uris.size)
            }
            val name = (if (uris.size == 1) baseName(nameOf(ctx, uris[0])) else "Images_${uris.size}") + ".pdf"
            return save(ctx, name, "application/pdf", Kind.PDF) { doc.writeTo(it) }
        } finally { doc.close() }
    }

    fun convertImage(ctx: Context, uri: Uri, fmt: String, quality: Int, maxSide: Int, suffix: String = ""): Saved {
        val bmp = decode(ctx, uri, maxSide)
        val (cf, mime, ext) = when (fmt) {
            "PNG" -> Triple(Bitmap.CompressFormat.PNG, "image/png", "png")
            "WebP" -> Triple(if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP, "image/webp", "webp")
            else -> Triple(Bitmap.CompressFormat.JPEG, "image/jpeg", "jpg")
        }
        val out = if (fmt == "JPG" && bmp.hasAlpha()) {
            Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888).also { Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(bmp, 0f, 0f, null) } }
        } else bmp
        return save(ctx, baseName(nameOf(ctx, uri)) + suffix + ".$ext", mime, Kind.IMAGE) { out.compress(cf, quality, it) }
    }

    // ---------- PDF ----------
    fun openPdf(ctx: Context, uri: Uri): Pair<PdfRenderer, ParcelFileDescriptor> {
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: throw IllegalStateException("Cannot open the PDF")
        return try { PdfRenderer(pfd) to pfd } catch (e: Throwable) { pfd.close(); throw e }
    }

    fun parsePages(spec: String, count: Int): List<Int> {
        if (spec.isBlank() || spec.trim().equals("all", true)) return (0 until count).toList()
        val out = LinkedHashSet<Int>()
        for (part in spec.split(',', ';', ' ')) {
            val t = part.trim(); if (t.isEmpty()) continue
            val ab = t.split('-')
            val a = ab[0].toIntOrNull() ?: throw IllegalArgumentException("Bad page range: $t")
            val b = if (ab.size > 1) ab[1].toIntOrNull() ?: throw IllegalArgumentException("Bad page range: $t") else a
            for (p in minOf(a, b)..maxOf(a, b)) if (p in 1..count) out += p - 1
        }
        if (out.isEmpty()) throw IllegalArgumentException("No valid pages selected (document has $count pages)")
        return out.toList()
    }

    fun renderPage(page: PdfRenderer.Page, dpi: Int): Bitmap {
        val s = dpi / 72f
        val bmp = Bitmap.createBitmap((page.width * s).toInt().coerceAtLeast(1), (page.height * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bmp
    }

    fun pdfToImages(ctx: Context, uri: Uri, spec: String, png: Boolean, dpi: Int, onProgress: (Float) -> Unit): List<Saved> {
        val (r, pfd) = openPdf(ctx, uri)
        try {
            val pages = parsePages(spec, r.pageCount)
            val base = baseName(nameOf(ctx, uri))
            val out = ArrayList<Saved>()
            pages.forEachIndexed { i, pi ->
                r.openPage(pi).use { pg ->
                    val bmp = renderPage(pg, dpi)
                    out += save(ctx, "${base}_page_${pi + 1}.${if (png) "png" else "jpg"}", if (png) "image/png" else "image/jpeg", Kind.IMAGE) {
                        bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it)
                    }
                    bmp.recycle()
                }
                onProgress((i + 1f) / pages.size)
            }
            return out
        } finally { r.close(); pfd.close() }
    }

    /** Minimal PDF writer: every page is one JPEG (DCT) image. Much smaller than PdfDocument bitmaps. */
    class JpegPdf {
        private val bos = java.io.ByteArrayOutputStream()
        private val offs = ArrayList<Int>()
        private val pageIds = ArrayList<Int>()
        private var nextId = 3
        init { bos.write("%PDF-1.4\n".toByteArray()) }
        private fun obj(id: Int, body: ByteArray) { while (offs.size <= id) offs.add(0); offs[id] = bos.size(); bos.write("$id 0 obj\n".toByteArray()); bos.write(body); bos.write("\nendobj\n".toByteArray()) }
        fun addPage(jpeg: ByteArray, wPx: Int, hPx: Int, wPt: Float, hPt: Float) {
            val img = nextId++; val cont = nextId++; val page = nextId++
            val head = "<< /Type /XObject /Subtype /Image /Width $wPx /Height $hPx /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n".toByteArray()
            obj(img, head + jpeg + "\nendstream".toByteArray())
            val c = "q $wPt 0 0 $hPt 0 0 cm /Im0 Do Q"
            obj(cont, "<< /Length ${c.length} >>\nstream\n$c\nendstream".toByteArray())
            obj(page, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $wPt $hPt] /Contents $cont 0 R /Resources << /XObject << /Im0 $img 0 R >> >> >>".toByteArray())
            pageIds += page
        }
        fun writeTo(o: OutputStream) {
            obj(1, "<< /Type /Catalog /Pages 2 0 R >>".toByteArray())
            obj(2, "<< /Type /Pages /Count ${pageIds.size} /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] >>".toByteArray())
            val x = bos.size()
            bos.write("xref\n0 $nextId\n0000000000 65535 f \n".toByteArray())
            for (i in 1 until nextId) bos.write("%010d 00000 n \n".format(offs[i]).toByteArray())
            bos.write("trailer\n<< /Size $nextId /Root 1 0 R >>\nstartxref\n$x\n%%EOF".toByteArray())
            bos.writeTo(o)
        }
    }

    /** level 0 = small, 1 = medium, 2 = high quality: (dpi, jpeg quality) */
    val LEVELS = listOf(80 to 50, 120 to 68, 170 to 85)

    /** Merge / extract / compress. Pages are re-drawn as JPEG pictures, so text is no longer selectable. */
    fun pdfPagesToPdf(ctx: Context, sources: List<Pair<Uri, String>>, level: Int, outName: String, onProgress: (Float) -> Unit): Saved {
        val (dpi, q) = LEVELS[level]
        val pdf = JpegPdf()
        var n = 0
        val plan = sources.map { (u, spec) -> val (r, pfd) = openPdf(ctx, u); try { u to parsePages(spec, r.pageCount) } finally { r.close(); pfd.close() } }
        val total = plan.sumOf { it.second.size }
        for ((u, pages) in plan) {
            val (r, pfd) = openPdf(ctx, u)
            try {
                for (pi in pages) r.openPage(pi).use { pg ->
                    val bmp = renderPage(pg, dpi)
                    val bo = java.io.ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, q, bo)
                    pdf.addPage(bo.toByteArray(), bmp.width, bmp.height, pg.width.toFloat(), pg.height.toFloat())
                    bmp.recycle(); n++
                    onProgress(n.toFloat() / total)
                }
            } finally { r.close(); pfd.close() }
        }
        return save(ctx, outName, "application/pdf", Kind.PDF) { pdf.writeTo(it) }
    }

    fun splitEveryPage(ctx: Context, uri: Uri, level: Int, onProgress: (Float) -> Unit): List<Saved> {
        val (r, pfd) = openPdf(ctx, uri)
        val count = try { r.pageCount } finally { r.close(); pfd.close() }
        val base = baseName(nameOf(ctx, uri))
        return (1..count).map { p ->
            val s = pdfPagesToPdf(ctx, listOf(uri to "$p"), level, "${base}_page_$p.pdf") {}
            onProgress(p.toFloat() / count); s
        }
    }

    // ---------- documents to PDF ----------
    private const val PW = 595; private const val PH = 842; private const val PM = 40

    fun textToPdf(ctx: Context, text: CharSequence, name: String): Saved {
        val doc = PdfDocument()
        try {
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.BLACK }
            val w = PW - 2 * PM
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, w).setLineSpacing(2f, 1f).build()
            var line = 0; var pn = 1
            val maxH = PH - 2 * PM
            while (line < layout.lineCount || pn == 1) {
                val top = layout.getLineTop(line)
                var end = line
                while (end < layout.lineCount && layout.getLineBottom(end) - top <= maxH) end++
                if (end == line) end = line + 1
                val page = doc.startPage(PdfDocument.PageInfo.Builder(PW, PH, pn).create())
                val c = page.canvas
                c.save(); c.clipRect(PM.toFloat(), PM.toFloat(), (PM + w).toFloat(), (PH - PM).toFloat())
                c.translate(PM.toFloat(), PM - top.toFloat()); layout.draw(c); c.restore()
                doc.finishPage(page)
                line = end; pn++
                if (line >= layout.lineCount) break
            }
            return save(ctx, baseName(name) + ".pdf", "application/pdf", Kind.PDF) { doc.writeTo(it) }
        } finally { doc.close() }
    }

    fun docxToSpannable(d: DocxDoc): CharSequence {
        val sb = SpannableStringBuilder()
        for (b in d.blocks) {
            when (b) {
                is Para -> {
                    val s = sb.length
                    if (b.listPrefix != null) sb.append("    ".repeat(b.level)).append(b.listPrefix).append(' ')
                    val ps = sb.length
                    for (r in b.runs) {
                        val rs = sb.length; sb.append(r.text)
                        if (r.bold) sb.setSpan(StyleSpan(Typeface.BOLD), rs, sb.length, 0)
                        if (r.italic) sb.setSpan(StyleSpan(Typeface.ITALIC), rs, sb.length, 0)
                        if (r.underline) sb.setSpan(UnderlineSpan(), rs, sb.length, 0)
                        if (r.strike) sb.setSpan(StrikethroughSpan(), rs, sb.length, 0)
                    }
                    if (b.heading > 0) {
                        sb.setSpan(StyleSpan(Typeface.BOLD), ps, sb.length, 0)
                        sb.setSpan(RelativeSizeSpan(when (b.heading) { 1 -> 1.8f; 2 -> 1.5f; 3 -> 1.25f; else -> 1.1f }), s, sb.length, 0)
                    }
                    sb.append('\n')
                }
                is Table -> {
                    for (row in b.rows) sb.append(row.joinToString("  |  ") { it.replace('\n', ' ') }).append('\n')
                    sb.append('\n')
                }
            }
        }
        return sb
    }

    fun sheetsToPdf(ctx: Context, f: File, name: String, onProgress: (Float) -> Unit): Saved {
        val sheets: List<Sheet> = if (f.extension.equals("csv", true)) listOf(Sheets.readCsv(f))
        else Sheets.sheetNames(f).indices.map { Sheets.readSheet(f, it) }
        val doc = PdfDocument()
        try {
            val W = 842; val H = 595; val m = 30
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; color = Color.BLACK; typeface = Typeface.MONOSPACE }
            val grid = Paint().apply { color = 0xFFBBBBBB.toInt(); strokeWidth = 0.5f }
            val cw = tp.measureText("0"); val rowH = 13f
            var pn = 1
            sheets.forEachIndexed { si, sh ->
                val cols = sh.rows.maxOfOrNull { it.size } ?: 0
                val widths = (0 until cols).map { c -> (minOf(28, sh.rows.maxOf { r -> r.getOrNull(c)?.length ?: 0 }).coerceAtLeast(3) * cw + 8) }
                var c0 = 0
                if (cols == 0) c0 = 1
                while (c0 < maxOf(cols, 1)) {
                    var c1 = c0; var x = 0f
                    while (c1 < cols && (x + widths[c1] <= W - 2 * m || c1 == c0)) { x += widths[c1]; c1++ }
                    val perPage = ((H - 2 * m - 14) / rowH).toInt()
                    var r0 = 0
                    do {
                        val page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pn++).create())
                        val cv = page.canvas
                        cv.drawText(sh.name, m.toFloat(), m - 8f, tp.apply { isFakeBoldText = true }); tp.isFakeBoldText = false
                        var y = m.toFloat()
                        for (r in r0 until minOf(sh.rows.size, r0 + perPage)) {
                            var cx = m.toFloat()
                            for (c in c0 until c1) {
                                val t = sh.rows[r].getOrNull(c) ?: ""
                                cv.save(); cv.clipRect(cx, y, cx + widths[c], y + rowH)
                                cv.drawText(t.replace('\n', ' ').take(40), cx + 3, y + 9.5f, tp); cv.restore()
                                cx += widths[c]
                            }
                            cv.drawLine(m.toFloat(), y + rowH, cx, y + rowH, grid)
                            y += rowH
                        }
                        doc.finishPage(page); r0 += perPage
                    } while (r0 < sh.rows.size)
                    c0 = c1
                }
                onProgress((si + 1f) / sheets.size)
            }
            if (pn == 1) throw IllegalStateException("The spreadsheet is empty")
            return save(ctx, baseName(name) + ".pdf", "application/pdf", Kind.PDF) { doc.writeTo(it) }
        } finally { doc.close() }
    }

    // ---------- zip / unzip ----------
    /** Packs the chosen files into one ZIP. Same names inside get (1), (2)... so nothing is overwritten. */
    fun zipFiles(ctx: Context, uris: List<Uri>, onProgress: (Float) -> Unit): Saved {
        val used = HashSet<String>()
        fun unique(n: String): String {
            if (used.add(n)) return n
            val b = baseName(n); val e = n.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
            var i = 1
            while (!used.add("$b ($i)$e")) i++
            return "$b ($i)$e"
        }
        val name = (if (uris.size == 1) baseName(nameOf(ctx, uris[0])) else "Files_${uris.size}") + ".zip"
        return save(ctx, name, "application/zip", Kind.ARCHIVE) { out ->
            java.util.zip.ZipOutputStream(out.buffered()).use { z ->
                uris.forEachIndexed { i, u ->
                    z.putNextEntry(java.util.zip.ZipEntry(unique(nameOf(ctx, u).replace('/', '_'))))
                    ctx.contentResolver.openInputStream(u)!!.use { it.copyTo(z) }
                    z.closeEntry()
                    onProgress((i + 1f) / uris.size)
                }
            }
        }
    }

    /** Safe relative path of a zip entry: no "..", no absolute paths (zip-slip). Null = skip. */
    fun safeEntryPath(raw: String): String? {
        val parts = raw.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return parts.joinToString("/")
    }

    fun unzip(ctx: Context, uri: Uri, onProgress: (Float) -> Unit): List<Saved> {
        val total = sizeOf(ctx, uri).coerceAtLeast(1)
        val folder = baseName(nameOf(ctx, uri)).replace('/', '_').ifBlank { "Unzipped" }
        val out = ArrayList<Saved>()
        var written = 0L; var read = 0L
        val counted = object : java.io.FilterInputStream(ctx.contentResolver.openInputStream(uri)!!) {
            override fun read(): Int = super.read().also { if (it >= 0) read++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) read += it }
        }
        java.util.zip.ZipInputStream(counted.buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory) continue
                val rel = safeEntryPath(e.name) ?: continue
                if (out.size >= 5000) throw IllegalStateException("This archive has too many files")
                val fname = rel.substringAfterLast('/')
                val subDir = rel.substringBeforeLast('/', "")
                val kind = kindOf(fname.substringAfterLast('.', "").lowercase()).let { if (it == Kind.FOLDER) Kind.OTHER else it }
                val saved = save(ctx, fname, mimeOf(fname).let { if (it == "*/*") "application/octet-stream" else it }, kind, if (subDir.isEmpty()) folder else "$folder/$subDir") { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = z.read(buf); if (n < 0) break
                        written += n
                        if (written > 4L * 1024 * 1024 * 1024) throw IllegalStateException("Archive is too large to extract")
                        o.write(buf, 0, n)
                    }
                }
                out += saved
                onProgress((read.toFloat() / total).coerceIn(0f, 1f))
            }
        }
        if (out.isEmpty()) throw IllegalStateException("Nothing to extract. Only ZIP files are supported")
        return out
    }

    // ---------- image to text ----------
    fun imagesToText(ctx: Context, uris: List<Uri>, onProgress: (Float) -> Unit): Saved {
        val rec = com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = StringBuilder()
            uris.forEachIndexed { i, u ->
                val bmp = decode(ctx, u, 3000)
                val res = com.google.android.gms.tasks.Tasks.await(rec.process(com.google.mlkit.vision.common.InputImage.fromBitmap(bmp, 0)))
                bmp.recycle()
                if (uris.size > 1) text.append("--- ").append(nameOf(ctx, u)).append(" ---\n")
                text.append(res.textBlocks.joinToString("\n") { b -> b.lines.joinToString("\n") { it.text } }).append("\n\n")
                onProgress((i + 1f) / uris.size)
            }
            if (text.isBlank()) throw IllegalStateException("No text found in the image")
            val name = (if (uris.size == 1) baseName(nameOf(ctx, uris[0])) else "Text_${uris.size}_images") + ".txt"
            return save(ctx, name, "text/plain", Kind.TEXT) { it.write(text.toString().trim().toByteArray()) }
        } finally { rec.close() }
    }

    /** Text of PPTX slides, ODT / ODP text and RTF, as plain text for the PDF. */
    fun otherDocText(f: File): String = when (f.extension.lowercase()) {
        "pptx" -> Pptx.text(f)
        "odt", "odp", "ods" -> OpenDoc.text(f)
        "rtf" -> Rtf.text(f.readText())
        else -> throw IllegalArgumentException("Not supported")
    }

    fun copyToCache(ctx: Context, uri: Uri): File {
        val dir = File(ctx.cacheDir, "in").also { it.mkdirs() }
        val f = File(dir, nameOf(ctx, uri).replace('/', '_'))
        ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return f
    }
}
