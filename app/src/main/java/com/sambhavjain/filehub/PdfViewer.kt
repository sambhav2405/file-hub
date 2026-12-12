package com.sambhavjain.filehub

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.animation.core.*
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.max

private const val MAX_ZOOM = 6f

/** All PdfRenderer access goes through one lock; nothing is touched after close. */
private class PdfFile(f: File) {
    private val lock = Any()
    private var closed = false
    private val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    private val r: PdfRenderer = try { PdfRenderer(pfd) } catch (e: Throwable) { pfd.close(); throw e }
    val count = r.pageCount
    /** page sizes in points: width to height */
    val sizes: List<Pair<Int, Int>> = (0 until count).map { i -> r.openPage(i).use { it.width to it.height } }

    fun <T> page(i: Int, block: (PdfRenderer.Page) -> T): T? = synchronized(lock) {
        if (closed) null else r.openPage(i).use(block)
    }
    fun close() {
        synchronized(lock) { if (!closed) { closed = true; runCatching { r.close(); pfd.close() } } }
    }
}

private class Sharp(val bmp: Bitmap, val scale: Float, val x: Float, val y: Float)

@Composable
fun PdfView(f: File) {
    val doc by produceState<Result<Any>?>(null, f) { value = withContext(Dispatchers.IO) { runCatching<Any> { PdfFile(f) } } }
    DisposableEffect(doc) { val cur = doc?.getOrNull() as? PdfFile; onDispose { cur?.close() } }
    val d = doc
    if (d == null) { Loading(); return }
    val pdf = d.getOrNull() as? PdfFile
    if (pdf == null) { Fallback(f, Kind.PDF, "Can't open this PDF"); return }
    if (pdf.count == 0) { Fallback(f, Kind.PDF, "Empty PDF"); return }
    PdfPages(pdf)
}

@Composable
private fun PdfPages(pdf: PdfFile) {
    val density = LocalDensity.current
    val gap = with(density) { 8.dp.toPx() }
    var view by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(1f) }
    var sx by remember { mutableFloatStateOf(0f) }     // scroll in content pixels at current scale
    var sy by remember { mutableFloatStateOf(0f) }
    val vw = view.width.toFloat()
    val vh = view.height.toFloat()

    // page tops / heights at scale 1 (page width == viewport width)
    val layout = remember(pdf, view.width) {
        val width = view.width.toFloat()
        val heights = FloatArray(pdf.count) { i -> width * pdf.sizes[i].second / pdf.sizes[i].first }
        val tops = FloatArray(pdf.count)
        var y = gap
        for (i in heights.indices) { tops[i] = y; y += heights[i] + gap }
        Triple(tops, heights, y)
    }
    val (tops, heights, total) = layout

    fun maxX(s: Float) = max(0f, view.width * s - view.width)
    fun maxY(s: Float) = max(0f, total * s - view.height)
    fun clamp() { sx = sx.coerceIn(0f, maxX(scale)); sy = sy.coerceIn(0f, maxY(scale)) }
    /** vertical offset used to centre a document shorter than the screen */
    fun padY(s: Float) = max(0f, (view.height - total * s) / 2f)
    fun zoomAt(target: Float, c: Offset) {
        val ns = target.coerceIn(1f, MAX_ZOOM)
        val ratio = ns / scale
        sx = (sx + c.x) * ratio - c.x
        sy = (sy + c.y - padY(scale)) * ratio - c.y + padY(ns)
        scale = ns
        clamp()
    }
    fun visible(): IntRange {
        if (view.width == 0) return IntRange.EMPTY
        val top = (sy - padY(scale)) / scale
        val bottom = top + view.height / scale
        var first = 0
        while (first < pdf.count - 1 && tops[first] + heights[first] < top) first++
        var last = first
        while (last < pdf.count - 1 && tops[last + 1] < bottom) last++
        return first..last
    }

    val scope = rememberCoroutineScope()
    val anim = remember { arrayOfNulls<Job>(1) }
    var touching by remember { mutableStateOf(false) }

    // base bitmaps (screen width), cached
    val cache = remember(view.width) { object : LruCache<Int, Bitmap>(96 * 1024 * 1024) { override fun sizeOf(key: Int, value: Bitmap) = value.byteCount } }
    var cacheVersion by remember { mutableIntStateOf(0) }
    val range = visible()
    LaunchedEffect(range.first, range.last, view.width) {
        if (range.isEmpty()) return@LaunchedEffect
        val wanted = range.toList() + listOf(range.last + 1, range.first - 1).filter { it in 0 until pdf.count }
        for (i in wanted) {
            if (cache.get(i) != null) continue
            val width = view.width
            val b = withContext(Dispatchers.IO) {
                runCatching {
                    pdf.page(i) { pg ->
                        val h = (width * pg.height.toFloat() / pg.width).toInt().coerceIn(1, 8192)
                        Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888).also {
                            it.eraseColor(android.graphics.Color.WHITE); pg.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }.getOrNull()
            }
            if (b != null) { cache.put(i, b); cacheVersion++ }
        }
    }

    // sharp overlay: only the visible part, rendered at the current zoom once the view has settled
    var sharp by remember { mutableStateOf<Sharp?>(null) }
    LaunchedEffect(scale, sx, sy, view, touching) {
        if (touching || scale <= 1.1f || view.width == 0) return@LaunchedEffect
        delay(140)
        val s = scale; val x = sx; val y = sy; val pages = visible(); val size = view
        val pad = padY(s)
        val out = withContext(Dispatchers.IO) {
            runCatching {
                val bmp = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bmp)
                val white = android.graphics.Paint().apply { color = android.graphics.Color.WHITE }
                for (i in pages) {
                    val left = -x
                    val top = tops[i] * s - y + pad
                    val clip = Rect(left.toInt(), top.toInt(), (left + size.width * s).toInt(), (top + heights[i] * s).toInt())
                    if (!clip.intersect(0, 0, size.width, size.height)) continue
                    canvas.drawRect(clip, white)
                    pdf.page(i) { pg ->
                        val m = Matrix().apply { setScale(size.width * s / pg.width, size.width * s / pg.width); postTranslate(left, top) }
                        pg.render(bmp, clip, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
                bmp
            }.getOrNull()
        }
        if (out != null) sharp = Sharp(out, s, x, y)
    }

    val decay = remember(density) { splineBasedDecay<Float>(density) }

    Box(Modifier.fillMaxSize().clipToBounds().background(MaterialTheme.colorScheme.surfaceVariant).onSizeChanged { view = it }
        .pointerInput(layout, view) {
            detectTapGestures(onDoubleTap = { p ->
                anim[0]?.cancel()
                val from = scale
                val to = if (scale > 1.2f) 1f else 2.5f
                anim[0] = scope.launch { animate(from, to, animationSpec = tween(260, easing = FastOutSlowInEasing)) { v, _ -> zoomAt(v, p) } }
            })
        }
        .pointerInput(layout, view) {
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                anim[0]?.cancel()
                touching = true
                val tracker = VelocityTracker()
                var moved = 0f
                var fingers = 1
                var dragging = false
                do {
                    val ev = awaitPointerEvent()
                    val n = ev.changes.count { it.pressed }
                    fingers = max(fingers, n)
                    val z = ev.calculateZoom()
                    val pan = ev.calculatePan()
                    moved += pan.getDistance()
                    if (n >= 2 || moved > slop) dragging = true
                    if (dragging && n > 0) {
                        if (z != 1f) {
                            val c = ev.calculateCentroid(useCurrent = false)
                            zoomAt(scale * z, if (c == Offset.Unspecified) Offset(view.width / 2f, view.height / 2f) else c)
                        }
                        sx -= pan.x; sy -= pan.y; clamp()
                        if (fingers == 1) ev.changes.firstOrNull { it.pressed }?.let { tracker.addPosition(it.uptimeMillis, it.position) }
                        ev.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (ev.changes.any { it.pressed })
                touching = false
                if (dragging && fingers == 1) {
                    val v = tracker.calculateVelocity()
                    anim[0] = scope.launch {
                        launch {
                            var last = 0f
                            AnimationState(0f, -v.x).animateDecay(decay) { sx += value - last; last = value; clamp() }
                        }
                        var last = 0f
                        AnimationState(0f, -v.y).animateDecay(decay) { sy += value - last; last = value; clamp() }
                    }
                }
            }
        }) {
        Canvas(Modifier.fillMaxSize()) {
            cacheVersion   // redraw when a page arrives
            if (view.width == 0) return@Canvas
            drawIntoCanvas { canvas ->
                val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                val white = android.graphics.Paint().apply { color = android.graphics.Color.WHITE }
                val pages = visible()
                for (i in pages) {
                    val left = -sx
                    val top = tops[i] * scale - sy + padY(scale)
                    val dst = android.graphics.RectF(left, top, left + view.width * scale, top + heights[i] * scale)
                    canvas.nativeCanvas.drawRect(dst, white)
                    cache.get(i)?.let { canvas.nativeCanvas.drawBitmap(it, null, dst, paint) }
                }
                val s = sharp
                if (s != null && s.scale == scale && s.x == sx && s.y == sy) {
                    for (i in pages) {
                        val left = -sx
                        val top = tops[i] * scale - sy + padY(scale)
                        val r = Rect(left.toInt(), top.toInt(), (left + view.width * scale).toInt(), (top + heights[i] * scale).toInt())
                        if (r.intersect(0, 0, view.width, view.height)) canvas.nativeCanvas.drawBitmap(s.bmp, r, r, paint)
                    }
                }
            }
        }

        // page number + fast scroll handle, like a files app
        if (vw > 0f) {
            val mid = (sy - padY(scale) + vh / 2) / scale
            val current = visible().let { r -> r.lastOrNull { tops[it] <= mid } ?: r.first }
            Surface(Modifier.align(Alignment.TopStart).padding(12.dp), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f)) {
                Text("${current + 1} / ${pdf.count}", Modifier.padding(12.dp, 6.dp), color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.labelLarge)
            }
            if (maxY(scale) > vh) {
                val thumbH = with(density) { 56.dp.toPx() }
                val frac = (sy / maxY(scale)).coerceIn(0f, 1f)
                Box(Modifier.align(Alignment.TopEnd)
                    .offset { IntOffset(0, (frac * (vh - thumbH)).toInt()) }
                    .size(32.dp, 56.dp)
                    .pointerInput(layout, view) {
                        detectVerticalDragGestures(onDragStart = { anim[0]?.cancel(); touching = true }, onDragEnd = { touching = false }, onDragCancel = { touching = false }) { ch, dy ->
                            ch.consume()
                            sy += dy * maxY(scale) / (view.height - thumbH); clamp()
                        }
                    }, contentAlignment = Alignment.CenterEnd) {
                    Box(Modifier.padding(end = 4.dp).size(8.dp, 56.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)))
                }
            }
        }
    }
}
