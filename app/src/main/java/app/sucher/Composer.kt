package app.sucher

import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A suggested frame. cx, cy = centre and area = size, all as shares (0..1) of the analysed image.
 * The frame's aspect ratio is applied later, so a suggestion works for every ratio.
 */
class Sugg(val cx: Float, val cy: Float, val area: Float, val title: String, val why: String, val ai: Boolean)

class ClaudeException(val code: Int, msg: String) : Exception(msg)

object Composer {

    private fun blur(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val t = FloatArray(a.size)
        val o = FloatArray(a.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var s = 0f
                var n = 0
                for (k in -r..r) {
                    val xx = x + k
                    if (xx in 0 until w) { s += a[y * w + xx]; n++ }
                }
                t[y * w + x] = s / n
            }
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                var s = 0f
                var n = 0
                for (k in -r..r) {
                    val yy = y + k
                    if (yy in 0 until h) { s += t[yy * w + x]; n++ }
                }
                o[y * w + x] = s / n
            }
        }
        return o
    }

    private class Cand(val x0: Int, val y0: Int, val w: Int, val h: Int, val score: Double)

    private fun iou(p: Cand, q: Cand): Double {
        val ix = max(0, min(p.x0 + p.w, q.x0 + q.w) - max(p.x0, q.x0))
        val iy = max(0, min(p.y0 + p.h, q.y0 + q.h) - max(p.y0, q.y0))
        val i = (ix * iy).toDouble()
        return i / (p.w * p.h + q.w * q.h - i)
    }

    /** Fast offline composition finder: edges + colour, thirds, clean borders. ar = width / height. */
    fun local(src: Bitmap, ar: Float): List<Sugg> {
        val sc = 128f / max(src.width, src.height)
        val bw = max(12, (src.width * sc).roundToInt())
        val bh = max(12, (src.height * sc).roundToInt())
        val sm = Bitmap.createScaledBitmap(src, bw, bh, true)
        val px = IntArray(bw * bh)
        sm.getPixels(px, 0, bw, 0, 0, bw, bh)
        if (sm !== src) sm.recycle()
        val n = bw * bh
        val lum = FloatArray(n)
        val satur = FloatArray(n)
        val grad = FloatArray(n)
        for (i in 0 until n) {
            val c = px[i]
            val r = ((c shr 16) and 255) / 255f
            val g = ((c shr 8) and 255) / 255f
            val b = (c and 255) / 255f
            lum[i] = 0.299f * r + 0.587f * g + 0.114f * b
            satur[i] = maxOf(r, g, b) - minOf(r, g, b)
        }
        for (y in 1 until bh - 1) {
            for (x in 1 until bw - 1) {
                val i = y * bw + x
                grad[i] = abs(lum[i + 1] - lum[i - 1]) + abs(lum[i + bw] - lum[i - bw])
            }
        }
        var mg = 0f
        var ms = 0f
        for (i in 0 until n) { mg += grad[i]; ms += satur[i] }
        mg = max(mg / n, 1e-3f)
        ms = max(ms / n, 1e-3f)
        var m = FloatArray(n) { i ->
            var v = grad[i] / mg + 0.5f * satur[i] / ms
            if (lum[i] > 0.92f) v *= 0.15f
            v
        }
        m = blur(blur(m, bw, bh, 2), bw, bh, 2)

        val w1 = bw + 1
        val sz = w1 * (bh + 1)
        val ii = DoubleArray(sz)
        val ix = DoubleArray(sz)
        val iy = DoubleArray(sz)
        val ig = DoubleArray(sz)
        for (y in 0 until bh) {
            var a = 0.0; var ax = 0.0; var ay = 0.0; var ag = 0.0
            for (x in 0 until bw) {
                val v = m[y * bw + x].toDouble()
                a += v; ax += v * x; ay += v * y; ag += grad[y * bw + x].toDouble()
                val j = (y + 1) * w1 + x + 1
                ii[j] = ii[j - w1] + a
                ix[j] = ix[j - w1] + ax
                iy[j] = iy[j - w1] + ay
                ig[j] = ig[j - w1] + ag
            }
        }
        fun rs(t: DoubleArray, x0: Int, y0: Int, w: Int, h: Int): Double =
            t[(y0 + h) * w1 + x0 + w] - t[y0 * w1 + x0 + w] - t[(y0 + h) * w1 + x0] + t[y0 * w1 + x0]

        val tot = max(rs(ii, 0, 0, bw, bh), 1e-6)
        val gm = tot / n
        val mW = if (bw.toFloat() / bh > ar) bh * ar else bw.toFloat()
        val cands = ArrayList<Cand>()
        for (f in floatArrayOf(0.3f, 0.38f, 0.46f, 0.56f, 0.68f, 0.82f)) {
            val w = max(4, (mW * f).roundToInt())
            val h = max(4, (w / ar).roundToInt())
            if (w > bw || h > bh) continue
            val st = max(1, (w * 0.08f).roundToInt())
            var y0 = 0
            while (y0 <= bh - h) {
                var x0 = 0
                while (x0 <= bw - w) {
                    val s = rs(ii, x0, y0, w, h)
                    if (s > 0.0) {
                        val dens = s / (w * h) / gm
                        val px0 = (rs(ix, x0, y0, w, h) / s - x0) / w
                        val py0 = (rs(iy, x0, y0, w, h) / s - y0) / h
                        var dt = 9.0
                        for (p in doubleArrayOf(1.0 / 3.0, 2.0 / 3.0)) {
                            for (q in doubleArrayOf(1.0 / 3.0, 2.0 / 3.0)) dt = min(dt, hypot(px0 - p, py0 - q))
                        }
                        dt = min(dt, hypot(px0 - 0.5, py0 - 0.5) * 1.4)
                        val border = (rs(ig, x0, y0, w, 1) + rs(ig, x0, y0 + h - 1, w, 1) +
                            rs(ig, x0, y0, 1, h) + rs(ig, x0 + w - 1, y0, 1, h)) / (2 * w + 2 * h) / mg
                        val score = dens + 0.8 * s / tot - 1.4 * dt - 0.25 * border - 0.25 * abs(ln(1.0 / f / 2.4))
                        cands.add(Cand(x0, y0, w, h, score))
                    }
                    x0 += st
                }
                y0 += st
            }
        }
        cands.sortByDescending { it.score }
        val pick = ArrayList<Cand>()
        for (c in cands) {
            if (pick.all { iou(it, c) < 0.3 }) pick.add(c)
            if (pick.size == 3) break
        }
        if (pick.isEmpty()) return listOf(Sugg(0.5f, 0.5f, 0.25f, "Mitte", "", false))
        return pick.mapIndexed { i, p ->
            Sugg(
                (p.x0 + p.w / 2f) / bw, (p.y0 + p.h / 2f) / bh,
                (p.w * p.h).toFloat() / (bw * bh), "Vorschlag ${i + 1}", "", false
            )
        }
    }

    /** Asks Claude (Anthropic API) for the strongest frames in the image. Blocking: call off the main thread. */
    fun claude(src: Bitmap, aw: Int, ah: Int, key: String, model: String): List<Sugg> {
        val bos = ByteArrayOutputStream()
        src.compress(Bitmap.CompressFormat.JPEG, 85, bos)
        val b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
        val prompt = """
You are a world-class landscape, travel and street photographer and photo editor.
The attached image is a wide shot of a scene (${src.width}x${src.height} px). Find the 3 strongest, clearly different photographs hidden inside it: the shots a great photographer would have framed with a longer lens from the same spot.
Look for one clear subject or focal point, layers (foreground, middle ground, background), leading lines, rule of thirds or strong symmetry, level horizons and clean edges that do not cut through important things. Avoid crops that are mostly empty sky, blown-out sun or plain ground.
Every crop MUST have the aspect ratio width:height = $aw:$ah measured in pixels of the image, and should be between 15% and 75% of the largest crop with that ratio that fits.
Reply with only JSON in exactly this shape:
{"crops":[{"title":"2 to 4 word German title","why":"one short German sentence, at most 80 characters, on why this frame works","x":0,"y":0,"w":0,"h":0}]}
x and y are the top-left corner, w and h the size, all in PERCENT (0 to 100): x and w of the image width, y and h of the image height. Best crop first.
""".trim()
        val content = JSONArray()
            .put(
                JSONObject().put("type", "image").put(
                    "source",
                    JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", b64)
                )
            )
            .put(JSONObject().put("type", "text").put("text", prompt))
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", 1500)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))

        val conn = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 120000
            conn.doOutput = true
            conn.setRequestProperty("content-type", "application/json")
            conn.setRequestProperty("x-api-key", key)
            conn.setRequestProperty("anthropic-version", "2023-06-01")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = try {
                    JSONObject(text).getJSONObject("error").optString("message", "")
                } catch (e: Exception) {
                    ""
                }
                throw ClaudeException(code, msg)
            }
            val arr = JSONObject(text).getJSONArray("content")
            val sb = StringBuilder()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.optString("type") == "text") sb.append(o.optString("text"))
            }
            val t = sb.toString()
            val a = t.indexOf('{')
            val b = t.lastIndexOf('}')
            if (a < 0 || b <= a) throw ClaudeException(0, "no json")
            val crops = JSONObject(t.substring(a, b + 1)).optJSONArray("crops") ?: JSONArray()
            val out = ArrayList<Sugg>()
            for (i in 0 until min(4, crops.length())) {
                val c = crops.optJSONObject(i) ?: continue
                var x = c.optDouble("x", Double.NaN)
                var y = c.optDouble("y", Double.NaN)
                var w = c.optDouble("w", Double.NaN)
                var h = c.optDouble("h", Double.NaN)
                if (x.isNaN() || y.isNaN() || w.isNaN() || h.isNaN() || w <= 0.0 || h <= 0.0) continue
                if (x <= 1.0 && y <= 1.0 && w <= 1.0 && h <= 1.0) { x *= 100.0; y *= 100.0; w *= 100.0; h *= 100.0 }
                out.add(
                    Sugg(
                        ((x + w / 2.0) / 100.0).toFloat(), ((y + h / 2.0) / 100.0).toFloat(),
                        (w * h / 10000.0).toFloat(),
                        c.optString("title", "Motiv").take(40), c.optString("why", "").take(140), true
                    )
                )
            }
            return out
        } finally {
            conn.disconnect()
        }
    }
}
