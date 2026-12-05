package com.hilario.remedios

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class CalendarActivity : AppCompatActivity() {
    private val cal: Calendar = Calendar.getInstance()
    private var selected = ""
    private lateinit var month: MonthView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_calendar)
        cal.set(Calendar.DAY_OF_MONTH, 1)
        selected = DoseLog.dayKey(System.currentTimeMillis())
        month = findViewById(R.id.month)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnPrev).setOnClickListener { cal.add(Calendar.MONTH, -1); render() }
        findViewById<View>(R.id.btnNext).setOnClickListener { cal.add(Calendar.MONTH, 1); render() }
        month.onDay = { d -> selected = d; render() }
    }

    override fun onResume() {
        super.onResume()
        render()
        val app = applicationContext
        Thread {
            DayHistory.finalize(app)
            runOnUiThread { render() }
        }.start()
    }

    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }

    private fun render() {
        val pid = Profiles.currentId(this)
        findViewById<TextView>(R.id.tvWho).text = "👤  " + Profiles.name(this, pid)
        val dd = DayData(this, pid)
        val today = DoseLog.dayKey(System.currentTimeMillis())
        val loc = Locale("pt", "BR")
        findViewById<TextView>(R.id.tvMonth).text = cap(SimpleDateFormat("MMMM yyyy", loc).format(cal.time))

        val measureDays = Measures.forProfile(this, pid).map { DoseLog.dayKey(it.at) }.toSet()
        val c = cal.clone() as Calendar
        val cells = mutableListOf<MonthCell?>()
        repeat(c.get(Calendar.DAY_OF_WEEK) - 1) { cells.add(null) }
        var mDone = 0
        var mTotal = 0
        for (d in 1..c.getActualMaximum(Calendar.DAY_OF_MONTH)) {
            c.set(Calendar.DAY_OF_MONTH, d)
            val key = DoseLog.dayKey(c.timeInMillis)
            val list = if (key <= today) dd.doses(key) else emptyList<DayDose>()
            val done = list.count { it.at > 0 }
            if (key < today) { mDone += done; mTotal += list.size }
            cells.add(MonthCell(key, d, done, list.size, key in measureDays))
        }
        month.setData(cells, selected, today)

        var streak = 0
        val s = Calendar.getInstance()
        for (i in 0 until 120) {
            val l = dd.doses(DoseLog.dayKey(s.timeInMillis))
            s.add(Calendar.DAY_OF_YEAR, -1)
            if (l.isEmpty()) continue
            if (l.all { it.at > 0 }) streak++ else if (i > 0) break
        }
        val head = if (mTotal > 0) "Adesão do mês: " + (mDone * 100 / mTotal) + "% (" + mDone + " de " + mTotal + " doses)"
            else "Sem doses previstas neste mês até ontem"
        findViewById<TextView>(R.id.tvSummary).text = head +
            (if (streak > 0) "\n🔥 " + streak + (if (streak == 1) " dia perfeito seguido" else " dias perfeitos seguidos") else "")

        // detalhe do dia selecionado
        val sel = selected
        val parts = sel.split("-")
        val dayCal = Calendar.getInstance()
        dayCal.set(parts[0].toInt(), parts[1].toInt() - 1, parts[2].toInt(), 12, 0, 0)
        findViewById<TextView>(R.id.tvDayTitle).text = cap(SimpleDateFormat("EEEE, d 'de' MMMM", loc).format(dayCal.time))
        val box = findViewById<LinearLayout>(R.id.dayBox)
        box.removeAllViews()
        val hm = SimpleDateFormat("HH:mm", Locale.US)
        val nowHm = hm.format(Date())
        val list = dd.doses(sel)
        if (list.isEmpty()) box.addView(note("Nenhuma dose neste dia."))
        for (x in list) {
            val row = layoutInflater.inflate(R.layout.item_hist, box, false)
            row.findViewById<TextView>(R.id.tvMain).text = x.med + " · " + x.dose
            val sub = row.findViewById<TextView>(R.id.tvSub)
            if (x.at > 0) {
                sub.text = "✅ Horário " + x.time + " · tomado às " + hm.format(Date(x.at))
            } else if (sel > today || (sel == today && x.time > nowHm)) {
                sub.text = "⏳ Horário " + x.time + " · previsto"
            } else {
                sub.text = "❌ Horário " + x.time + " · não tomado"
                sub.setTextColor(Color.parseColor("#DC2626"))
            }
            box.addView(row)
        }
        val ms = Measures.forProfile(this, pid).filter { DoseLog.dayKey(it.at) == sel }.sortedBy { it.at }
        if (ms.isNotEmpty()) {
            val t = note("Aferições")
            t.setTextColor(Color.parseColor("#0F172A"))
            t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
            box.addView(t)
            for (m in ms) {
                val row = layoutInflater.inflate(R.layout.item_hist, box, false)
                row.findViewById<TextView>(R.id.tvMain).text = Measures.icon(m.type) + "  " + Measures.label(m.type) + ": " + Measures.value(m)
                row.findViewById<TextView>(R.id.tvSub).text = "às " + hm.format(Date(m.at))
                box.addView(row)
            }
        }
    }

    private fun note(text: String): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = 14f
        t.setTextColor(Color.parseColor("#64748B"))
        t.setPadding(4, 14, 0, 8)
        return t
    }
}
