package app.sucher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import java.util.Calendar
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Photo processing: looks, adjustments, effects and frames. Runs on a worker thread. */
object Proc {
    private var noiseKey = ""
    private var noiseArr = FloatArray(0)

    private fun luts(p: Params): Array<IntArray> {
        val out = Array(3) { IntArray(256) }
        val e = 2f.pow(p.exp)
        val mul = floatArrayOf(1f + p.warm * 0.12f, 1f, 1f - p.warm * 0.12f)
        for (c in 0 until 3) {
            for (i in 0 until 256) {
                var v = i / 255f * e * mul[c]
                if (p.sh != 0f) {
                    val t = 1f - min(1f, v)
                    v += p.sh * 0.32f * t * t * t
                }
                if (p.hi != 0f) {
                    val t = v.coerceIn(0f, 1f)
                    v += p.hi * 0.3f * t * t * t
                }
                v = v.coerceIn(0f, 1f)
                if (p.con != 0f) {
                    val s = v * v * (3f - 2f * v)
                    v = (v + 2f * p.con * (s - v)).coerceIn(0f, 1f)
                }
                v += p.shT[c] * (1f - v) * (1f - v) + p.hiT[c] * v * v
                v = p.fade * 0.16f + v * (1f - p.fade * 0.24f)
                out[c][i] = (v * 255f).roundToInt().coerceIn(0, 255)
            }
        }
        return out
    }

    @Synchronized
    private fun noise(n: Int, key: String): FloatArray {
        if (key == noiseKey && noiseArr.size == n) return noiseArr
        val a = FloatArray(n)
        var s = 0x2545F491
        for (i in 0 until n) {
            s = s xor (s shl 13); s = s xor (s ushr 17); s = s xor (s shl 5)
            val r1 = (s ushr 8) / 16777216f
            s = s xor (s shl 13); s = s xor (s ushr 17); s = s xor (s shl 5)
            val r2 = (s ushr 8) / 16777216f
            a[i] = r1 + r2 - 1f
        }
        noiseKey = key
        noiseArr = a
        return a
    }

    private fun cl(v: Float): Int = if (v <= 0f) 0 else if (v >= 255f) 255 else (v + 0.5f).toInt()

    fun process(px: IntArray, w: Int, h: Int, p: Params, cell: Int) {
        val l = luts(p)
        val lr = l[0]
        val lg = l[1]
        val lb = l[2]
        val sat = if (p.bw) 1f else p.sat
        val vg = p.vig
        val gr = p.grain * 34f
        val nw = (w + cell - 1) / cell
        val nh = (h + cell - 1) / cell
        val nz = if (gr > 0f) noise(nw * nh, "${nw}x$nh") else null
        val cx = w / 2f
        val cy = h / 2f
        val ix = 1f / cx
        val iy = 1f / cy
        for (y in 0 until h) {
            val dy = (y - cy) * iy
            val dy2 = dy * dy
            val nr = (y / cell) * nw
            var i = y * w
            for (x in 0 until w) {
                val c = px[i]
                var r = (c shr 16) and 255
                var g = (c shr 8) and 255
                var b = c and 255
                if (p.bw) {
                    val lum = (r * 0.35f + g * 0.5f + b * 0.15f + 0.5f).toInt().coerceIn(0, 255)
                    r = lum; g = lum; b = lum
                }
                var rf = lr[r].toFloat()
                var gf = lg[g].toFloat()
                var bf = lb[b].toFloat()
                if (sat != 1f) {
                    val lm = 0.2126f * rf + 0.7152f * gf + 0.0722f * bf
                    rf = lm + (rf - lm) * sat
                    gf = lm + (gf - lm) * sat
                    bf = lm + (bf - lm) * sat
                }
                if (vg != 0f) {
                    val dx = (x - cx) * ix
                    var t = (sqrt(dx * dx + dy2) * 0.7071f - 0.3f) / 0.8f
                    if (t > 0f) {
                        t = if (t >= 1f) 1f else t * t * (3f - 2f * t)
                        val m = 1f - vg * 0.7f * t
                        rf *= m; gf *= m; bf *= m
                    }
                }
                if (nz != null) {
                    val n = nz[nr + x / cell] * gr
                    rf += n; gf += n; bf += n
                }
                px[i] = (0xFF shl 24) or (cl(rf) shl 16) or (cl(gf) shl 8) or cl(bf)
                i++
            }
        }
    }

    private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int) {
        val t = IntArray(px.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var a = 0; var g = 0; var b = 0; var n = 0
                for (k in -r..r) {
                    val xx = x + k
                    if (xx < 0 || xx >= w) continue
                    val c = px[y * w + xx]
                    a += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255; n++
                }
                t[y * w + x] = (0xFF shl 24) or ((a / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                var a = 0; var g = 0; var b = 0; var n = 0
                for (k in -r..r) {
                    val yy = y + k
                    if (yy < 0 || yy >= h) continue
                    val c = t[yy * w + x]
                    a += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255; n++
                }
                px[y * w + x] = (0xFF shl 24) or ((a / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
    }

    private fun glow(img: Bitmap, k: Float) {
        val w = img.width
        val h = img.height
        val sw = max(6, w / 12)
        val sh = max(6, h / 12)
        val small = Bitmap.createScaledBitmap(img, sw, sh, true)
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (small !== img) small.recycle()
        for (i in px.indices) {
            val c = px[i]
            val r = (c shr 16) and 255
            val g = (c shr 8) and 255
            val b = c and 255
            val l = (r * 0.3f + g * 0.59f + b * 0.11f) / 255f
            var t = (l - 0.55f) / 0.45f
            t = if (t > 0f) t * t else 0f
            px[i] = (0xFF shl 24) or (cl(r * t * 1.1f) shl 16) or (cl(g * t * 0.82f) shl 8) or cl(b * t * 0.62f)
        }
        boxBlur(px, sw, sh, 2)
        boxBlur(px, sw, sh, 2)
        val sm2 = Bitmap.createBitmap(px, sw, sh, Bitmap.Config.ARGB_8888)
        val big = Bitmap.createScaledBitmap(sm2, w, h, true)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        paint.alpha = (min(1f, k) * 255f).toInt()
        Canvas(img).drawBitmap(big, 0f, 0f, paint)
        if (big !== sm2) big.recycle()
        sm2.recycle()
    }

    private fun argb(a: Float, r: Int, g: Int, b: Int): Int = Color.argb((a.coerceIn(0f, 1f) * 255f).toInt(), r, g, b)

    private fun leak(img: Bitmap, k: Float) {
        val w = img.width.toFloat()
        val h = img.height.toFloat()
        val big = max(w, h)
        val cv = Canvas(img)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        p.shader = RadialGradient(
            0f, h * 0.15f, big * 0.8f,
            intArrayOf(argb(0.9f * k, 255, 150, 70), argb(0.5f * k, 255, 80, 90), argb(0f, 255, 60, 90)),
            floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP
        )
        cv.drawRect(0f, 0f, w, h, p)
        p.shader = RadialGradient(
            w, h * 0.9f, big * 0.5f,
            intArrayOf(argb(0.45f * k, 255, 210, 120), argb(0f, 255, 210, 120)),
            null, Shader.TileMode.CLAMP
        )
        cv.drawRect(0f, 0f, w, h, p)
    }

    private fun stamp(img: Bitmap, millis: Long) {
        val w = img.width
        val h = img.height
        val s = max(9f, min(w, h) * 0.042f)
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        val t = String.format(
            Locale.ROOT, "'%02d %02d %02d",
            cal.get(Calendar.YEAR) % 100, cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        p.textSize = s
        p.textAlign = Paint.Align.RIGHT
        p.color = 0xFFFFB347.toInt()
        p.setShadowLayer(s * 0.5f, 0f, 0f, 0xD9FF5000.toInt())
        val cv = Canvas(img)
        cv.drawText(t, w - s * 1.1f, h - s, p)
        p.clearShadowLayer()
        p.color = 0xE6FFA046.toInt()
        cv.drawText(t, w - s * 1.1f, h - s, p)
    }

    /** Renders src with the given settings into a new bitmap (with frame). */
    fun render(src: Bitmap, p: Params, frame: FrameStyle, dateMillis: Long, cell: Int): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        process(px, w, h, p, max(1, cell))
        val img = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        img.setPixels(px, 0, w, 0, 0, w, h)
        if (p.glow > 0f) glow(img, p.glow)
        if (p.leak > 0f) leak(img, p.leak)
        if (p.date) stamp(img, dateMillis)
        val u = min(w, h).toFloat()
        val bt = (frame.b[0] * u).roundToInt()
        val br = (frame.b[1] * u).roundToInt()
        val bb = (frame.b[2] * u).roundToInt()
        val bl = (frame.b[3] * u).roundToInt()
        if (bt + br + bb + bl == 0) return img
        val out = Bitmap.createBitmap(w + bl + br, h + bt + bb, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        cv.drawColor(frame.color)
        cv.drawBitmap(img, bl.toFloat(), bt.toFloat(), null)
        img.recycle()
        return out
    }
}
