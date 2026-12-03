package com.hilario.remedios

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.Calendar
import java.util.Locale

class EditActivity : AppCompatActivity() {
    private var editing: Med? = null
    private var pending: Med? = null
    private val times = mutableListOf<String>()
    private var endDate = ""
    private lateinit var dayChips: List<Chip>
    private lateinit var btnEnd: TextView
    private lateinit var btnEndClear: View
    private lateinit var toggle: MaterialButtonToggleGroup
    private lateinit var tilDose: TextInputLayout
    private lateinit var etName: TextInputEditText
    private lateinit var etDose: TextInputEditText
    private lateinit var etContact: TextInputEditText
    private lateinit var timesBox: LinearLayout
    private val smsPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { persist() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_edit)
        toggle = findViewById(R.id.toggle); tilDose = findViewById(R.id.tilDose)
        etName = findViewById(R.id.etName); etDose = findViewById(R.id.etDose)
        etContact = findViewById(R.id.etContact); timesBox = findViewById(R.id.times)
        dayChips = listOf(R.id.d0, R.id.d1, R.id.d2, R.id.d3, R.id.d4, R.id.d5, R.id.d6).map { findViewById<Chip>(it) }
        btnEnd = findViewById(R.id.btnEnd); btnEndClear = findViewById(R.id.btnEndClear)
        btnEnd.setOnClickListener { pickEnd() }
        btnEndClear.setOnClickListener { endDate = ""; showEnd() }
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        toggle.addOnButtonCheckedListener { _, id, checked -> if (checked) setType(id == R.id.btnLiquid) }
        toggle.check(R.id.btnCapsule); setType(false)
        findViewById<View>(R.id.btnAddTime).setOnClickListener { pickTime(null) }
        findViewById<View>(R.id.btnSave).setOnClickListener { save() }

        val id = intent.getLongExtra("id", -1)
        editing = Store.load(this).find { it.id == id }
        findViewById<TextView>(R.id.tvWho).text = "👤  " + Profiles.name(this, editing?.profileId ?: Profiles.currentId(this))
        editing?.let { m ->
            findViewById<TextView>(R.id.tvTitle).text = "Editar remédio"
            etName.setText(m.name); etContact.setText(m.contact)
            etDose.setText(m.doseShort().substringBefore(" "))
            toggle.check(if (m.liquid) R.id.btnLiquid else R.id.btnCapsule)
            times.addAll(m.times)
            dayChips.forEachIndexed { i, ch -> ch.isChecked = ((m.days shr i) and 1) == 1 }
            endDate = m.endDate
            findViewById<View>(R.id.btnDelete).apply {
                visibility = View.VISIBLE
                setOnClickListener { confirmDelete(m) }
            }
            findViewById<View>(R.id.btnArchive).apply {
                visibility = View.VISIBLE
                setOnClickListener { archive(m) }
            }
        }
        showEnd()
        renderTimes()
    }

    private fun showEnd() {
        btnEnd.text = if (endDate.isEmpty()) "Contínuo (sem data final)"
            else "Até " + endDate.substring(8, 10) + "/" + endDate.substring(5, 7) + "/" + endDate.substring(0, 4)
        btnEndClear.visibility = if (endDate.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun pickEnd() {
        val c = Calendar.getInstance()
        if (endDate.isNotEmpty()) c.set(endDate.substring(0, 4).toInt(), endDate.substring(5, 7).toInt() - 1, endDate.substring(8, 10).toInt())
        else c.add(Calendar.DAY_OF_YEAR, 6)
        DatePickerDialog(this, { _, y, mo, d ->
            endDate = String.format(Locale.US, "%04d-%02d-%02d", y, mo + 1, d)
            showEnd()
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun setType(liquid: Boolean) {
        tilDose.suffixText = if (liquid) "ml" else "mg"
        tilDose.hint = if (liquid) "Quantos ml por dose?" else "Miligramas da cápsula"
    }

    private fun pickTime(old: String?) {
        val h = old?.substringBefore(":")?.toInt() ?: 8
        val m = old?.substringAfter(":")?.toInt() ?: 0
        TimePickerDialog(this, { _, hh, mm ->
            old?.let { times.remove(it) }
            val t = String.format(Locale.US, "%02d:%02d", hh, mm)
            if (t !in times && times.size < 12) times.add(t)
            times.sort(); renderTimes()
        }, h, m, true).show()
    }

    private fun renderTimes() {
        timesBox.removeAllViews()
        for (t in times.toList()) {
            val row = layoutInflater.inflate(R.layout.item_time, timesBox, false)
            row.findViewById<TextView>(R.id.tvTime).apply { text = t; setOnClickListener { pickTime(t) } }
            row.findViewById<ImageButton>(R.id.btnRemove).setOnClickListener { times.remove(t); renderTimes() }
            timesBox.addView(row)
        }
    }

    private fun save() {
        val name = etName.text.toString().trim()
        val dose = etDose.text.toString().replace(',', '.').toDoubleOrNull()
        if (name.isEmpty()) { toast("Informe o nome do remédio"); return }
        if (dose == null || dose <= 0) { toast("Informe a dosagem"); return }
        if (times.isEmpty()) { toast("Adicione pelo menos um horário"); return }
        var days = 0
        dayChips.forEachIndexed { i, ch -> if (ch.isChecked) days = days or (1 shl i) }
        if (days == 0) { toast("Escolha pelo menos um dia da semana"); return }
        if (endDate.isNotEmpty() && endDate < DoseLog.dayKey(System.currentTimeMillis())) { toast("A data final já passou"); return }
        val contact = etContact.text.toString().trim()
        pending = Med(editing?.id ?: System.currentTimeMillis(), name,
            toggle.checkedButtonId == R.id.btnLiquid, dose, times.toMutableList(), contact, editing?.enabled ?: true, false, editing?.profileId ?: Profiles.currentId(this), days, endDate)
        val needSms = contact.isNotEmpty() && !contact.contains("@") &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED
        if (needSms) smsPerm.launch(Manifest.permission.SEND_SMS) else persist()
    }

    private fun persist() {
        val m = pending ?: return
        val all = Store.load(this)
        val i = all.indexOfFirst { it.id == m.id }
        if (i >= 0) all[i] = m else all.add(m)
        Store.save(this, all)
        Scheduler.schedule(this, m)
        Sync.pushState(this)
        toast("Lembrete salvo ✓")
        finish()
    }

    private fun confirmDelete(m: Med) {
        MaterialAlertDialogBuilder(this).setTitle("Excluir ${m.name}?")
            .setPositiveButton("Excluir") { _, _ ->
                Scheduler.cancelAll(this, m.id)
                Store.save(this, Store.load(this).filter { it.id != m.id })
                Sync.pushState(this)
                finish()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun archive(m: Med) {
        val all = Store.load(this)
        all.find { it.id == m.id }?.archived = true
        Store.save(this, all)
        Scheduler.cancelAll(this, m.id)
        Sync.pushState(this)
        toast("Remédio arquivado")
        finish()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
