package com.sambhavjain.filehub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// ---------------- Fit a photo / signature under a form's size limit ----------------
object FormResize {
    private fun jpeg(b: Bitmap, q: Int) = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()

    /** White background; fill = crop to the exact size, otherwise the whole picture is kept with white borders. */
    private fun draw(src: Bitmap, w: Int, h: Int, fill: Boolean): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        val sx = w.toFloat() / src.width
        val sy = h.toFloat() / src.height
        val s = if (fill) maxOf(sx, sy) else minOf(sx, sy)
        val dw = src.width * s
        val dh = src.height * s
        c.drawBitmap(src, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    fun run(ctx: Context, uri: Uri, maxKb: Int, width: Int, height: Int, fill: Boolean): Saved {
        require(maxKb in 5..5000) { "Size limit: 5 to 5000 KB" }
        require(width in 0..4000 && height in 0..4000) { "Width and height: up to 4000" }
        val src = Conv.decode(ctx, uri, 3000)
        val exact = width > 0 && height > 0
        var w = width
        var h = height
        if (!exact) {
            val s = when {
                width > 0 -> width.toFloat() / src.width
                height > 0 -> height.toFloat() / src.height
                else -> 1f
            }
            w = (src.width * s).toInt().coerceAtLeast(1)
            h = (src.height * s).toInt().coerceAtLeast(1)
        }
        val limit = maxKb * 1024
        while (true) {
            val bmp = draw(src, w, h, fill)
            var lo = 25
            var hi = 100
            var best: ByteArray? = null
            while (lo <= hi) {
                val q = (lo + hi) / 2
                val bytes = jpeg(bmp, q)
                if (bytes.size <= limit) { best = bytes; lo = q + 1 } else hi = q - 1
            }
            bmp.recycle()
            if (best != null) {
                val out = best
                val name = Conv.baseName(Conv.nameOf(ctx, uri)) + "_${maxKb}kb.jpg"
                return Conv.save(ctx, name, "image/jpeg", Kind.IMAGE) { it.write(out) }
            }
            if (width > 0 || height > 0 || minOf(w, h) < 80) throw IllegalStateException("Cannot fit under $maxKb KB at this size")
            w = (w * 0.85f).toInt()
            h = (h * 0.85f).toInt()
        }
    }
}

// ---------------- Locked documents: encrypted, inside the app's private storage ----------------
object Vault {
    class Item(val id: String, val name: String, val size: Long, val time: Long)

    private const val ALIAS = "filehub.vault"
    private const val MAX_BYTES = 30L * 1024 * 1024

    /** Set by the fingerprint / PIN prompt, cleared when the app leaves the screen. */
    var unlocked by mutableStateOf(false)
    var pickerOpen = false

    private fun dir(ctx: Context) = File(ctx.filesDir, "vault").also { it.mkdirs() }
    private fun viewRoot(ctx: Context) = File(ctx.cacheDir, "vault_view")
    fun isViewPath(ctx: Context, path: String) = path.startsWith(viewRoot(ctx).absolutePath)
    fun wipeViews(ctx: Context) { viewRoot(ctx).deleteRecursively() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }

    private fun seal(data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return c.iv + c.doFinal(data)
    }

    private fun open(data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        return c.doFinal(data, 12, data.size - 12)
    }

    private fun writeSafely(f: File, data: ByteArray) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.outputStream().use { it.write(data); it.fd.sync() }
        if (!tmp.renameTo(f)) throw IllegalStateException("Could not save")
    }

    /** Throws if the index cannot be read, so that it is never overwritten with an empty list. */
    @Synchronized
    fun list(ctx: Context): List<Item> {
        val f = File(dir(ctx), "index")
        if (!f.exists()) return emptyList()
        val a = JSONArray(String(open(f.readBytes())))
        return (0 until a.length()).map { a.getJSONObject(it) }.map { Item(it.getString("id"), it.getString("name"), it.getLong("size"), it.getLong("time")) }
    }

    private fun saveList(ctx: Context, l: List<Item>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("size", it.size).put("time", it.time)) }
        writeSafely(File(dir(ctx), "index"), seal(a.toString().toByteArray()))
    }

    @Synchronized
    fun add(ctx: Context, uri: Uri): Item {
        val old = list(ctx)
        val name = Conv.nameOf(ctx, uri).replace('/', '_')
        val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readUpTo((MAX_BYTES + 1).toInt()) }
        if (bytes.size > MAX_BYTES) throw IllegalStateException("File is larger than 30 MB")
        val item = Item(System.nanoTime().toString(), name, bytes.size.toLong(), System.currentTimeMillis() / 1000)
        val f = File(dir(ctx), item.id)
        writeSafely(f, seal(bytes))
        // read it back before anyone is offered to delete the original
        if (!open(f.readBytes()).contentEquals(bytes)) { f.delete(); throw IllegalStateException("Could not verify the locked copy") }
        saveList(ctx, listOf(item) + old)
        return item
    }

    /** Temporary readable copy for the built-in viewer. */
    fun view(ctx: Context, item: Item): File {
        wipeViews(ctx)
        val d = File(viewRoot(ctx), item.id).also { it.mkdirs() }
        return File(d, item.name).also { it.writeBytes(open(File(dir(ctx), item.id).readBytes())) }
    }

    /** Writes a normal copy to Documents/File Hub. The locked copy stays. */
    fun takeOut(ctx: Context, item: Item): Saved {
        val bytes = open(File(dir(ctx), item.id).readBytes())
        return Conv.save(ctx, item.name, mimeOf(item.name).takeIf { it != "*/*" } ?: "application/octet-stream", Kind.OTHER) { it.write(bytes) }
    }

    @Synchronized
    fun remove(ctx: Context, item: Item) {
        saveList(ctx, list(ctx).filter { it.id != item.id })
        File(dir(ctx), item.id).delete()
    }
}
