package com.sambhavjain.filehub

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.*

private class Slot(val label: String, val icon: ImageVector, val candy: Int, val tab: Int = -1, val route: Route? = null)

private const val STEP = 45f          // degrees between two shortcuts
private const val POINTER = 225f      // the selection point: up and to the left of the hub

/** A clock-like rotary dial in the corner. Drag it round; every notch ticks; the item under the pointer is selected. */
@Composable
fun DialMenu(tab: Int, onTab: (Int) -> Unit, onRoute: (Route) -> Unit, modifier: Modifier = Modifier) {
    val slots = remember {
        listOf(
            Slot("Home", Icons.Filled.Home, 4, tab = 0), Slot("Browse", Icons.Filled.Folder, 2, tab = 1),
            Slot("Clean", Icons.Filled.AutoAwesome, 3, tab = 2), Slot("Tools", Icons.Filled.Apps, 1, tab = 3),
            Slot("Download", Icons.Filled.CloudDownload, 5, route = Route.Downloads), Slot("Recycle", Icons.Filled.DeleteOutline, 0, route = Route.Recycle),
            Slot("Images", Icons.Filled.Image, 4, route = Route.Cat(Category.IMAGES)), Slot("Docs", Icons.Filled.Description, 3, route = Route.Cat(Category.DOCUMENTS)),
        )
    }
    val ctx = LocalContext.current
    val vib = remember { ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator }
    fun buzz(effect: Int) { runCatching { if (vib?.hasVibrator() == true) vib.vibrate(VibrationEffect.createPredefined(effect)) } }

    var open by remember { mutableStateOf(false) }
    val rot = remember { Animatable(-tab * STEP) }
    val scope = rememberCoroutineScope()
    val selected = (-rot.value / STEP).roundToInt().mod(slots.size)

    fun activate(i: Int) {
        buzz(VibrationEffect.EFFECT_HEAVY_CLICK)
        open = false
        val s = slots[i]
        if (s.tab >= 0) onTab(s.tab) else s.route?.let(onRoute)
    }
    // one tick for every notch that passes the pointer (finger or spring)
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        var first = true
        snapshotFlow { (-rot.value / STEP).roundToInt() }.collect { if (!first) buzz(VibrationEffect.EFFECT_CLICK); first = false }
    }
    BackHandler(open) { open = false }

    val p by animateFloatAsState(if (open) 1f else 0f, spring(0.62f, 260f), label = "dial")
    Box(modifier.navigationBarsPadding()) {
        if (p > 0.01f) Box(Modifier.fillMaxSize().background(Color(0xFF5A2840).copy(alpha = (p * 0.35f).coerceIn(0f, 0.35f)))
            .clickable(remember { MutableInteractionSource() }, null) { open = false })

        if (p > 0.01f) {
            // the wheel: a square centred on the hub (the hub centre is 53dp in from the right and bottom)
            val wheel = 520.dp
            Box(Modifier.align(Alignment.BottomEnd).wrapContentSize(Alignment.BottomEnd, unbounded = true)
                .offset(x = wheel / 2 - 53.dp, y = wheel / 2 - 53.dp).requiredSize(wheel)
                .graphicsLayer { scaleX = p; scaleY = p; alpha = p.coerceIn(0f, 1f) }
                .pointerInput(Unit) {
                    var last = 0f
                    var speed = 0f
                    var time = 0L
                    fun angle(o: Offset) = Math.toDegrees(atan2((o.y - size.height / 2f).toDouble(), (o.x - size.width / 2f).toDouble())).toFloat()
                    fun settle() {
                        val target = ((rot.value + speed.coerceIn(-700f, 700f) * 0.14f) / STEP).roundToInt() * STEP
                        scope.launch { rot.animateTo(target, spring(0.65f, 200f)) }
                    }
                    detectDragGestures(
                        onDragStart = { last = angle(it); speed = 0f; time = System.nanoTime(); scope.launch { rot.stop() } },
                        onDragEnd = { settle() }, onDragCancel = { settle() },
                    ) { change, _ ->
                        change.consume()
                        val a = angle(change.position)
                        var delta = a - last
                        if (delta > 180f) delta -= 360f
                        if (delta < -180f) delta += 360f
                        last = a
                        val now = System.nanoTime()
                        val dt = ((now - time) / 1e9f).coerceAtLeast(0.008f)
                        time = now
                        speed = speed * 0.5f + (delta / dt) * 0.5f
                        scope.launch { rot.snapTo(rot.value + delta) }
                    }
                }) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2, size.height / 2)
                    val outer = 248.dp.toPx()
                    drawCircle(Color(0xFFFF8FB5), outer, c + Offset(0f, 6.dp.toPx()))
                    drawCircle(Color(0xFFFFF1F6), outer, c)
                    drawCircle(Color(0xFFFFD6E4), 134.dp.toPx(), c)
                    drawCircle(Color.White, 112.dp.toPx(), c)
                    // clock ticks turn with the wheel
                    for (k in 0 until 72) {
                        val a = Math.toRadians((k * 5f + rot.value).toDouble())
                        val long = k % 9 == 0
                        val r1 = outer - 8.dp.toPx()
                        val r0 = r1 - (if (long) 14.dp else 7.dp).toPx()
                        drawLine(Color(0xFFD6336C).copy(alpha = if (long) 0.8f else 0.3f),
                            c + Offset(cos(a).toFloat() * r0, sin(a).toFloat() * r0), c + Offset(cos(a).toFloat() * r1, sin(a).toFloat() * r1),
                            (if (long) 3.dp else 1.5.dp).toPx(), StrokeCap.Round)
                    }
                    // fixed selection arc
                    val ar = outer + 5.dp.toPx()
                    drawArc(Color(0xFFD6336C), POINTER - 14f, 28f, false, c - Offset(ar, ar), Size(ar * 2, ar * 2), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round))
                }
                slots.forEachIndexed { i, s ->
                    val rel = (i * STEP + rot.value + 180f).mod(360f) - 180f     // 0 == at the pointer
                    if (abs(rel) < 80f) {
                        val a = Math.toRadians((POINTER + rel).toDouble())
                        val near = (1f - abs(rel) / STEP).coerceIn(0f, 1f)
                        val c = CANDY[s.candy]
                        val radius = 188.dp
                        Box(Modifier.align(Alignment.Center).offset(x = radius * cos(a).toFloat(), y = radius * sin(a).toFloat())
                            .size(62.dp)
                            .graphicsLayer { val k = 0.86f + 0.3f * near; scaleX = k; scaleY = k; alpha = ((80f - abs(rel)) / 30f).coerceIn(0f, 1f) }
                            .bounceClick { activate(i) }.clay(c, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(s.icon, s.label, tint = c.deep, modifier = Modifier.size(30.dp))
                        }
                    }
                }
            }
            // name of the selected shortcut; tapping it opens it
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 300.dp).graphicsLayer { alpha = p.coerceIn(0f, 1f) }
                .bounceClick { activate(selected) }.clay(CANDY[slots[selected].candy], RoundedCornerShape(22.dp)).padding(horizontal = 22.dp, vertical = 12.dp)) {
                Text("${slots[selected].label}  ›", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = CANDY[slots[selected].candy].deep)
            }
        }

        // the hub: opens the dial; when open it confirms the selection
        val hubSlot = if (open) slots[selected] else slots[tab.coerceIn(0, 3)]
        val hub = CANDY[hubSlot.candy]
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 20.dp).size(66.dp)
            .bounceClick {
                if (open) activate(selected)
                else { buzz(VibrationEffect.EFFECT_CLICK); scope.launch { rot.snapTo(-tab * STEP) }; open = true }
            }.clay(hub, CircleShape), contentAlignment = Alignment.Center) {
            Icon(if (open) Icons.Filled.Check else hubSlot.icon, if (open) "Open" else "Menu", tint = hub.deep, modifier = Modifier.size(30.dp))
        }
    }
}
