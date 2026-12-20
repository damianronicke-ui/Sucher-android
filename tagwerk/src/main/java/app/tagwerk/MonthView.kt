package app.tagwerk

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.min

/**
 * A month grid. A green ring around a day shows how many of that day's routines were done,
 * a yellow dot shows appointments or tasks.
 */
class MonthView(ctx: Context) : View(ctx) {
    var month: YearMonth = YearMonth.now()
    var selected: LocalDate = LocalDate.now()
    var onSelect: ((LocalDate) -> Unit)? = null
    var ratio: (LocalDate) -> Float = { -1f }
    var hasEntries: (LocalDate) -> Boolean = { false }

    private val dens = resources.displayMetrics.density
    private val head = 26f * dens
    private val names = arrayOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")
    private val pHead = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8B8F98.toInt(); textSize = 12f * dens; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }
    private val pNum = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15f * dens; textAlign = Paint.Align.CENTER }
    private val pTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3f * dens; color = 0xFF2A2D34.toInt()
    }
    private val pArc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3f * dens; color = 0xFF3DDC84.toInt(); strokeCap = Paint.Cap.ROUND
    }
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD60A.toInt() }
    private val rect = RectF()

    private fun cellH(): Float = width / 7f * 0.95f

    private fun start(): LocalDate {
        val f = month.atDay(1)
        return f.minusDays((f.dayOfWeek.value - 1).toLong())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (head + w / 7f * 0.95f * 6f + 8f * dens).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val cw = width / 7f
        val ch = cellH()
        val today = LocalDate.now()
        val s = start()
        for (i in 0 until 7) canvas.drawText(names[i], cw * i + cw / 2f, head - 9f * dens, pHead)
        for (i in 0 until 42) {
            val date = s.plusDays(i.toLong())
            val cx = cw * (i % 7) + cw / 2f
            val cy = head + ch * (i / 7) + ch / 2f
            val inMonth = YearMonth.from(date) == month
            val r = min(cw, ch) * 0.36f
            val ra = if (date.isAfter(today) || !inMonth) -1f else ratio(date)
            if (ra >= 0f) {
                rect.set(cx - r, cy - r, cx + r, cy + r)
                canvas.drawCircle(cx, cy, r, pTrack)
                if (ra > 0f) canvas.drawArc(rect, -90f, 360f * ra, false, pArc)
                if (ra >= 1f) {
                    pFill.color = 0x333DDC84
                    canvas.drawCircle(cx, cy, r - 1.5f * dens, pFill)
                }
            }
            if (date == selected) {
                pFill.color = 0xFFF3F4F6.toInt()
                canvas.drawCircle(cx, cy, r * 0.8f, pFill)
            }
            pNum.color = when {
                date == selected -> 0xFF0E0F12.toInt()
                !inMonth -> 0xFF4A4E57.toInt()
                date == today -> 0xFF3DDC84.toInt()
                else -> 0xFFF3F4F6.toInt()
            }
            pNum.typeface = if (date == today) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            canvas.drawText(date.dayOfMonth.toString(), cx, cy + pNum.textSize * 0.35f, pNum)
            if (inMonth && hasEntries(date)) canvas.drawCircle(cx, cy + r + 4.5f * dens, 2.5f * dens, pDot)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                val cw = width / 7f
                val ch = cellH()
                if (event.y >= head) {
                    val col = (event.x / cw).toInt().coerceIn(0, 6)
                    val row = ((event.y - head) / ch).toInt()
                    if (row in 0..5) {
                        selected = start().plusDays((row * 7 + col).toLong())
                        performClick()
                        invalidate()
                        onSelect?.invoke(selected)
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
