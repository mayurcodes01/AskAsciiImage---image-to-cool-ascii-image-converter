package com.askascii.image

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** Output size presets for GIF / video (width in pixels). */
enum class ExportQ(val label: String, val width: Int) {
    STD("Standard", 640), HIGH("High", 960), ULTRA("Ultra", 1280)
}

/** Length of one seamless loop, in seconds (speed is in percent, 100 = 4 s per loop). */
fun loopSeconds(speed: Float): Float = 4f / (speed / 100f)

fun frameCount(speed: Float, fps: Int): Int = (loopSeconds(speed) * fps).roundToInt().coerceIn(8, 240)

/** Picks an output scale so the picture is about [targetW] wide but never absurdly large. */
fun fitScale(src: Bitmap, p: P, targetW: Int, maxPx: Int): Float {
    val rows = rowsFor(src, p.cols)
    var sc = (targetW / (p.cols * 6f)).coerceAtMost(8f)
    while (sc > 0.3f) {
        val w = p.cols * 6f * sc; val h = rows * 10f * sc
        if (w * h <= maxPx && max(w, h) <= 1920f) break
        sc *= 0.93f
    }
    return max(0.3f, sc)
}

// ───────────────────────── GIF encoder ─────────────────────────
// Every frame gets its own 256-colour palette (median cut, palette entries are the exact average of the
// pixels they stand for), then LZW. No dependencies.

class GifWriter(private val os: OutputStream, private val w: Int, private val h: Int) {
    private val px = IntArray(w * h)
    private val idx = ByteArray(w * h)
    private val hist = IntArray(32768)
    private val sr = IntArray(32768)
    private val sg = IntArray(32768)
    private val sb = IntArray(32768)
    private val keys = IntArray(32768)
    private val bin2pal = IntArray(32768)
    private val bs = IntArray(256)
    private val be = IntArray(256)
    private val score = LongArray(256)
    private val chan = IntArray(256)
    private val pal = ByteArray(768)
    private val hk = IntArray(HSIZE)
    private val hv = IntArray(HSIZE)
    private var acc = 0
    private var nacc = 0
    private val blk = ByteArray(255)
    private var nblk = 0

    init {
        os.write("GIF89a".toByteArray(Charsets.US_ASCII))
        w16(w); w16(h)
        os.write(0x70); os.write(0); os.write(0)
        // loop forever
        os.write(0x21); os.write(0xFF); os.write(11)
        os.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        os.write(3); os.write(1); os.write(0); os.write(0); os.write(0)
    }

    private fun w16(v: Int) { os.write(v and 255); os.write((v shr 8) and 255) }

    fun frame(b: Bitmap, delayCs: Int) {
        b.getPixels(px, 0, w, 0, 0, w, h)
        quantize()
        os.write(0x21); os.write(0xF9); os.write(4); os.write(0x04); w16(delayCs); os.write(0); os.write(0)
        os.write(0x2C); w16(0); w16(0); w16(w); w16(h); os.write(0x87)
        os.write(pal)
        lzw()
    }

    fun finish() { os.write(0x3B); os.flush() }

    // ---- colour quantisation ----

    private fun stat(b: Int) {
        var rmin = 31; var rmax = 0; var gmin = 31; var gmax = 0; var bmin = 31; var bmax = 0
        var pop = 0L
        for (j in bs[b] until be[b]) {
            val k = keys[j]
            val r = k shr 10; val g = (k shr 5) and 31; val bl = k and 31
            if (r < rmin) rmin = r
            if (r > rmax) rmax = r
            if (g < gmin) gmin = g
            if (g > gmax) gmax = g
            if (bl < bmin) bmin = bl
            if (bl > bmax) bmax = bl
            pop += hist[k]
        }
        val rr = rmax - rmin; val gg = gmax - gmin; val bb = bmax - bmin
        var c = 0; var rg = rr
        if (gg > rg) { rg = gg; c = 1 }
        if (bb > rg) { rg = bb; c = 2 }
        chan[b] = c
        score[b] = if (be[b] - bs[b] < 2) 0L else rg.toLong() * pop
    }

    private fun split(b: Int, nbIndex: Int) {
        val lo = bs[b]; val hi = be[b]; val n = hi - lo; val ch = chan[b]
        val tmp = IntArray(n)
        for (j in 0 until n) {
            val k = keys[lo + j]
            val v = if (ch == 0) k shr 10 else if (ch == 1) (k shr 5) and 31 else k and 31
            tmp[j] = (v shl 15) or k
        }
        java.util.Arrays.sort(tmp)
        var total = 0L
        for (j in 0 until n) { val k = tmp[j] and 0x7FFF; keys[lo + j] = k; total += hist[k] }
        var run = 0L; var cut = n / 2
        for (j in 0 until n - 1) {
            run += hist[keys[lo + j]]
            if (run * 2 >= total) { cut = j + 1; break }
        }
        cut = cut.coerceIn(1, n - 1)
        bs[nbIndex] = lo + cut; be[nbIndex] = hi; be[b] = lo + cut
        stat(b); stat(nbIndex)
    }

    private fun quantize() {
        java.util.Arrays.fill(hist, 0); java.util.Arrays.fill(sr, 0); java.util.Arrays.fill(sg, 0); java.util.Arrays.fill(sb, 0)
        for (c in px) {
            val k = (((c shr 19) and 31) shl 10) or (((c shr 11) and 31) shl 5) or ((c shr 3) and 31)
            hist[k]++
            sr[k] += (c shr 16) and 255; sg[k] += (c shr 8) and 255; sb[k] += c and 255
        }
        var m = 0
        for (k in 0 until 32768) if (hist[k] > 0) { keys[m] = k; m++ }
        var nb = 1
        bs[0] = 0; be[0] = m; stat(0)
        while (nb < 256) {
            var best = -1; var bsc = 0L
            for (b in 0 until nb) if (score[b] > bsc) { bsc = score[b]; best = b }
            if (best < 0) break
            split(best, nb); nb++
        }
        java.util.Arrays.fill(pal, 0.toByte())
        for (b in 0 until nb) {
            var pr = 0L; var pg = 0L; var pb = 0L; var pop = 0L
            for (j in bs[b] until be[b]) {
                val k = keys[j]
                pr += sr[k]; pg += sg[k]; pb += sb[k]; pop += hist[k]
                bin2pal[k] = b
            }
            if (pop > 0) {
                pal[b * 3] = (pr / pop).toInt().toByte()
                pal[b * 3 + 1] = (pg / pop).toInt().toByte()
                pal[b * 3 + 2] = (pb / pop).toInt().toByte()
            }
        }
        for (i in px.indices) {
            val c = px[i]
            val k = (((c shr 19) and 31) shl 10) or (((c shr 11) and 31) shl 5) or ((c shr 3) and 31)
            idx[i] = bin2pal[k].toByte()
        }
    }

    // ---- LZW ----

    private fun pushByte(b: Int) { blk[nblk] = b.toByte(); nblk++; if (nblk == 255) flushBlock() }
    private fun flushBlock() { if (nblk > 0) { os.write(nblk); os.write(blk, 0, nblk); nblk = 0 } }
    private fun emit(code: Int, size: Int) {
        acc = acc or (code shl nacc); nacc += size
        while (nacc >= 8) { pushByte(acc and 255); acc = acc ushr 8; nacc -= 8 }
    }

    private fun lzw() {
        val clear = 256; val eoi = 257
        os.write(8)
        nblk = 0; acc = 0; nacc = 0
        java.util.Arrays.fill(hk, -1)
        var size = 9; var next = 258
        emit(clear, size)
        var prefix = idx[0].toInt() and 255
        for (i in 1 until idx.size) {
            val c = idx[i].toInt() and 255
            val key = (prefix shl 8) or c
            var hh = key % HSIZE
            while (true) {
                val kk = hk[hh]
                if (kk == key) { prefix = hv[hh]; break }
                if (kk == -1) {
                    emit(prefix, size)
                    if (next < 4096) {
                        hk[hh] = key; hv[hh] = next
                        if (next == (1 shl size) && size < 12) size++
                        next++
                    } else {
                        emit(clear, size)
                        java.util.Arrays.fill(hk, -1)
                        size = 9; next = 258
                    }
                    prefix = c
                    break
                }
                hh++; if (hh == HSIZE) hh = 0
            }
        }
        emit(prefix, size); emit(eoi, size)
        if (nacc > 0) pushByte(acc and 255)
        flushBlock()
        os.write(0)
    }

    companion object { private const val HSIZE = 8209 }
}

/** Renders one seamless loop of the animation into a GIF. Returns the file (in the cache folder). */
suspend fun exportGif(
    ctx: Context, src: Bitmap, p: P, an: Anim, speed: Float, q: ExportQ, fps: Int,
    onProgress: (Int, Int) -> Unit
): File {
    val frames = frameCount(speed, fps)
    val delayCs = (100f / fps).roundToInt().coerceAtLeast(2)
    val sc = fitScale(src, p, q.width, 1_700_000)
    val f = File(ctx.cacheDir, "ascii_motion.gif")
    if (f.exists()) f.delete()
    BufferedOutputStream(FileOutputStream(f), 1 shl 16).use { os ->
        var gw: GifWriter? = null
        for (k in 0 until frames) {
            currentCoroutineContext().ensureActive()
            val bmp = render(src, p, sc, k / frames.toFloat(), an).first
            if (gw == null) gw = GifWriter(os, bmp.width, bmp.height)
            gw.frame(bmp, delayCs)
            bmp.recycle()
            onProgress(k + 1, frames)
        }
        gw?.finish()
    }
    return f
}

// ───────────────────────── MP4 (H.264) encoder ─────────────────────────

private fun fillYuv(img: Image, argb: IntArray, w: Int, h: Int) {
    val pl = img.planes
    val yb = pl[0].buffer; val ub = pl[1].buffer; val vb = pl[2].buffer
    val yr = pl[0].rowStride; val yp = pl[0].pixelStride
    val ur = pl[1].rowStride; val up = pl[1].pixelStride
    val vr = pl[2].rowStride; val vp = pl[2].pixelStride
    for (y in 0 until h) {
        val o = y * w; val yo = y * yr
        for (x in 0 until w) {
            val c = argb[o + x]
            val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
            yb.put(yo + x * yp, (((47 * r + 157 * g + 16 * b + 128) shr 8) + 16).toByte())
        }
    }
    for (y in 0 until h / 2) {
        for (x in 0 until w / 2) {
            val i0 = (2 * y) * w + 2 * x
            val c0 = argb[i0]; val c1 = argb[i0 + 1]; val c2 = argb[i0 + w]; val c3 = argb[i0 + w + 1]
            val r = (((c0 shr 16) and 255) + ((c1 shr 16) and 255) + ((c2 shr 16) and 255) + ((c3 shr 16) and 255)) shr 2
            val g = (((c0 shr 8) and 255) + ((c1 shr 8) and 255) + ((c2 shr 8) and 255) + ((c3 shr 8) and 255)) shr 2
            val b = ((c0 and 255) + (c1 and 255) + (c2 and 255) + (c3 and 255)) shr 2
            val u = (((-26 * r - 87 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
            val v = (((112 * r - 102 * g - 10 * b + 128) shr 8) + 128).coerceIn(0, 255)
            ub.put(y * ur + x * up, u.toByte())
            vb.put(y * vr + x * vp, v.toByte())
        }
    }
}

/** Renders the loop a few times (about 5 s or more) into an H.264 MP4. */
suspend fun exportVideo(
    ctx: Context, src: Bitmap, p: P, an: Anim, speed: Float, q: ExportQ, fps: Int,
    onProgress: (Int, Int) -> Unit
): File {
    val per = loopSeconds(speed)
    val cycle = frameCount(speed, fps)
    val reps = ceil(5f / per).toInt().coerceIn(1, 4)
    val total = cycle * reps
    val sc = fitScale(src, p, q.width, 2_000_000)
    val first = render(src, p, sc, 0f, an).first
    val W = (first.width + 15) / 16 * 16
    val H = (first.height + 15) / 16 * 16
    val pad = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
    val pc = Canvas(pad)
    val argb = IntArray(W * H)

    val file = File(ctx.cacheDir, "ascii_motion.mp4")
    if (file.exists()) file.delete()

    val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, W, H)
    fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
    fmt.setInteger(MediaFormat.KEY_BIT_RATE, (W.toLong() * H * fps * 0.22).toLong().coerceIn(2_000_000L, 40_000_000L).toInt())
    fmt.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
    fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    fmt.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
    fmt.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)

    val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var track = -1
    var started = false
    val info = MediaCodec.BufferInfo()

    fun drain(eos: Boolean) {
        var tries = 0
        while (true) {
            val oi = enc.dequeueOutputBuffer(info, if (eos) 10_000L else 0L)
            if (oi == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!eos) return
                tries++
                if (tries > 3000) throw IllegalStateException("Video encoder did not finish")
            } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(enc.outputFormat)
                muxer.start()
                started = true
            } else if (oi >= 0) {
                val buf = enc.getOutputBuffer(oi)
                if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0
                if (info.size > 0 && started && buf != null) {
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    muxer.writeSampleData(track, buf, info)
                }
                enc.releaseOutputBuffer(oi, false)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
            }
        }
    }

    try {
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        for (k in 0 until total) {
            currentCoroutineContext().ensureActive()
            val frame = if (k == 0) first else render(src, p, sc, (k % cycle) / cycle.toFloat(), an).first
            pc.drawColor(p.bg)
            pc.drawBitmap(frame, (W - frame.width) / 2f, (H - frame.height) / 2f, null)
            if (frame !== first) frame.recycle()
            pad.getPixels(argb, 0, W, 0, 0, W, H)
            var ii = enc.dequeueInputBuffer(10_000L)
            var guard = 0
            while (ii < 0) {
                drain(false)
                ii = enc.dequeueInputBuffer(10_000L)
                guard++
                if (guard > 2000) throw IllegalStateException("Video encoder stalled")
            }
            val img = enc.getInputImage(ii) ?: throw IllegalStateException("Encoder gave no input image")
            fillYuv(img, argb, W, H)
            enc.queueInputBuffer(ii, 0, W * H * 3 / 2, k * 1_000_000L / fps, 0)
            drain(false)
            onProgress(k + 1, total)
        }
        var ei = enc.dequeueInputBuffer(10_000L)
        var guard2 = 0
        while (ei < 0) {
            drain(false)
            ei = enc.dequeueInputBuffer(10_000L)
            guard2++
            if (guard2 > 2000) throw IllegalStateException("Video encoder stalled")
        }
        enc.queueInputBuffer(ei, 0, 0, total * 1_000_000L / fps, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        drain(true)
    } finally {
        try { enc.stop() } catch (_: Throwable) {}
        try { enc.release() } catch (_: Throwable) {}
        try { if (started) muxer.stop() } catch (_: Throwable) {}
        try { muxer.release() } catch (_: Throwable) {}
        pad.recycle()
    }
    return file
}

// ───────────────────────── Save / share ─────────────────────────

fun saveFile(c: Context, f: File, mime: String, name: String, video: Boolean): Boolean {
    val v = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, if (video) "Movies/AskAsciiImage" else "Pictures/AskAsciiImage")
    }
    val col = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val u = c.contentResolver.insert(col, v) ?: return false
    c.contentResolver.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } }
    return true
}

fun shareFile(c: Context, f: File, mime: String) {
    val u = FileProvider.getUriForFile(c, "${c.packageName}.fp", f)
    c.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = mime; putExtra(Intent.EXTRA_STREAM, u); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Share"
        )
    )
}
