package com.sambhavjain.filehub

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Swipe between the pictures of the same folder; pinch or double-tap to zoom. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImageView(f: File, onShown: (File) -> Unit) {
    val siblings by produceState<List<File>?>(null, f.path) {
        value = withContext(Dispatchers.IO) {
            f.parentFile?.listFiles()?.filter { it.isFile && !it.name.startsWith(".") && kindOf(it.extension.lowercase()) == Kind.IMAGE }
                ?.sortedByDescending { it.lastModified() }?.takeIf { l -> l.any { it.path == f.path } } ?: listOf(f)
        }
    }
    val list = siblings ?: run { Loading(); return }
    var zoomed by remember { mutableStateOf(false) }
    val pager = rememberPagerState(list.indexOfFirst { it.path == f.path }.coerceAtLeast(0)) { list.size }
    LaunchedEffect(pager.currentPage, list) { zoomed = false; list.getOrNull(pager.currentPage)?.let(onShown) }
    HorizontalPager(pager, Modifier.fillMaxSize().background(Color.Black), userScrollEnabled = !zoomed) { i ->
        ZoomImage(list[i], active = pager.currentPage == i) { zoomed = it }
    }
}

@Composable
private fun ZoomImage(f: File, active: Boolean, onZoomed: (Boolean) -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(active) { if (!active) { zoom = 1f; off = Offset.Zero } }
    fun bound(o: Offset, z: Float): Offset {
        val mx = size.width * (z - 1f) / 2f
        val my = size.height * (z - 1f) / 2f
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }
    /** keeps the point under the fingers where it is while zooming */
    fun zoomAt(target: Float, c: Offset) {
        val nz = target.coerceIn(1f, 8f)
        val centre = Offset(size.width / 2f, size.height / 2f)
        off = bound((off - (c - centre)) * (nz / zoom) + (c - centre), nz)
        zoom = nz
        onZoomed(nz > 1.01f)
    }
    Box(Modifier.fillMaxSize().onSizeChanged { size = it }
        .pointerInput(f) {
            detectTapGestures(onDoubleTap = { p ->
                val to = if (zoom > 1.2f) 1f else 2.5f
                scope.launch { animate(zoom, to, animationSpec = tween(250)) { v, _ -> zoomAt(v, p) } }
            })
        }
        .pointerInput(f) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val ev = awaitPointerEvent()
                    val n = ev.changes.count { it.pressed }
                    // at 1x a single finger belongs to the pager (swipe to the next picture)
                    if (n >= 2 || zoom > 1.01f) {
                        val z = ev.calculateZoom()
                        if (z != 1f) zoomAt(zoom * z, ev.calculateCentroid(useCurrent = false))
                        off = bound(off + ev.calculatePan(), zoom)
                        ev.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (ev.changes.any { it.pressed })
            }
        }) {
        AsyncImage(f, f.name, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = off.x; translationY = off.y }, contentScale = ContentScale.Fit)
    }
}

/** Pinch to enlarge documents and tables: the content re-flows at the new size, so text stays sharp. */
@Composable
fun PinchZoom(content: @Composable () -> Unit) {
    var z by rememberSaveable { mutableFloatStateOf(1f) }
    val d = LocalDensity.current
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            do {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                if (ev.changes.count { it.pressed } >= 2) {
                    z = (z * ev.calculateZoom()).coerceIn(0.6f, 3f)
                    ev.changes.forEach { it.consume() }
                }
            } while (ev.changes.any { it.pressed })
        }
    }) {
        CompositionLocalProvider(LocalDensity provides Density(d.density * z, d.fontScale)) { content() }
    }
}
