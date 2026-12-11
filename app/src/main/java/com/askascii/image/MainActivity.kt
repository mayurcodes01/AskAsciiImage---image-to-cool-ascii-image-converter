package com.askascii.image

import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT)
        )
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { AsciiApp() } }
    }
}

/** Everything about animation + export, kept in one place. */
class MotionState {
    var an by mutableStateOf(Anim.NONE)
    var speed by mutableFloatStateOf(100f)      // percent, 100 = one loop every 4 s
    var playing by mutableStateOf(true)
    var q by mutableStateOf(ExportQ.HIGH)
    var fps by mutableIntStateOf(15)
    var busy by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var status by mutableStateOf("")
    var lastFile by mutableStateOf<File?>(null)
    var lastVideo by mutableStateOf(false)
    var job: Job? = null
}

/** The colour that best represents a style (dot on the chip, glow of the backdrop). */
fun accent(p: P): Int = when (p.mode) {
    Mode.MONO -> p.fg
    Mode.DUO -> p.c2
    Mode.MATRIX -> h(0xFF33FF88)
    Mode.RAIN -> h(0xFFFF5FD2)
    Mode.GRAY -> h(0xFFE6E6E6)
    Mode.COLOR -> h(0xFFFFB347)
}

// ───────────────────────── Screen ─────────────────────────

@Composable
fun AsciiApp() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var src by remember { mutableStateOf(sample()) }
    var p by remember { mutableStateOf(PRE["Cyberpunk"]!!) }
    var res by remember { mutableStateOf<Bitmap?>(null) }
    var txt by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var lastTab by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    val mo = remember { MotionState() }
    val phHold = remember { FloatArray(1) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        u?.let { runCatching { src = decode(ctx, it) }.onFailure { toast(ctx, "Could not open image") } }
    }
    val camFile = remember { File(ctx.cacheDir, "cam.jpg") }
    val camUri = remember { FileProvider.getUriForFile(ctx, "${ctx.packageName}.fp", camFile) }
    val cam = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) runCatching { src = decode(ctx, camUri) }
    }

    LaunchedEffect(Unit) { shown = true }
    // Live preview: a still frame, or (when an animation is on) a continuous loop.
    LaunchedEffect(src, p, mo.an, mo.speed, mo.playing, mo.busy) {
        if (mo.busy) return@LaunchedEffect
        if (mo.an != Anim.NONE && mo.playing) {
            val per = loopSeconds(mo.speed)
            val t0 = System.nanoTime() - (phHold[0] * per * 1e9f).toLong()
            while (isActive) {
                val phase = (((System.nanoTime() - t0) / 1e9f) / per) % 1f
                val r = withContext(Dispatchers.Default) { render(src, p, 1f, phase, mo.an) }
                res = r.first; txt = r.second; phHold[0] = phase; busy = false
                delay(8)
            }
        } else {
            busy = true
            delay(60)
            val r = withContext(Dispatchers.Default) { render(src, p, 1f, phHold[0], mo.an) }
            res = r.first; txt = r.second; busy = false
        }
    }

    val acc = accent(p)
    val onSave: () -> Unit = {
        scope.launch {
            val ok = withContext(Dispatchers.IO) { save(ctx, render(src, p, 2f, phHold[0], mo.an).first) }
            toast(ctx, if (ok) "Saved to Pictures/AskAsciiImage" else "Save failed")
        }
    }
    val onShare: () -> Unit = {
        scope.launch {
            val b = withContext(Dispatchers.Default) { render(src, p, 2f, phHold[0], mo.an).first }
            share(ctx, b)
        }
    }
    val onCopy: () -> Unit = {
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("ascii", txt))
        toast(ctx, "Text copied")
    }
    val runExport: (Boolean) -> Unit = { video ->
        if (mo.an == Anim.NONE) {
            toast(ctx, "Pick an animation first")
        } else if (!mo.busy) {
            val s0 = src; val p0 = p; val a0 = mo.an; val sp0 = mo.speed; val q0 = mo.q; val fps0 = mo.fps
            mo.busy = true; mo.progress = 0f
            mo.status = if (video) "Creating video" else "Creating GIF"
            mo.job = scope.launch {
                try {
                    val onProg: (Int, Int) -> Unit = { d, t -> mo.progress = d.toFloat() / t }
                    val f = withContext(Dispatchers.Default) {
                        if (video) exportVideo(ctx, s0, p0, a0, sp0, q0, fps0, onProg)
                        else exportGif(ctx, s0, p0, a0, sp0, q0, fps0, onProg)
                    }
                    mo.lastFile = f; mo.lastVideo = video
                    val name = "ascii_" + System.currentTimeMillis() + (if (video) ".mp4" else ".gif")
                    val ok = withContext(Dispatchers.IO) { saveFile(ctx, f, if (video) "video/mp4" else "image/gif", name, video) }
                    val where = if (video) "Movies/AskAsciiImage" else "Pictures/AskAsciiImage"
                    toast(ctx, if (ok) "Saved to $where" else "Save failed")
                } catch (e: CancellationException) {
                    toast(ctx, "Cancelled")
                } catch (e: Throwable) {
                    toast(ctx, if (video) "Video export failed on this device - try GIF" else "Export failed")
                } finally {
                    mo.busy = false
                }
            }
        }
    }
    val onShareLast: () -> Unit = {
        val f = mo.lastFile
        if (f != null && f.exists()) shareFile(ctx, f, if (mo.lastVideo) "video/mp4" else "image/gif")
    }
    val onCancel: () -> Unit = { mo.job?.cancel() }
    val onGallery: () -> Unit = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val onCamera: () -> Unit = { cam.launch(camUri) }
    val onSurprise: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        p = surprise(p)
    }
    val onTab: (Int) -> Unit = { i ->
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (tab == i) {
            tab = -1
        } else {
            tab = i
            lastTab = i
        }
    }
    val setP: (P) -> Unit = { p = it }

    LightHost(Modifier.fillMaxSize()) {
        LiquidBackdrop(
            c1 = glowColor(acc, 0f, 0.80f, 0.95f),
            c2 = glowColor(acc, 55f, 0.70f, 0.62f),
            modifier = Modifier.fillMaxSize()
        )
        val fade by animateFloatAsState(
            targetValue = if (shown) 1f else 0f,
            animationSpec = tween(700),
            label = "intro"
        )
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .padding(horizontal = 14.dp)
                .padding(top = 6.dp, bottom = 10.dp)
                .graphicsLayer { alpha = fade }
        ) {
            val wide = maxWidth > 700.dp
            Column(Modifier.fillMaxSize()) {
                Header(onSave, onShare, onCopy) { showAbout = true }
                Spacer(Modifier.height(12.dp))
                if (wide) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Preview(res, busy, if (mo.busy) mo.status else null, mo.progress, onCancel, onGallery, onCamera, onSurprise, Modifier.weight(1f).fillMaxHeight())
                        Column(Modifier.width(390.dp).fillMaxHeight(), verticalArrangement = Arrangement.Bottom) {
                            AnimatedVisibility(
                                visible = tab >= 0,
                                enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                Column {
                                    Panel(lastTab, p, 420.dp, setP, mo, runExport, onShareLast)
                                    Spacer(Modifier.height(10.dp))
                                }
                            }
                            Dock(tab, onTab)
                        }
                    }
                } else {
                    Preview(res, busy, if (mo.busy) mo.status else null, mo.progress, onCancel, onGallery, onCamera, onSurprise, Modifier.weight(1f).fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    AnimatedVisibility(
                        visible = tab >= 0,
                        enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column {
                            Panel(lastTab, p, 250.dp, setP, mo, runExport, onShareLast)
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                    Dock(tab, onTab)
                }
            }
        }
        BackHandler(enabled = showAbout) { showAbout = false }
        AnimatedVisibility(
            visible = showAbout,
            enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.92f, animationSpec = spring(dampingRatio = 0.75f, stiffness = 400f)),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.96f)
        ) {
            AboutSheet { showAbout = false }
        }
    }
}

// ───────────────────────── Pieces ─────────────────────────

@Composable
fun Header(onSave: () -> Unit, onShare: () -> Unit, onCopy: () -> Unit, onAbout: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "Ascii", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Light,
                fontSize = 38.sp, letterSpacing = (-1).sp
            )
            Text("IMAGE TO TEXT", color = Color.White.copy(0.55f), fontFamily = GeistMono, fontSize = 10.5.sp, letterSpacing = 1.6.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassCircle(onSave, sz = 42.dp) { Icon24(Ic.Save, Color.White) }
            GlassCircle(onShare, sz = 42.dp) { Icon24(Ic.Share, Color.White) }
            GlassCircle(onCopy, sz = 42.dp) { Icon24(Ic.Copy, Color.White) }
            GlassCircle(onAbout, sz = 42.dp) { Icon24(Ic.Info, Color.White) }
        }
    }
}

@Composable
fun ActionPill(ic: Ic, label: String, hot: Boolean = false, onClick: () -> Unit) {
    val fg = if (hot) Color(0xFF0A0B10) else Color.White
    Row(
        Modifier
            .bounceClick(onClick)
            .clip(CircleShape)
            .background(if (hot) Color.White.copy(0.92f) else Color.Transparent)
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon24(ic, fg, 18.dp)
        Text(label, color = fg, fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 12.5.sp)
    }
}

@Composable
fun Preview(
    res: Bitmap?, busy: Boolean, status: String?, progress: Float, onCancel: () -> Unit,
    onGallery: () -> Unit, onCamera: () -> Unit, onSurprise: () -> Unit,
    modifier: Modifier
) {
    var z by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    Box(modifier.glass(RoundedCornerShape(36.dp)).padding(6.dp)) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(30.dp))
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, k, _ ->
                        z = (z * k).coerceIn(1f, 6f)
                        off = if (z == 1f) Offset.Zero else off + pan
                    }
                }
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { z = 1f; off = Offset.Zero }) }
        ) {
            res?.let {
                Image(
                    it.asImageBitmap(), null,
                    Modifier.fillMaxSize().graphicsLayer { scaleX = z; scaleY = z; translationX = off.x; translationY = off.y },
                    contentScale = ContentScale.Fit
                )
            }
            if (busy) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
                    color = Color.White.copy(0.85f), trackColor = Color.Transparent
                )
            }
        }
        if (status != null) {
            Column(
                Modifier.align(Alignment.TopCenter).padding(top = 16.dp).glass(RoundedCornerShape(26.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    status + "  " + (progress * 100f).roundToInt() + "%",
                    color = Color.White, fontFamily = GeistMono, fontSize = 12.sp
                )
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.width(170.dp).height(4.dp).clip(CircleShape),
                    color = Color.White, trackColor = Color.White.copy(0.2f)
                )
                ActionPill(Ic.Spark, "Cancel", onClick = onCancel)
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp).glass(CircleShape).padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            ActionPill(Ic.Gallery, "Gallery", onClick = onGallery)
            ActionPill(Ic.Camera, "Camera", onClick = onCamera)
            ActionPill(Ic.Spark, "Surprise", hot = true, onClick = onSurprise)
        }
    }
}

@Composable
fun <T> ChipGrid(items: List<T>, rows: Int = 2, chip: @Composable (T) -> Unit) {
    val per = (items.size + rows - 1) / rows
    Column(Modifier.horizontalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(per).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { chip(it) } }
        }
    }
}

@Composable
fun Panel(
    tab: Int, p: P, maxH: Dp, set: (P) -> Unit,
    mo: MotionState, onExport: (Boolean) -> Unit, onShareLast: () -> Unit
) {
    val rs = remember(tab) { ScrollState(0) }
    Column(
        Modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(30.dp))
            .heightIn(max = maxH)
            .verticalScroll(rs)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        when (tab) {
            0 -> {
                Cap("Presets")
                ChipGrid(PRE.keys.toList()) { n ->
                    val q = PRE[n]!!.copy(text = p.text, flow = p.flow, keep = p.keep)
                    Chip(n, p == q, Color(accent(q))) { set(q) }
                }
            }
            1 -> {
                Cap("Colour mode")
                ChipGrid(Mode.values().toList(), rows = 1) { m -> Chip(m.label, p.mode == m) { set(p.copy(mode = m)) } }
                Cap("Duotone")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DUOS.forEach { d ->
                        val on = p.mode == Mode.DUO && p.c1 == d.first && p.c2 == d.second
                        Box(
                            Modifier
                                .size(width = 56.dp, height = 34.dp)
                                .bounceClick { set(p.copy(mode = Mode.DUO, c1 = d.first, c2 = d.second)) }
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brush.horizontalGradient(listOf(Color(d.first), Color(d.second))))
                                .border(
                                    if (on) 2.5.dp else 1.dp,
                                    if (on) Color.White else Color.White.copy(0.25f),
                                    RoundedCornerShape(12.dp)
                                )
                        )
                    }
                }
                Cap("Text colour (mono)")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TXT.forEach { c -> Swatch(c, p.mode == Mode.MONO && p.fg == c) { set(p.copy(mode = Mode.MONO, fg = c)) } }
                }
                Cap("Background")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BGS.forEach { c -> Swatch(c, p.bg == c) { set(p.copy(bg = c)) } }
                }
            }
            2 -> {
                Cap("Character set")
                ChipGrid(SETS.keys.toList() + CUSTOM) { n -> Chip(n, p.set == n) { set(p.copy(set = n)) } }
                if (p.set == CUSTOM) {
                    Cap("Your text")
                    GlassField(p.text, "Type letters, words, emoji, symbols...") { set(p.copy(text = it)) }
                    ChipGrid(listOf("LOVE", "\u2661 \u2665 \u2764", "{ } < > / ;", "\u0928\u092E\u0938\u094D\u0924\u0947", "mayurcodes01"), rows = 1) { t ->
                        Chip(t, p.text == t) { set(p.copy(text = t)) }
                    }
                    ToggleRow("Fill the picture with my text", p.flow) { set(p.copy(flow = it)) }
                    ToggleRow("Keep my order (dark to light)", p.keep) { set(p.copy(keep = it)) }
                    Text(
                        if (p.flow) "Your words are repeated across the picture; brightness decides which cells light up."
                        else "Your characters become the shading: they are sorted by how much ink each one has, so any text works.",
                        color = Color.White.copy(0.5f), fontFamily = Geist, fontSize = 11.5.sp
                    )
                }
                GlassSlider("Detail (columns)", p.cols.toFloat(), 30f..260f) { set(p.copy(cols = it.toInt())) }
                ToggleRow("Invert", p.inv) { set(p.copy(inv = it)) }
                ToggleRow("Flip", p.flip) { set(p.copy(flip = it)) }
            }
            3 -> {
                GlassSlider("Brightness", p.br, -100f..100f) { set(p.copy(br = it)) }
                GlassSlider("Contrast", p.ct, -100f..100f) { set(p.copy(ct = it)) }
                GlassSlider("Colour boost", p.sat, -100f..250f) { set(p.copy(sat = it)) }
                GlassSlider("Edge detection", p.edge, 0f..100f) { set(p.copy(edge = it)) }
                GlassSlider("Dither noise", p.dith, 0f..100f) { set(p.copy(dith = it)) }
            }
            5 -> {
                Cap("Animation")
                ChipGrid(Anim.values().toList(), rows = 2) { a -> Chip(a.label, mo.an == a) { mo.an = a; mo.playing = true } }
                if (mo.an == Anim.NONE) {
                    Text(
                        "Pick an animation to see it live, then save it as a GIF or video.",
                        color = Color.White.copy(0.5f), fontFamily = Geist, fontSize = 12.sp
                    )
                } else {
                    GlassSlider("Speed %", mo.speed, 25f..300f) { mo.speed = it }
                    ToggleRow("Playing", mo.playing) { mo.playing = it }
                    Cap("Export size")
                    ChipGrid(ExportQ.values().toList(), rows = 1) { e -> Chip(e.label + " " + e.width, mo.q == e) { mo.q = e } }
                    Cap("Frame rate")
                    ChipGrid(listOf(10, 15, 20, 24), rows = 1) { f -> Chip("$f fps", mo.fps == f) { mo.fps = f } }
                    Text(
                        "One seamless loop: " + "%.1f".format(loopSeconds(mo.speed)) + " s, " + frameCount(mo.speed, mo.fps) + " frames. Video repeats it to about 5 s.",
                        color = Color.White.copy(0.5f), fontFamily = GeistMono, fontSize = 10.5.sp
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WideButton("Create GIF", true, !mo.busy, Modifier.weight(1f)) { onExport(false) }
                        WideButton("Create video", false, !mo.busy, Modifier.weight(1f)) { onExport(true) }
                    }
                    if (mo.lastFile != null) {
                        WideButton(if (mo.lastVideo) "Share last video" else "Share last GIF", false, !mo.busy, Modifier.fillMaxWidth()) { onShareLast() }
                    }
                }
            }
            else -> {
                GlassSlider("Neon glow", p.glow, 0f..15f) { set(p.copy(glow = it)) }
                GlassSlider("Scanlines", p.scan, 0f..80f) { set(p.copy(scan = it)) }
                GlassSlider("Vignette", p.vig, 0f..100f) { set(p.copy(vig = it)) }
            }
        }
    }
}

@Composable
fun Dock(tab: Int, onTab: (Int) -> Unit) {
    val items = listOf("Styles" to Ic.Styles, "Colour" to Ic.Colour, "Chars" to Ic.Chars, "Tune" to Ic.Tune, "FX" to Ic.Fx, "Motion" to Ic.Motion)
    Row(
        Modifier.fillMaxWidth().glass(CircleShape).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items.forEachIndexed { i, item ->
            val on = tab == i
            val bg by animateColorAsState(if (on) Color.White.copy(0.20f) else Color.Transparent, label = "tab")
            val fg = if (on) Color.White else Color.White.copy(0.55f)
            Column(
                Modifier
                    .weight(1f)
                    .bounceClick { onTab(i) }
                    .clip(CircleShape)
                    .background(bg)
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon24(item.second, fg, 22.dp)
                Text(item.first, color = fg, fontFamily = Geist, fontSize = 10.5.sp)
            }
        }
    }
}

@Composable
fun WideButton(text: String, hot: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val fg = if (hot) Color(0xFF0A0B10) else Color.White
    Box(
        modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .bounceClick { if (enabled) onClick() }
            .clip(CircleShape)
            .background(if (hot) Color.White.copy(0.92f) else Color.White.copy(0.10f))
            .border(1.dp, Color.White.copy(if (hot) 0f else 0.2f), CircleShape)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 13.5.sp)
    }
}

@Composable
fun AboutSheet(onClose: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(0.6f)).tap(onClose).systemBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .padding(22.dp)
                .widthIn(max = 430.dp)
                .fillMaxWidth()
                .glass(RoundedCornerShape(34.dp))
                .tap { }
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Ascii", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Light, fontSize = 40.sp, letterSpacing = (-1).sp)
                Text("IMAGE TO TEXT  \u00B7  VERSION 3.0", color = Color.White.copy(0.55f), fontFamily = GeistMono, fontSize = 10.5.sp, letterSpacing = 1.4.sp)
            }
            Text(
                "Turn any photo into text art. Pick a style, type your own characters, add motion, and save it as a PNG, a high-quality GIF or a video.",
                color = Color.White.copy(0.82f), fontFamily = Geist, fontSize = 14.sp, lineHeight = 20.sp
            )
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White.copy(0.08f)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Cap("Made by")
                Text("mayurcodes01", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = 26.sp)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Cap("What's inside")
                Text(
                    "12 styles  \u00B7  your own text as characters  \u00B7  10 animations  \u00B7  GIF and MP4 export  \u00B7  neon glow, scanlines, vignette",
                    color = Color.White.copy(0.72f), fontFamily = Geist, fontSize = 13.sp, lineHeight = 19.sp
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Cap("Credits")
                Text(
                    "Fonts: Geist and Geist Mono (SIL OFL 1.1). Liquid-glass look inspired by sudarshanmg/liquid-glass.",
                    color = Color.White.copy(0.55f), fontFamily = Geist, fontSize = 12.sp, lineHeight = 17.sp
                )
            }
            WideButton("Close", true, true, Modifier.fillMaxWidth()) { onClose() }
        }
    }
}
