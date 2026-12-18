package app.sucher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Keeps a fixed width:height ratio inside whatever space the parent offers. */
class AspectBox(ctx: Context, private val ratio: Float) : FrameLayout(ctx) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val pw = MeasureSpec.getSize(widthMeasureSpec)
        val ph = MeasureSpec.getSize(heightMeasureSpec)
        var w = pw
        var h = (pw / ratio).toInt()
        if (ph in 1 until h) {
            h = ph
            w = (ph * ratio).toInt()
        }
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        )
    }
}

/** The round white shutter button. */
class ShutterView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f * d
        color = Color.WHITE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    override fun onDraw(canvas: Canvas) {
        val r = min(width, height) / 2f
        canvas.drawCircle(width / 2f, height / 2f, r - 2f * d, ring)
        canvas.drawCircle(width / 2f, height / 2f, (r - 9f * d) * (if (isPressed) 0.88f else 1f), fill)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }
}

/**
 * Draws the yellow composition frame over the viewfinder and lets the user move it,
 * resize it by a corner or scale it with two fingers.
 */
class OverlayView(ctx: Context) : View(ctx) {
    enum class St { NONE, FRAME, LOCKED, ZOOMED }

    var state = St.NONE
        set(v) { field = v; invalidate() }
    var frame: RectF? = null
    val bounds = RectF()
    var aspect = 0.75f
    var grid = true
    var guide = true
    var scanning = false
        set(v) { field = v; invalidate() }
    var dragging = false
        private set
    var onTouchStart: (() -> Unit)? = null
    var onRelease: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val yellow = 0xFFFFD60A.toInt()
    private val green = 0xFF3DDC84.toInt()
    private val pFrame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.6f * d; color = yellow
    }
    private val pDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = yellow }
    private val pGrid = Paint().apply { color = 0x55FFFFFF; strokeWidth = max(1f, d * 0.6f) }
    private val pInner = Paint().apply { color = 0x8CFFFFFF.toInt(); strokeWidth = max(1f, d * 0.6f) }
    private val pDim = Paint().apply { color = 0x66000000 }
    private val pDash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * d; color = yellow
        pathEffect = DashPathEffect(floatArrayOf(5f * d, 5f * d), 0f)
    }
    private val pPlus = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * d; strokeCap = Paint.Cap.ROUND
    }
    private val pScan = Paint()
    private val path = Path()

    private var mode = 0 // 0 none, 1 move, 2 resize, 3 pinch
    private var ax = 0f
    private var ay = 0f
    private var sx = 0f
    private var sy = 0f
    private var f0 = RectF()
    private var d0 = 1f

    fun maxW(): Float {
        if (bounds.isEmpty) return width.toFloat()
        return if (bounds.width() / bounds.height() > aspect) bounds.height() * aspect else bounds.width()
    }

    private fun cl(v: Float, a: Float, b: Float): Float = if (b < a) a else min(max(v, a), b)

    /** A frame of the current aspect ratio centred near (cx, cy), kept inside the bounds. */
    fun fit(cx: Float, cy: Float, wIn: Float): RectF {
        val mw = maxW()
        val w = cl(wIn, mw / 12f, mw)
        val h = w / aspect
        val x = cl(cx - w / 2f, bounds.left, bounds.right - w)
        val y = cl(cy - h / 2f, bounds.top, bounds.bottom - h)
        return RectF(x, y, x + w, y + h)
    }

    fun scaleFrame(k: Float) {
        val f = frame ?: return
        val cx = width / 2f
        val cy = height / 2f
        f.set(cx + (f.left - cx) * k, cy + (f.top - cy) * k, cx + (f.right - cx) * k, cy + (f.bottom - cy) * k)
        invalidate()
    }

    fun setAspectKeepArea(a: Float) {
        val f = frame
        aspect = a
        if (f != null) frame = fit(f.centerX(), f.centerY(), sqrt(f.width() * f.height() * a))
        invalidate()
    }

    private fun resizeFrom(qx: Float, qy: Float): RectF {
        val sgx = if (qx >= ax) 1 else -1
        val sgy = if (qy >= ay) 1 else -1
        val mw = maxW()
        var w = max(abs(qx - ax), abs(qy - ay) * aspect)
        val limX = if (sgx > 0) bounds.right - ax else ax - bounds.left
        val limY = (if (sgy > 0) bounds.bottom - ay else ay - bounds.top) * aspect
        w = minOf(w, limX, limY, mw)
        w = max(w, mw / 12f)
        val h = w / aspect
        val l = if (sgx > 0) ax else ax - w
        val t = if (sgy > 0) ay else ay - h
        return fit(l + w / 2f, t + h / 2f, w)
    }

    private fun beginSingle(x: Float, y: Float) {
        val f = frame ?: return
        val cs = arrayOf(
            floatArrayOf(f.left, f.top), floatArrayOf(f.right, f.top),
            floatArrayOf(f.left, f.bottom), floatArrayOf(f.right, f.bottom)
        )
        var best = -1
        var bd = 34f * d
        for (i in cs.indices) {
            val dd = hypot(cs[i][0] - x, cs[i][1] - y)
            if (dd < bd) { bd = dd; best = i }
        }
        if (best >= 0) {
            val o = cs[3 - best]
            ax = o[0]; ay = o[1]; mode = 2
        } else {
            if (!f.contains(x, y)) frame = fit(x, y, f.width())
            mode = 1; sx = x; sy = y
            f0 = RectF(frame)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (state != St.FRAME || frame == null) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                onTouchStart?.invoke()
                beginSingle(event.x, event.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (event.pointerCount >= 2) {
                mode = 3
                d0 = max(1f, hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1)))
                f0 = RectF(frame)
            }
            MotionEvent.ACTION_MOVE -> when (mode) {
                1 -> frame = fit(f0.centerX() + event.x - sx, f0.centerY() + event.y - sy, f0.width())
                2 -> frame = resizeFrom(event.x, event.y)
                3 -> if (event.pointerCount >= 2) {
                    val dd = hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))
                    frame = fit(f0.centerX(), f0.centerY(), f0.width() * dd / d0)
                }
            }
            MotionEvent.ACTION_POINTER_UP -> if (mode == 3) {
                val keep = if (event.actionIndex == 0) 1 else 0
                if (keep < event.pointerCount) {
                    mode = 1; sx = event.getX(keep); sy = event.getY(keep)
                    f0 = RectF(frame)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                mode = 0
                performClick()
                onRelease?.invoke()
            }
        }
        invalidate()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun plus(c: Canvas, x: Float, y: Float, col: Int) {
        pPlus.color = col
        val s = 9f * d
        c.drawLine(x - s, y, x + s, y, pPlus)
        c.drawLine(x, y - s, x, y + s, pPlus)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val g = if (bounds.isEmpty) RectF(0f, 0f, w, h) else bounds
        if (grid) {
            for (k in 1..2) {
                val x = g.left + g.width() * k / 3f
                val y = g.top + g.height() * k / 3f
                canvas.drawLine(x, g.top, x, g.bottom, pGrid)
                canvas.drawLine(g.left, y, g.right, y, pGrid)
            }
        }
        val f = frame
        if (f != null && (state == St.FRAME || state == St.LOCKED)) {
            if (state == St.FRAME) {
                path.reset()
                path.fillType = Path.FillType.EVEN_ODD
                path.addRect(0f, 0f, w, h, Path.Direction.CW)
                path.addRect(f, Path.Direction.CW)
                canvas.drawPath(path, pDim)
            }
            if (dragging) {
                for (k in 1..2) {
                    val x = f.left + f.width() * k / 3f
                    val y = f.top + f.height() * k / 3f
                    canvas.drawLine(x, f.top, x, f.bottom, pInner)
                    canvas.drawLine(f.left, y, f.right, y, pInner)
                }
            }
            canvas.drawRoundRect(f, 7f * d, 7f * d, pFrame)
            canvas.drawCircle(f.right, f.bottom, 6.5f * d, pDot)
            if (state == St.LOCKED && guide) {
                canvas.drawLine(w / 2f, h / 2f, f.centerX(), f.centerY(), pDash)
                plus(canvas, w / 2f, h / 2f, yellow)
            }
        }
        if (state == St.ZOOMED) plus(canvas, w / 2f, h / 2f, green)
        if (scanning) {
            val t = (System.currentTimeMillis() % 1800L) / 1800f
            val y = g.top + g.height() * t
            pScan.shader = LinearGradient(0f, y - 90f * d, 0f, y, 0x00FFD60A, 0x47FFD60A, Shader.TileMode.CLAMP)
            canvas.drawRect(g.left, y - 90f * d, g.right, y, pScan)
            pScan.shader = null
            pScan.color = 0xE6FFD60A.toInt()
            canvas.drawRect(g.left, y, g.right, y + 1.5f * d, pScan)
            postInvalidateOnAnimation()
        }
    }
}
