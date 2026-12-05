package com.hilario.remedios

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

class MonthCell(val date: String, val num: Int, val done: Int, val total: Int, val dot: Boolean)

private val GREEN = Color.parseColor("#16A34A")
private val RED = Color.parseColor("#DC2626")
private val TEAL = Color.parseColor("#0F766E")
private val INK = Color.parseColor("#0F172A")
private val SEL = Color.parseColor("#CCFBF1")
private val AMBER = Color.parseColor("#F59E0B")

// Calendário do mês: anel de progresso em volta do número de cada dia
class MonthView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private var cells: List<MonthCell?> = emptyList()
    private var selected = ""
    private var today = ""
    var onDay: ((String) -> Unit)? = null

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun setData(c: List<MonthCell?>, sel: String, tod: String) {
        cells = c; selected = sel; today = tod
        requestLayout(); invalidate()
    }

    private fun rows() = maxOf(1, (cells.size + 6) / 7)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, (rows() * (w / 7f)).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val cw = width / 7f
        val stroke = cw * 0.075f
        val r = cw * 0.34f
        for ((i, cell) in cells.withIndex()) {
            if (cell == null) continue
            val cx = (i % 7) * cw + cw / 2f
            val cy = (i / 7) * cw + cw / 2f
            if (cell.date == selected) {
                p.style = Paint.Style.FILL
                p.color = SEL
                canvas.drawCircle(cx, cy, r + stroke * 1.6f, p)
            }
            if (cell.total > 0 && cell.date <= today) {
                val complete = cell.done >= cell.total
                val color = if (complete) GREEN else if (cell.date == today) TEAL else RED
                p.style = Paint.Style.STROKE
                p.strokeWidth = stroke
                p.color = color
                p.alpha = 60
                canvas.drawCircle(cx, cy, r, p)
                p.color = color
                p.strokeCap = Paint.Cap.ROUND
                rect.set(cx - r, cy - r, cx + r, cy + r)
                val sweep = if (complete) 360f else 360f * cell.done / cell.total
                if (sweep > 0f) canvas.drawArc(rect, -90f, sweep, false, p)
                p.strokeCap = Paint.Cap.BUTT
            }
            p.style = Paint.Style.FILL
            p.color = if (cell.date == today) TEAL else INK
            p.textSize = cw * 0.28f
            p.textAlign = Paint.Align.CENTER
            p.typeface = if (cell.date == today || cell.date == selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            canvas.drawText(cell.num.toString(), cx, cy - (p.descent() + p.ascent()) / 2f, p)
            if (cell.dot) {
                p.color = AMBER
                canvas.drawCircle(cx, cy + r * 0.62f, cw * 0.035f, p)
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN) return true
        if (e.action == MotionEvent.ACTION_UP) {
            val cw = width / 7f
            val col = (e.x / cw).toInt().coerceIn(0, 6)
            val cell = cells.getOrNull((e.y / cw).toInt() * 7 + col)
            if (cell != null) {
                performClick()
                onDay?.invoke(cell.date)
            }
            return true
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
