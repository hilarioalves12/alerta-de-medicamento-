package com.hilario.remedios

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tvWho).text = "👤  " + Profiles.name(this, Profiles.currentId(this))
        val box = findViewById<LinearLayout>(R.id.box)
        val cur = Profiles.currentId(this)
        val items = DoseLog.load(this).filter { it.profileId == cur }.sortedByDescending { it.at }
        findViewById<View>(R.id.empty).visibility = if (items.isEmpty()) View.VISIBLE else View.GONE

        val now = System.currentTimeMillis()
        val today = DoseLog.dayKey(now)
        val yesterday = DoseLog.dayKey(now - 86_400_000L)
        val counts = items.groupingBy { DoseLog.dayKey(it.at) }.eachCount()
        val hm = SimpleDateFormat("HH:mm", Locale.US)
        val dm = SimpleDateFormat("dd/MM/yyyy", Locale.US)
        var last = ""
        for (d in items) {
            val day = DoseLog.dayKey(d.at)
            if (day != last) {
                last = day
                val label = when (day) { today -> "HOJE"; yesterday -> "ONTEM"; else -> dm.format(Date(d.at)) }
                val n = counts[day] ?: 0
                val h = TextView(this)
                h.text = label + " · " + n + (if (n == 1) " dose" else " doses")
                h.textSize = 12f
                h.setTypeface(h.typeface, android.graphics.Typeface.BOLD)
                h.letterSpacing = 0.08f
                h.setTextColor(Color.parseColor("#64748B"))
                h.setPadding(4, 22, 0, 10)
                box.addView(h)
            }
            val row = layoutInflater.inflate(R.layout.item_hist, box, false)
            row.findViewById<TextView>(R.id.tvMain).text = d.name + " · " + d.dose
            row.findViewById<TextView>(R.id.tvSub).text = "Horário " + d.time + " · tomado às " + hm.format(Date(d.at))
            box.addView(row)
        }
    }
}
