package com.hilario.remedios

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MeasuresActivity : AppCompatActivity() {
    private lateinit var box: LinearLayout
    private lateinit var empty: View
    private var filter = ""
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            val app = applicationContext
            Thread { if (Sync.pull(app)) runOnUiThread { render() } }.start()
            handler.postDelayed(this, 15_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_measures)
        box = findViewById(R.id.box)
        empty = findViewById(R.id.empty)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.fabAdd).setOnClickListener { addDialog() }
        findViewById<ChipGroup>(R.id.filters).setOnCheckedStateChangeListener { _, ids ->
            filter = when (ids.firstOrNull()) {
                R.id.fPa -> "pa"
                R.id.fGl -> "gl"
                R.id.fBpm -> "bpm"
                R.id.fSpo2 -> "spo2"
                R.id.fTemp -> "temp"
                else -> ""
            }
            render()
        }
    }

    override fun onResume() {
        super.onResume()
        render()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun render() {
        val pid = Profiles.currentId(this)
        findViewById<TextView>(R.id.tvWho).text = "👤  " + Profiles.name(this, pid)
        val list = Measures.forProfile(this, pid).filter { filter.isEmpty() || it.type == filter }
        box.removeAllViews()
        empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        val df = SimpleDateFormat("EEE dd/MM/yyyy", Locale("pt", "BR"))
        val hm = SimpleDateFormat("HH:mm", Locale.US)
        for (m in list) {
            val v = layoutInflater.inflate(R.layout.item_measure, box, false)
            v.findViewById<TextView>(R.id.tvIcon).text = Measures.icon(m.type)
            v.findViewById<TextView>(R.id.tvLabel).text = Measures.label(m.type)
            v.findViewById<TextView>(R.id.tvValue).text = Measures.value(m)
            val d = Date(m.at)
            v.findViewById<TextView>(R.id.tvWhen).text = df.format(d) + "\n" + hm.format(d)
            v.setOnLongClickListener { confirmDelete(m); true }
            box.addView(v)
        }
    }

    private fun confirmDelete(m: Measure) {
        MaterialAlertDialogBuilder(this).setTitle("Excluir esta aferição?")
            .setMessage(Measures.label(m.type) + ": " + Measures.value(m))
            .setPositiveButton("Excluir") { _, _ ->
                Measures.delete(this, m.id)
                Sync.pushState(this)
                render()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun addDialog() {
        val v = layoutInflater.inflate(R.layout.dialog_measure, null)
        val types = v.findViewById<ChipGroup>(R.id.types)
        val til1 = v.findViewById<TextInputLayout>(R.id.til1)
        val til2 = v.findViewById<TextInputLayout>(R.id.til2)
        val et1 = v.findViewById<TextInputEditText>(R.id.et1)
        val et2 = v.findViewById<TextInputEditText>(R.id.et2)
        val btnWhen = v.findViewById<TextView>(R.id.btnWhen)
        var type = "pa"
        var whenMs = System.currentTimeMillis()
        val fmt = SimpleDateFormat("dd/MM/yyyy  HH:mm", Locale.US)

        fun setType(t: String) {
            type = t
            til2.visibility = if (t == "pa") View.VISIBLE else View.GONE
            til1.hint = when (t) {
                "pa" -> "Sistólica (máxima)"
                "gl" -> "Glicemia"
                "bpm" -> "Batimentos"
                "temp" -> "Temperatura corporal"
                else -> "Saturação de oxigênio"
            }
            til1.suffixText = when (t) {
                "pa" -> "mmHg"
                "gl" -> "mg/dL"
                "bpm" -> "bpm"
                "temp" -> "°C"
                else -> "%"
            }
        }
        setType("pa")
        btnWhen.text = "🕒  " + fmt.format(Date(whenMs))
        types.setOnCheckedStateChangeListener { _, ids ->
            setType(when (ids.firstOrNull()) {
                R.id.tGl -> "gl"
                R.id.tBpm -> "bpm"
                R.id.tSpo2 -> "spo2"
                R.id.tTemp -> "temp"
                else -> "pa"
            })
        }
        btnWhen.setOnClickListener {
            val c = Calendar.getInstance()
            c.timeInMillis = whenMs
            DatePickerDialog(this, { _, y, mo, d ->
                TimePickerDialog(this, { _, h, mi ->
                    val n = Calendar.getInstance()
                    n.set(y, mo, d, h, mi, 0)
                    n.set(Calendar.MILLISECOND, 0)
                    whenMs = n.timeInMillis
                    btnWhen.text = "🕒  " + fmt.format(Date(whenMs))
                }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show()
            }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
        }

        val dlg = MaterialAlertDialogBuilder(this).setTitle("Registrar aferição").setView(v)
            .setPositiveButton("Salvar", null).setNegativeButton("Cancelar", null).create()
        dlg.show()
        dlg.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val a = et1.text.toString().replace(',', '.').toDoubleOrNull()
            val b = et2.text.toString().replace(',', '.').toDoubleOrNull()
            val ok = when (type) {
                "pa" -> a != null && b != null && a in 40.0..300.0 && b in 20.0..200.0
                "gl" -> a != null && a in 10.0..800.0
                "bpm" -> a != null && a in 20.0..250.0
                "temp" -> a != null && a in 30.0..45.0
                else -> a != null && a in 50.0..100.0
            }
            if (!ok || a == null) {
                Toast.makeText(this, "Confira o valor digitado", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val id = "a" + System.currentTimeMillis() + (100..999).random()
            Measures.add(this, Measure(id, Profiles.currentId(this), type, a, if (type == "pa") (b ?: 0.0) else 0.0, whenMs))
            Sync.pushState(this)
            render()
            dlg.dismiss()
        }
    }
}
