package com.askascii.image

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AC
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import kotlin.math.*
import kotlin.random.Random

enum class Mode(val label: String) { COLOR("Colour"), GRAY("Gray"), DUO("Duotone"), RAIN("Rainbow"), MATRIX("Matrix"), MONO("Mono") }

/** Motion effects. Every one is periodic in the phase 0..1, so exported GIFs / videos loop seamlessly. */
enum class Anim(val label: String) {
    NONE("Off"), WAVE("Wave"), RIPPLE("Ripple"), PULSE("Pulse"), SWEEP("Sweep"), DROPS("Rain"),
    GLITCH("Glitch"), TWINKLE("Twinkle"), HUE("Colour cycle"), SCROLL("Scroll")
}

const val CUSTOM = "Custom"

val SETS = linkedMapOf(
    "Classic" to " .:-=+*#%@",
    "Detailed" to " .'`^\",:;Il!i><~+_-?][}{1)(|\\/tfjrxnuvczXYUJCLQ0OZmwqpdbkhao*#MW&8%B@\$",
    "Blocks" to " ░▒▓█", "Dots" to " .·oO0@", "Binary" to "01",
    "Kana" to " ｰｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾁﾂﾃﾄﾅﾆﾇﾈﾉ", "Symbols" to " ·•○◎●◉", "Hash" to " #"
)

data class P(
    val mode: Mode = Mode.COLOR, val set: String = "Classic", val cols: Int = 120,
    val br: Float = 0f, val ct: Float = 10f, val sat: Float = 30f, val edge: Float = 0f, val dith: Float = 0f,
    val glow: Float = 0f, val scan: Float = 0f, val vig: Float = 0f, val inv: Boolean = false, val flip: Boolean = false,
    val bg: Int = 0xFF090A10.toInt(), val fg: Int = 0xFF33FF88.toInt(), val c1: Int = 0xFF1B1464.toInt(), val c2: Int = 0xFFFF9FF3.toInt(),
    // custom text: the characters you typed (used when set == CUSTOM)
    val text: String = "", val flow: Boolean = false, val keep: Boolean = false
)

fun h(v: Long) = v.toInt()
val PRE = linkedMapOf(
    "Classic" to P(),
    "Cyberpunk" to P(Mode.DUO, "Detailed", 130, ct = 30f, sat = 80f, edge = 20f, glow = 6f, scan = 35f, bg = h(0xFF07000F), c1 = h(0xFF12002E), c2 = h(0xFF00F5FF)),
    "Matrix" to P(Mode.MATRIX, "Kana", 140, ct = 35f, glow = 5f, bg = h(0xFF000000)),
    "Amber CRT" to P(Mode.MONO, "Classic", 110, glow = 5f, scan = 55f, vig = 60f, bg = h(0xFF140A00), fg = h(0xFFFFB000)),
    "Blueprint" to P(Mode.MONO, "Symbols", 130, ct = 30f, edge = 55f, bg = h(0xFF0B3D91), fg = h(0xFFCFE8FF)),
    "Newspaper" to P(Mode.MONO, "Dots", 150, ct = 45f, dith = 35f, bg = h(0xFFF1EAD8), fg = h(0xFF111111)),
    "Sunset" to P(Mode.DUO, "Blocks", 100, sat = 100f, bg = h(0xFF150820), c1 = h(0xFF2B0A3D), c2 = h(0xFFFFB347)),
    "Rainbow" to P(Mode.RAIN, "Hash", 130, sat = 120f, glow = 3f, bg = h(0xFF000000)),
    "Vaporwave" to P(Mode.DUO, "Blocks", 90, glow = 4f, scan = 30f, bg = h(0xFF1A0F3D), c1 = h(0xFFFF5FD2), c2 = h(0xFF5FF3FF)),
    "Sketch" to P(Mode.MONO, "Detailed", 180, ct = 40f, edge = 85f, inv = true, bg = h(0xFFFAFAFA), fg = h(0xFF222222)),
    "Pop Colour" to P(Mode.COLOR, "Blocks", 90, ct = 30f, sat = 200f),
    "Noir" to P(Mode.GRAY, "Detailed", 170, ct = 50f, vig = 70f, bg = h(0xFF000000))
)
val BGS = listOf(0xFF000000, 0xFF090A10, 0xFF0B3D91, 0xFF1A0F3D, 0xFF140A00, 0xFFF1EAD8, 0xFFFFFFFF).map(::h)
val TXT = listOf(0xFF33FF88, 0xFFFFB000, 0xFF00F5FF, 0xFFFF5FD2, 0xFFFFFFFF, 0xFF111111).map(::h)
val DUOS = listOf(0xFF1B1464 to 0xFFFF9FF3, 0xFF12002E to 0xFF00F5FF, 0xFF2B0A3D to 0xFFFFB347, 0xFF0F380F to 0xFF9BBC0F, 0xFF3A0000 to 0xFFFFD1A0).map { h(it.first) to h(it.second) }

fun mix(a: Int, b: Int, t: Float) = AC.rgb(
    (AC.red(a) + (AC.red(b) - AC.red(a)) * t).toInt(), (AC.green(a) + (AC.green(b) - AC.green(a)) * t).toInt(), (AC.blue(a) + (AC.blue(b) - AC.blue(a)) * t).toInt())

fun surprise(cur: P): P {
    val d = DUOS.random(); val z = 0f
    return PRE.values.random().copy(
        mode = Mode.values().random(), set = SETS.keys.random(), cols = (80..180).random(), c1 = d.first, c2 = d.second,
        fg = TXT.random(), bg = BGS.random(), ct = (0..50).random().toFloat(), sat = (0..200).random().toFloat(),
        edge = listOf(z, z, (20..80).random().toFloat()).random(), glow = listOf(z, z, (3..9).random().toFloat()).random(),
        scan = listOf(z, z, (20..60).random().toFloat()).random(), vig = listOf(z, (20..70).random().toFloat()).random(),
        dith = listOf(z, z, (10..50).random().toFloat()).random(), inv = Random.nextFloat() < .2f,
        text = cur.text, flow = cur.flow, keep = cur.keep)
}

// ───────────────────────── Characters (incl. your own text) ─────────────────────────

/** Splits into whole code points, so emoji and other non-BMP symbols survive. */
fun glyphs(s: String): List<String> {
    val out = ArrayList<String>(s.length)
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i); val n = Character.charCount(cp)
        out.add(s.substring(i, i + n)); i += n
    }
    return out
}

private val rampCache = HashMap<String, List<String>>()

/** How much ink a glyph really puts on screen (used to sort your characters dark -> light). */
private fun inkOf(g: String, pt: Paint, bmp: Bitmap, cv: Canvas, buf: IntArray): Int {
    bmp.eraseColor(0)
    cv.drawText(g, 6f, 40f, pt)
    bmp.getPixels(buf, 0, 56, 0, 0, 56, 56)
    var s = 0
    for (c in buf) s += (c ushr 24)
    return s
}

fun customRamp(text: String, keep: Boolean): List<String> {
    val key = (if (keep) "k:" else "s:") + text
    synchronized(rampCache) { rampCache[key]?.let { return it } }
    val clean = glyphs(text.filter { it >= ' ' })
    val ramp: List<String> = if (keep) {
        if (clean.isEmpty()) glyphs(SETS["Classic"]!!) else clean
    } else {
        val body = clean.filter { it.isNotBlank() }.distinct()
        if (body.isEmpty()) glyphs(SETS["Classic"]!!) else {
            val bmp = Bitmap.createBitmap(56, 56, Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp); val buf = IntArray(56 * 56)
            val pt = Paint(Paint.ANTI_ALIAS_FLAG); pt.typeface = Typeface.MONOSPACE; pt.textSize = 44f; pt.color = AC.WHITE
            val sorted = body.sortedBy { inkOf(it, pt, bmp, cv, buf) }
            bmp.recycle()
            listOf(" ") + sorted
        }
    }
    synchronized(rampCache) { rampCache[key] = ramp }
    return ramp
}

fun rampOf(p: P): List<String> {
    if (p.set == CUSTOM) return customRamp(p.text, p.keep)
    val key = "p:" + p.set
    synchronized(rampCache) { rampCache[key]?.let { return it } }
    val r = glyphs(SETS[p.set] ?: SETS["Classic"]!!)
    synchronized(rampCache) { rampCache[key] = r }
    return r
}

// ───────────────────────── Rendering ─────────────────────────

/** Deterministic 0..1 noise from two ints (so animation frames are repeatable and loop perfectly). */
fun hash(a: Int, b: Int = 0): Float {
    var x = a * 374761393 + b * 668265263
    x = (x xor (x ushr 13)) * 1274126177
    x = x xor (x ushr 16)
    return (x and 0xFFFF) / 65535f
}

fun hueShift(c: Int, deg: Float, hsv: FloatArray): Int {
    AC.colorToHSV(c, hsv)
    hsv[0] = (hsv[0] + deg) % 360f
    if (hsv[1] < .25f) hsv[1] = .6f   // grays / white would never visibly change otherwise
    if (hsv[2] < .35f) hsv[2] = .35f
    return AC.HSVToColor(hsv)
}

fun rowsFor(src: Bitmap, cols: Int) = max(1, (cols * src.height.toFloat() / src.width * 0.6f).roundToInt())

private val pxLock = Any()
private var cSrc: Bitmap? = null
private var cCols = 0
private var cRows = 0
private var cPx: IntArray? = null

private fun scaledPixels(src: Bitmap, cols: Int, rows: Int): IntArray {
    synchronized(pxLock) {
        val k = cPx
        if (k != null && cSrc === src && cCols == cols && cRows == rows) return k
        val px = IntArray(cols * rows)
        Bitmap.createScaledBitmap(src, cols, rows, true).getPixels(px, 0, cols, 0, 0, cols, rows)
        cSrc = src; cCols = cols; cRows = rows; cPx = px
        return px
    }
}

/**
 * sc = output scale (1f = 6 px per character column). ph = animation phase 0..1 (one full loop), an = effect.
 */
fun render(src: Bitmap, p: P, sc: Float, ph: Float = 0f, an: Anim = Anim.NONE): Pair<Bitmap, String> {
    val fs = 10f * sc; val cw = fs * .6f; val cols = p.cols
    val rows = rowsFor(src, cols)
    val px = scaledPixels(src, cols, rows)
    val n = cols * rows
    val R = FloatArray(n); val G = FloatArray(n); val B = FloatArray(n); val L = FloatArray(n)
    val SRC = IntArray(n); val DIM = FloatArray(n); val HI = FloatArray(n)
    val f = (259f * (p.ct + 255f)) / (255f * (259f - p.ct)); val sa = 1f + p.sat / 100f; val br = p.br * 2.55f
    fun cl(v: Float) = v.coerceIn(0f, 255f)

    val a = ph * 2f * PI.toFloat()
    val tk16 = (ph * 16f).toInt(); val tk12 = (ph * 12f).toInt()
    val glitchOn = an == Anim.GLITCH && hash(tk16, 99) < .6f
    val tail = max(6f, rows * .55f); val span = rows + tail

    for (y in 0 until rows) {
        var shift = 0
        when (an) {
            Anim.WAVE -> { shift = (sin(y * .22f + a) * cols * .035f).roundToInt() }
            Anim.SCROLL -> { shift = (ph * cols).roundToInt() }
            Anim.GLITCH -> { if (glitchOn && hash(y, tk16) < .1f) shift = ((hash(y, tk16 + 7) - .5f) * cols * .3f).roundToInt() }
            else -> {}
        }
        for (x in 0 until cols) {
            val i = y * cols + x
            var sx = x + shift; var sy = y
            if (an == Anim.RIPPLE) {
                val dx = (x - cols / 2f) * .6f; val dy = y - rows / 2f
                val dist = hypot(dx, dy).coerceAtLeast(1f)
                val disp = sin(dist * .5f - a) * 2.4f
                sx += (dx / dist * disp / .6f).roundToInt(); sy += (dy / dist * disp).roundToInt()
            }
            sx = if (an == Anim.SCROLL) ((sx % cols) + cols) % cols else sx.coerceIn(0, cols - 1)
            sy = sy.coerceIn(0, rows - 1)
            SRC[i] = sy * cols + sx
            val q = px[sy * cols + (if (p.flip) cols - 1 - sx else sx)]
            var r = f * (AC.red(q) - 128) + 128 + br; var g = f * (AC.green(q) - 128) + 128 + br; var b = f * (AC.blue(q) - 128) + 128 + br
            val l0 = .299f * r + .587f * g + .114f * b
            r = cl(l0 + (r - l0) * sa); g = cl(l0 + (g - l0) * sa); b = cl(l0 + (b - l0) * sa)

            var lm = 1f; var lb = 0f; var d = 1f; var hi = 0f
            when (an) {
                Anim.PULSE -> { d = .45f + .55f * (.5f + .5f * sin(a)); lm = d }
                Anim.SWEEP -> {
                    val band = ph * (rows + 24f) - 12f; val dd = (y - band) / 4.5f
                    hi = exp(-dd * dd) * .85f; lb = hi * .5f
                }
                Anim.DROPS -> {
                    val spd = 1 + (hash(x, 5) * 2f).toInt().coerceAtMost(1)
                    val head = (ph * spd * span + hash(x, 11) * span) % span
                    val dd = head - y
                    val bb = if (dd >= 0f && dd <= tail) (1f - dd / tail).pow(1.4f) else 0f
                    d = .1f + .9f * bb; lm = .3f + .7f * bb
                    if (dd >= 0f && dd <= 1.2f) { hi = .55f; lb = .35f }
                }
                Anim.TWINKLE -> {
                    if (hash(i, tk12) < .09f) { hi = .65f; lb = (hash(i, tk12 + 31) - .25f) * .7f }
                }
                else -> {}
            }
            R[i] = r; G[i] = g; B[i] = b
            L[i] = ((.299f * r + .587f * g + .114f * b) / 255f * lm + lb).coerceIn(0f, 1f)
            DIM[i] = d; HI[i] = hi
        }
    }
    if (p.edge > 0) {
        val e = p.edge / 100f; val E = FloatArray(n)
        for (y in 1 until rows - 1) for (x in 1 until cols - 1) {
            val i = y * cols + x
            val gx = L[i - cols + 1] + 2 * L[i + 1] + L[i + cols + 1] - L[i - cols - 1] - 2 * L[i - 1] - L[i + cols - 1]
            val gy = L[i + cols - 1] + 2 * L[i + cols] + L[i + cols + 1] - L[i - cols - 1] - 2 * L[i - cols] - L[i - cols + 1]
            E[i] = min(1f, hypot(gx, gy) * 1.5f)
        }
        for (i in 0 until n) L[i] = L[i] * (1 - e) + E[i] * e
    }

    val s0 = rampOf(p); val s = if (p.inv) s0.reversed() else s0
    val flowG: List<String>? =
        if (p.set == CUSTOM && p.flow) glyphs(p.text.filter { it > ' ' }).takeIf { it.isNotEmpty() } else null
    val pool = flowG ?: s

    val out = Bitmap.createBitmap(max(1, (cols * cw).toInt()), max(1, (rows * fs).toInt()), Bitmap.Config.ARGB_8888)
    val cv = Canvas(out); cv.drawColor(p.bg)
    val pt = Paint(Paint.ANTI_ALIAS_FLAG); pt.typeface = Typeface.MONOSPACE; pt.textSize = fs
    val hsv = FloatArray(3)
    val sb = StringBuilder()
    for (y in 0 until rows) {
        val ln = StringBuilder()
        for (x in 0 until cols) {
            val i = y * cols + x; var l = L[i]
            if (p.dith > 0) l += (hash(i, 777) - .5f) * p.dith / 100f
            l = l.coerceIn(0f, 1f)
            var ch: String
            if (flowG != null) {
                if (p.inv) l = 1f - l
                ch = if (l < .07f) " " else flowG[SRC[i] % flowG.size]
            } else {
                ch = s[Math.round(l * (s.size - 1))]
            }
            if (glitchOn && hash(i, tk16 + 3) < .025f) ch = pool[(hash(i, tk16 + 5) * .999f * pool.size).toInt()]
            ln.append(ch); if (ch.isBlank()) continue
            var col = when (p.mode) {
                Mode.COLOR -> AC.rgb(R[i].toInt(), G[i].toInt(), B[i].toInt())
                Mode.GRAY -> { val v = (50 + l * 205).toInt(); AC.rgb(v, v, v) }
                Mode.DUO -> mix(p.c1, p.c2, l)
                Mode.RAIN -> AC.HSVToColor(floatArrayOf((x * 300f / cols + y * 60f / rows) % 360f, .85f, .55f + .45f * l))
                Mode.MATRIX -> AC.rgb((l * 80).toInt(), (70 + l * 185).toInt(), (l * 100).toInt())
                Mode.MONO -> p.fg
            }
            if (an == Anim.HUE) col = hueShift(col, ph * 360f, hsv)
            val dm = (DIM[i] * (if (flowG != null) .35f + .65f * l else 1f)).coerceIn(0f, 1f)
            if (dm < .999f) col = mix(p.bg, col, dm)
            if (HI[i] > 0f) col = mix(col, AC.WHITE, HI[i].coerceIn(0f, 1f))
            pt.color = col
            if (p.glow > 0) pt.setShadowLayer(p.glow * sc, 0f, 0f, col)
            cv.drawText(ch, x * cw, y * fs + fs * .82f, pt)
        }
        sb.appendLine(ln.toString().trimEnd())
    }
    pt.clearShadowLayer(); val w = out.width.toFloat(); val hh = out.height.toFloat()
    if (p.scan > 0) { pt.color = AC.argb((p.scan * 2.55f).toInt(), 0, 0, 0); var y = 0f; while (y < hh) { cv.drawRect(0f, y, w, y + sc, pt); y += 3f * sc } }
    if (p.vig > 0) {
        pt.shader = RadialGradient(w / 2, hh / 2, hypot(w, hh) / 2, intArrayOf(0, 0, AC.argb((p.vig * 2.55f).toInt(), 0, 0, 0)), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, w, hh, pt)
    }
    return out to sb.toString()
}

fun decode(c: Context, u: Uri): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, u)) { d, i, _ ->
    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    val m = max(i.size.width, i.size.height)
    if (m > 1200) { val k = 1200f / m; d.setTargetSize((i.size.width * k).toInt(), (i.size.height * k).toInt()) }
}

fun sample(): Bitmap {
    val b = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = android.graphics.LinearGradient(0f, 0f, 640f, 480f, intArrayOf(h(0xFFFF6B6B), h(0xFF7B4DFF), h(0xFF00D2FF)), null, Shader.TileMode.CLAMP); c.drawPaint(p)
    p.shader = RadialGradient(260f, 200f, 170f, intArrayOf(AC.WHITE, h(0xFFFFD34D), h(0xFFFF4D8D)), floatArrayOf(0f, .6f, 1f), Shader.TileMode.CLAMP); c.drawCircle(320f, 240f, 170f, p)
    p.shader = null; p.color = AC.WHITE; p.style = Paint.Style.STROKE; p.strokeWidth = 14f; c.drawOval(60f, 180f, 580f, 300f, p)
    return b
}

fun toast(c: Context, m: String) = Toast.makeText(c, m, Toast.LENGTH_SHORT).show()

fun save(c: Context, b: Bitmap): Boolean {
    val v = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "ascii_${System.currentTimeMillis()}.png"); put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AskAsciiImage")
    }
    val u = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
    c.contentResolver.openOutputStream(u)?.use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; return true
}

fun share(c: Context, b: Bitmap) {
    val f = File(c.cacheDir, "share.png"); f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val u = FileProvider.getUriForFile(c, "${c.packageName}.fp", f)
    c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "image/png"; putExtra(Intent.EXTRA_STREAM, u); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, "Share ASCII art"))
}

