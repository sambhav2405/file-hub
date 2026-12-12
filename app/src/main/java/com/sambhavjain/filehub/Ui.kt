package com.sambhavjain.filehub

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

class Candy(val top: Color, val bottom: Color, val deep: Color)

val CANDY = listOf(
    Candy(Color(0xFFFFD3E2), Color(0xFFFF8FB5), Color(0xFFAD1D55)),   // pink
    Candy(Color(0xFFFFCBC7), Color(0xFFFF7A74), Color(0xFFA12420)),   // coral red
    Candy(Color(0xFFFFE3CF), Color(0xFFFFB48F), Color(0xFF94481A)),   // peach
    Candy(Color(0xFFE7DBFF), Color(0xFFB79BFF), Color(0xFF55309F)),   // lavender
    Candy(Color(0xFFFFC2D9), Color(0xFFF2689B), Color(0xFF8F1744)),   // rose
    Candy(Color(0xFFD3F3E5), Color(0xFF7ED6B1), Color(0xFF136247)),   // mint
)

val Ink = Color(0xFF5A2840)

@Composable
fun AppBackground(content: @Composable () -> Unit) {
    val tr = rememberInfiniteTransition(label = "bg")
    val t = tr.animateFloat(0f, 1f, infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse), label = "t")
    val dots = remember { List(26) { Triple((it * 37 % 100) / 100f, (it * 61 % 100) / 100f, 2f + (it % 4)) } }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFFFEEF4), Color(0xFFFFE8EF), Color(0xFFFFF0EA))))
        .drawBehind {
            val k = t.value
            drawCircle(Brush.radialGradient(listOf(Color(0x66FF8FB5), Color.Transparent)), radius = size.width * 0.75f, center = Offset(size.width * (0.05f + 0.25f * k), size.height * (0.06f + 0.05f * k)))
            drawCircle(Brush.radialGradient(listOf(Color(0x55E7DBFF), Color.Transparent)), radius = size.width * 0.85f, center = Offset(size.width * (1.0f - 0.25f * k), size.height * (0.42f + 0.1f * k)))
            drawCircle(Brush.radialGradient(listOf(Color(0x55FFB48F), Color.Transparent)), radius = size.width * 0.75f, center = Offset(size.width * (0.2f + 0.3f * k), size.height * (0.97f - 0.08f * k)))
            drawCircle(Brush.radialGradient(listOf(Color(0x55FF7A74), Color.Transparent)), radius = size.width * 0.5f, center = Offset(size.width * (0.85f - 0.2f * k), size.height * 0.1f))
            dots.forEachIndexed { i, d ->
                val a = 0.25f + 0.5f * kotlin.math.abs(kotlin.math.sin((k * 3f + i) * 1.3f))
                drawCircle(Color.White.copy(alpha = a), d.third.dp.toPx(), Offset(size.width * d.first, size.height * d.second))
            }
        }) { content() }
}

@Composable
fun GradTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = androidx.compose.ui.text.TextStyle(brush = Brush.linearGradient(listOf(Color(0xFFD6336C), Color(0xFFFF6B6B))), fontSize = 32.sp, fontWeight = FontWeight.ExtraBold))

@Composable
fun CandyRow(title: String, sub: String?, icon: ImageVector, c: Candy, index: Int, modifier: Modifier = Modifier, height: Dp = 80.dp, onClick: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(index * 45L); shown = true }
    val s by animateFloatAsState(if (shown) 1f else 0.6f, spring(0.55f, 380f), label = "in")
    Box(modifier.height(height).graphicsLayer { scaleX = s; scaleY = s; alpha = s.coerceIn(0f, 1f) }.bounceClick(onClick).clay(c, RoundedCornerShape(26.dp))) {
        Icon(icon, null, tint = c.deep.copy(alpha = 0.12f), modifier = Modifier.size(84.dp).align(Alignment.CenterEnd).offset(x = 18.dp).rotate(-14f))
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBubble(icon, c, 42.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, color = c.deep, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1)
                if (!sub.isNullOrEmpty()) Text(sub, color = c.deep.copy(alpha = 0.78f), fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
            }
        }
    }
}

fun Modifier.bounceClick(onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.94f else 1f, spring(0.5f, 700f), label = "press")
    this.graphicsLayer { scaleX = sc; scaleY = sc }.clickable(src, null, onClick = onClick)
}

/** Chunky "pillow" surface: soft fill, light rim and a solid slab under it (looks pressed-out in 3D). */
fun Modifier.clay(c: Candy, shape: Shape = RoundedCornerShape(28.dp)): Modifier = this
    .drawBehind { translate(0f, 6.dp.toPx()) { drawOutline(shape.createOutline(size, layoutDirection, this), c.bottom) } }
    .clip(shape)
    .background(Brush.verticalGradient(listOf(androidx.compose.ui.graphics.lerp(c.top, Color.White, 0.5f), c.top)))
    .border(2.5.dp, Brush.verticalGradient(listOf(Color.White, c.bottom.copy(alpha = 0.55f))), shape)

fun Modifier.glass(shape: Shape = RoundedCornerShape(24.dp), alpha: Float = 0.62f): Modifier = this
    .drawBehind { translate(0f, 4.dp.toPx()) { drawOutline(shape.createOutline(size, layoutDirection, this), Color(0xFFFFC2D6)) } }
    .clip(shape)
    .background(if (alpha >= 0.9f) Color(0xFFFFDCE8) else Color.White)
    .border(2.dp, Color(0xFFFFC2D6), shape)

@Composable
fun IconBubble(icon: ImageVector, c: Candy, size: Dp = 46.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Color.White.copy(alpha = 0.6f))
        .border(1.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = c.deep, modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
fun CandyTile(title: String, sub: String?, icon: ImageVector, c: Candy, index: Int, modifier: Modifier = Modifier, height: Dp = 126.dp, onClick: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(index * 45L); shown = true }
    val s by animateFloatAsState(if (shown) 1f else 0.6f, spring(0.55f, 380f), label = "in")
    Box(modifier.height(height).graphicsLayer { scaleX = s; scaleY = s; alpha = s.coerceIn(0f, 1f) }.bounceClick(onClick).clay(c)) {
        Icon(icon, null, tint = c.deep.copy(alpha = 0.13f), modifier = Modifier.size(96.dp).align(Alignment.BottomEnd).offset(x = 20.dp, y = 22.dp).rotate(-14f))
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            IconBubble(icon, c)
            Column {
                Text(title, color = c.deep, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 2, lineHeight = 18.sp)
                if (!sub.isNullOrEmpty()) Text(sub, color = c.deep.copy(alpha = 0.75f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun Ring(fraction: Float, modifier: Modifier = Modifier, a: Color = Color(0xFFFF6FA0), b: Color = Color(0xFFFF7A74)) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(1100, easing = FastOutSlowInEasing), label = "ring")
    Canvas(modifier) {
        val w = size.minDimension * 0.17f
        val d = size.minDimension - w
        val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
        drawArc(Color.White.copy(alpha = 0.65f), 0f, 360f, false, tl, Size(d, d), style = Stroke(w))
        drawArc(Brush.sweepGradient(listOf(a, b, a)), -90f, 360f * f, false, tl, Size(d, d), style = Stroke(w, cap = StrokeCap.Round))
    }
}

@Composable
fun Mascot(modifier: Modifier = Modifier.size(92.dp)) {
    val tr = rememberInfiniteTransition(label = "mascot")
    val bob by tr.animateFloat(-3f, 3f, infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob")
    Canvas(modifier.graphicsLayer { translationY = bob.dp.toPx() }) {
        val r = size.minDimension / 2
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFB9A0), Color(0xFFFF8FA3)), Offset(size.width * 0.4f, size.height * 0.35f), r * 1.4f), r)
        drawCircle(Color(0xFFFF6F91).copy(alpha = 0.8f), r * 0.2f, Offset(size.width * 0.2f, size.height * 0.62f))
        drawCircle(Color(0xFFFF6F91).copy(alpha = 0.8f), r * 0.2f, Offset(size.width * 0.8f, size.height * 0.62f))
        drawCircle(Color(0xFF5A2840), r * 0.09f, Offset(size.width * 0.34f, size.height * 0.46f))
        drawCircle(Color(0xFF5A2840), r * 0.09f, Offset(size.width * 0.66f, size.height * 0.46f))
        drawRoundRect(Color.White, Offset(size.width * 0.475f, size.height * 0.34f), Size(size.width * 0.05f, size.height * 0.32f), CornerRadius(12f))
    }
}

@Composable
fun SpeechBubble(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.drawBehind {
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(2f, size.height * 0.5f - 14.dp.toPx()); lineTo(-12.dp.toPx(), size.height * 0.5f); lineTo(2f, size.height * 0.5f + 14.dp.toPx()); close()
        }
        drawPath(p, Color(0xFFFFC2D6)); translate(3.dp.toPx(), 0f) { drawPath(p, Color.White) }
    }.glass(RoundedCornerShape(24.dp)).padding(horizontal = 16.dp, vertical = 12.dp)) { content() }
}

