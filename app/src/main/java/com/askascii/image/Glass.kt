package com.askascii.image

import android.graphics.Color as AC
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

// ───────────────────────── Fonts (Geist, bundled) ─────────────────────────

val Geist = FontFamily(
    Font(R.font.geist_light, FontWeight.Light),
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_semibold, FontWeight.SemiBold)
)
val GeistMono = FontFamily(Font(R.font.geistmono_regular, FontWeight.Normal))

// ───────────────────────── One light for the whole screen ─────────────────────────
// Follows your finger while it is down, otherwise drifts slowly on its own.

val LocalLight = compositionLocalOf<State<Offset>> { mutableStateOf(Offset(400f, 500f)) }

@Composable
fun LightHost(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val light = remember { mutableStateOf(Offset(400f, 500f)) }
    var touch by remember { mutableStateOf<Offset?>(null) }
    var box by remember { mutableStateOf(IntSize(1080, 1920)) }
    LaunchedEffect(Unit) {
        var cur = light.value
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            val tt = now / 1e9f
            val held = touch
            val target = held ?: Offset(
                box.width * (0.5f + 0.38f * cos(tt * 0.45f)),
                box.height * (0.38f + 0.22f * sin(tt * 0.45f))
            )
            val k = 1f - exp(-dt * (if (held != null) 14f else 3f))
            cur = cur + (target - cur) * k
            light.value = cur
        }
    }
    CompositionLocalProvider(LocalLight provides light) {
        Box(
            modifier
                .onSizeChanged { box = it }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            touch = e.changes.firstOrNull { it.pressed }?.position
                        }
                    }
                },
            content = content
        )
    }
}

// ───────────────────────── Liquid glass surface ─────────────────────────

@Composable
fun Modifier.glass(shape: Shape, tint: Color = Color.White, strength: Float = 1f): Modifier {
    val light = LocalLight.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    val ice = Color(0xFFBFE4FF)
    val warm = Color(0xFFFFD9B0)
    return this
        .onGloballyPositioned { origin = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            val outline = shape.createOutline(size, layoutDirection, this)
            val ink = Color(0xFF0C0F1A)
            // smoky body, so text stays readable on any background
            drawOutline(outline, Brush.verticalGradient(listOf(ink.copy(0.44f), ink.copy(0.30f))))
            // milky glass
            drawOutline(outline, Brush.verticalGradient(listOf(tint.copy(0.17f * strength), tint.copy(0.05f * strength))))
            val l = light.value - origin
            // soft specular wash where the light is
            drawOutline(
                outline,
                Brush.radialGradient(listOf(tint.copy(0.20f * strength), Color.Transparent), center = l, radius = 260.dp.toPx())
            )
            val sw = 2.4.dp.toPx() // half of it is clipped, 1.2dp stays visible
            // prismatic edge: ice blue, white, warm
            drawOutline(
                outline,
                Brush.sweepGradient(
                    listOf(ice.copy(0.55f), Color.White.copy(0.10f), warm.copy(0.45f), Color.White.copy(0.10f), ice.copy(0.55f)),
                    center = Offset(size.width / 2f, size.height / 2f)
                ),
                style = Stroke(sw)
            )
            // the pointer-following edge light
            drawOutline(
                outline,
                Brush.radialGradient(listOf(Color.White.copy(0.95f), ice.copy(0.35f), Color.Transparent), center = l, radius = 170.dp.toPx()),
                style = Stroke(sw)
            )
        }
}

@Composable
fun Modifier.tap(onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    return this.clickable(interactionSource = src, indication = null, onClick = onClick)
}

@Composable
fun Modifier.bounceClick(onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 500f),
        label = "press"
    )
    return this
        .graphicsLayer { scaleX = sc; scaleY = sc }
        .clickable(interactionSource = src, indication = null, onClick = onClick)
}

// ───────────────────────── Animated backdrop ─────────────────────────

fun glowColor(color: Int, dh: Float, s: Float, v: Float): Color {
    val hsv = FloatArray(3)
    AC.colorToHSV(color, hsv)
    if (hsv[1] < 0.12f) { hsv[0] = 225f; hsv[1] = 0.55f } else { hsv[0] = (hsv[0] + dh) % 360f; hsv[1] = s }
    hsv[2] = v
    return Color(AC.HSVToColor(hsv))
}

@Composable
fun LiquidBackdrop(c1: Color, c2: Color, modifier: Modifier = Modifier) {
    val a1 by animateColorAsState(c1, tween(900), label = "a1")
    val a2 by animateColorAsState(c2, tween(900), label = "a2")
    val t = rememberInfiniteTransition(label = "backdrop")
    val ph by t.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(26000, easing = LinearEasing)), label = "ph"
    )
    Canvas(modifier) {
        drawRect(Color(0xFF05060A))
        val w = size.width; val h = size.height
        val a = ph * 2f * PI.toFloat()
        fun blob(c: Color, cx: Float, cy: Float, r: Float, al: Float) =
            drawCircle(
                brush = Brush.radialGradient(listOf(c.copy(al), Color.Transparent), center = Offset(cx, cy), radius = r),
                radius = r, center = Offset(cx, cy)
            )
        blob(a2, w * (0.18f + 0.12f * sin(a)), h * (0.16f + 0.06f * cos(a)), w * 1.0f, 0.50f)
        blob(a1, w * (0.86f + 0.10f * cos(a)), h * (0.50f + 0.08f * sin(a)), w * 1.1f, 0.62f)
        blob(a2, w * (0.30f + 0.10f * cos(a * 2f)), h * (0.96f + 0.04f * sin(a)), w * 0.9f, 0.42f)
    }
}

// ───────────────────────── Icons (drawn, no icon library) ─────────────────────────

enum class Ic { Gallery, Camera, Spark, Save, Share, Copy, Styles, Colour, Chars, Tune, Fx, Motion, Info }

@Composable
fun Icon24(ic: Ic, tint: Color, sz: Dp = 22.dp) {
    Canvas(Modifier.size(sz)) {
        val s = this.size.width / 24f
        val sw = 1.7f * s
        val st = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun o(x: Float, y: Float) = Offset(x * s, y * s)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, o(x1, y1), o(x2, y2), strokeWidth = sw, cap = StrokeCap.Round)
        fun poly(vararg p: Pair<Float, Float>) {
            val path = Path()
            p.forEachIndexed { i, q -> if (i == 0) path.moveTo(q.first * s, q.second * s) else path.lineTo(q.first * s, q.second * s) }
            drawPath(path, tint, style = st)
        }
        fun rr(x: Float, y: Float, w: Float, h: Float, r: Float) =
            drawRoundRect(tint, o(x, y), Size(w * s, h * s), CornerRadius(r * s), style = st)
        fun circ(x: Float, y: Float, r: Float) = drawCircle(tint, radius = r * s, center = o(x, y), style = st)
        when (ic) {
            Ic.Gallery -> {
                rr(3f, 4f, 18f, 16f, 3.5f); circ(9f, 10f, 1.8f)
                poly(3.5f to 17.5f, 9f to 12.5f, 13f to 16f, 16f to 13.5f, 20.5f to 17.5f)
            }
            Ic.Camera -> {
                rr(3f, 7f, 18f, 13f, 3.5f); circ(12f, 13.5f, 3.4f)
                poly(8f to 7f, 9.5f to 4.5f, 14.5f to 4.5f, 16f to 7f)
            }
            Ic.Spark -> poly(
                12f to 2f, 14f to 10f, 22f to 12f, 14f to 14f, 12f to 22f, 10f to 14f, 2f to 12f, 10f to 10f, 12f to 2f
            )
            Ic.Save -> {
                line(12f, 4f, 12f, 15f); poly(7.5f to 10.5f, 12f to 15f, 16.5f to 10.5f); line(5f, 20f, 19f, 20f)
            }
            Ic.Share -> {
                line(12f, 15f, 12f, 4f); poly(7.5f to 8.5f, 12f to 4f, 16.5f to 8.5f)
                poly(5f to 12f, 5f to 20f, 19f to 20f, 19f to 12f)
            }
            Ic.Copy -> {
                rr(9f, 9f, 12f, 12f, 3f)
                poly(9f to 15f, 6f to 15f, 3f to 12f, 3f to 6f, 6f to 3f, 12f to 3f, 15f to 6f, 15f to 9f)
            }
            Ic.Styles -> {
                rr(3f, 3f, 7.5f, 7.5f, 2.2f); rr(13.5f, 3f, 7.5f, 7.5f, 2.2f)
                rr(3f, 13.5f, 7.5f, 7.5f, 2.2f); rr(13.5f, 13.5f, 7.5f, 7.5f, 2.2f)
            }
            Ic.Colour -> { circ(9.2f, 9.5f, 5f); circ(14.8f, 9.5f, 5f); circ(12f, 14.8f, 5f) }
            Ic.Chars -> { line(5f, 6f, 19f, 6f); line(12f, 6f, 12f, 19f); line(8.5f, 19f, 15.5f, 19f) }
            Ic.Tune -> {
                line(4f, 6f, 6.6f, 6f); line(11.4f, 6f, 20f, 6f); circ(9f, 6f, 2.4f)
                line(4f, 12f, 12.6f, 12f); line(17.4f, 12f, 20f, 12f); circ(15f, 12f, 2.4f)
                line(4f, 18f, 5.6f, 18f); line(10.4f, 18f, 20f, 18f); circ(8f, 18f, 2.4f)
            }
            Ic.Motion -> {
                circ(12f, 12f, 9f)
                poly(10f to 8f, 16f to 12f, 10f to 16f, 10f to 8f)
            }
            Ic.Info -> {
                circ(12f, 12f, 9f)
                line(12f, 11f, 12f, 16.5f); line(12f, 7.7f, 12f, 7.8f)
            }
            Ic.Fx -> {
                circ(12f, 12f, 3.2f)
                for (k in 0 until 8) {
                    val a = (k * PI / 4.0).toFloat()
                    line(12f + cos(a) * 6.4f, 12f + sin(a) * 6.4f, 12f + cos(a) * 9.4f, 12f + sin(a) * 9.4f)
                }
            }
        }
    }
}

// ───────────────────────── Controls ─────────────────────────

@Composable
fun GlassCircle(onClick: () -> Unit, modifier: Modifier = Modifier, sz: Dp = 46.dp, content: @Composable () -> Unit) {
    Box(
        modifier.size(sz).bounceClick(onClick).glass(CircleShape),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
fun Chip(text: String, selected: Boolean, dot: Color? = null, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) Color.White.copy(0.92f) else Color.White.copy(0.09f), label = "chip")
    val fg = if (selected) Color(0xFF0A0B10) else Color.White.copy(0.88f)
    Row(
        Modifier
            .bounceClick(onClick)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, Color.White.copy(if (selected) 0f else 0.16f), CircleShape)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (dot != null) Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        Text(text, color = fg, fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 13.sp)
    }
}

@Composable
fun Swatch(c: Int, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .bounceClick(onClick)
            .clip(CircleShape)
            .background(Color(c))
            .border(if (on) 2.5.dp else 1.dp, if (on) Color.White else Color.White.copy(0.25f), CircleShape)
    )
}

@Composable
fun GlassSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    val x by animateDpAsState(if (on) 20.dp else 0.dp, spring(dampingRatio = 0.6f, stiffness = 600f), label = "sw")
    val bg by animateColorAsState(if (on) Color(0xFF34C759) else Color.White.copy(0.20f), label = "swbg")
    Box(
        Modifier
            .size(51.dp, 31.dp)
            .clip(CircleShape)
            .background(bg)
            .tap { onChange(!on) }
            .padding(2.dp)
    ) {
        Box(Modifier.offset(x = x).size(27.dp).clip(CircleShape).background(Color.White))
    }
}

@Composable
fun ToggleRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White.copy(0.88f), fontFamily = Geist, fontSize = 14.sp, modifier = Modifier.weight(1f))
        GlassSwitch(on, onChange)
    }
}

@Composable
fun GlassSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val cb by rememberUpdatedState(onChange)
    val span = range.endInclusive - range.start
    val frac = ((value - range.start) / span).coerceIn(0f, 1f)
    val setX: (Float, Int) -> Unit = { x, w ->
        if (w > 0) cb(range.start + (x / w).coerceIn(0f, 1f) * span)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color.White.copy(0.88f), fontFamily = Geist, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(value.roundToInt().toString(), color = Color.White.copy(0.60f), fontFamily = GeistMono, fontSize = 12.sp)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(32.dp)
                .drawBehind {
                    val th = 6.dp.toPx()
                    val y = (size.height - th) / 2f
                    drawRoundRect(Color.White.copy(0.16f), Offset(0f, y), Size(size.width, th), CornerRadius(th / 2f))
                    drawRoundRect(Color.White.copy(0.90f), Offset(0f, y), Size(size.width * frac, th), CornerRadius(th / 2f))
                    val edge = 14.dp.toPx()
                    val cx = (size.width * frac).coerceIn(edge, size.width - edge)
                    drawCircle(Color.White.copy(0.22f), radius = 15.dp.toPx(), center = Offset(cx, size.height / 2f))
                    drawCircle(Color.White, radius = 11.dp.toPx(), center = Offset(cx, size.height / 2f))
                }
                .pointerInput(Unit) { detectTapGestures(onTap = { o -> setX(o.x, size.width) }) }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> setX(o.x, size.width) },
                        onHorizontalDrag = { ch, _ -> ch.consume(); setX(ch.position.x, size.width) }
                    )
                }
        )
    }
}

@Composable
fun Cap(t: String) {
    Text(t.uppercase(), color = Color.White.copy(0.50f), fontFamily = GeistMono, fontSize = 10.5.sp, letterSpacing = 1.2.sp)
}

@Composable
fun GlassField(value: String, hint: String, onChange: (String) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(0.09f))
            .border(1.dp, Color.White.copy(0.20f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (value.isEmpty()) Text(hint, color = Color.White.copy(0.38f), fontFamily = Geist, fontSize = 14.sp)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = TextStyle(color = Color.White, fontFamily = Geist, fontSize = 15.sp),
            cursorBrush = SolidColor(Color.White),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
