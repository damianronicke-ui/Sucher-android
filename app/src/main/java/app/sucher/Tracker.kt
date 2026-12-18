package app.sucher

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max

/**
 * Follows how the scene moves in the camera picture, so that a frame stays on its subject while
 * the phone moves. Compares a small greyscale copy of each frame with a key frame (block matching).
 */
class Tracker {
    private var key: IntArray? = null
    private var sw = 0
    private var sh = 0
    private var keyX = 0f
    private var keyY = 0f
    private var lastX = 0f
    private var lastY = 0f

    fun reset() {
        key = null
    }

    /** Returns how far the scene content moved since the previous call, in image pixels (unrotated). */
    fun step(buf: ByteBuffer, rowStride: Int, pixStride: Int, w: Int, h: Int): FloatArray? {
        val f = max(1, w / 96)
        val nw = w / f
        val nh = h / f
        val cur = IntArray(nw * nh)
        val lim = buf.limit()
        for (yy in 0 until nh) {
            val row = yy * f * rowStride
            for (xx in 0 until nw) {
                val idx = row + xx * f * pixStride
                cur[yy * nw + xx] = if (idx < lim) buf.get(idx).toInt() and 0xFF else 0
            }
        }
        val k = key
        if (k == null || nw != sw || nh != sh) {
            key = cur; sw = nw; sh = nh
            keyX = 0f; keyY = 0f; lastX = 0f; lastY = 0f
            return null
        }
        val r = 10
        if (nw <= 2 * r + 4 || nh <= 2 * r + 4) return null
        val sad = Array(2 * r + 1) { LongArray(2 * r + 1) }
        var best = Long.MAX_VALUE
        var bx = 0
        var by = 0
        for (dy in -r..r) {
            for (dx in -r..r) {
                var s = 0L
                var y = r
                while (y < nh - r) {
                    val ro = y * nw
                    val rk = (y + dy) * nw + dx
                    var x = r
                    while (x < nw - r) {
                        s += abs(cur[ro + x] - k[rk + x])
                        x += 2
                    }
                    y += 2
                }
                sad[dy + r][dx + r] = s
                if (s < best) { best = s; bx = dx; by = dy }
            }
        }
        var fx = 0f
        var fy = 0f
        if (bx > -r && bx < r) {
            val a = sad[by + r][bx + r - 1]
            val c = sad[by + r][bx + r + 1]
            val d = a - 2L * best + c
            if (d > 0L) fx = ((a - c).toFloat() / (2f * d)).coerceIn(-0.5f, 0.5f)
        }
        if (by > -r && by < r) {
            val a = sad[by + r - 1][bx + r]
            val c = sad[by + r + 1][bx + r]
            val d = a - 2L * best + c
            if (d > 0L) fy = ((a - c).toFloat() / (2f * d)).coerceIn(-0.5f, 0.5f)
        }
        val totX = keyX - (bx + fx) * f
        val totY = keyY - (by + fy) * f
        val out = floatArrayOf(totX - lastX, totY - lastY)
        lastX = totX
        lastY = totY
        if (abs(bx) > r / 2 || abs(by) > r / 2) {
            key = cur; keyX = totX; keyY = totY
        }
        return out
    }
}
