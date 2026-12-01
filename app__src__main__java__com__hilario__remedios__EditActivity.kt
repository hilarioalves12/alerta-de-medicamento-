package com.hilario.remedios

import android.Manifest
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.Locale

class EditActivity : AppCompatActivity() {
    private var editing: Med? = null
    private var pending: Med? = null
    private val times = mutableListOf<String>()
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
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        toggle.addOnButtonCheckedListener { _, id, checked -> if (checked) setType(id == R.id.btnLiquid) }
        toggle.check(R.id.btnCapsule); setType(false)
        findViewById<View>(R.id.btnAddTime).setOnClickListener { pickTime(null) }
        findViewById<View>(R.id.btnSave).setOnClickListener { save() }

        val id = intent.getLongExtra("id", -1)
        editing = Store.load(this).find { it.id == id }
        editing?.let { m ->
            findViewById<TextView>(R.id.tvTitle).text = "Editar remédio"
            etName.setText(m.name); etContact.setText(m.contact)
            etDose.setText(m.doseShort().substringBefore(" "))
            toggle.check(if (m.liquid) R.id.btnLiquid else R.id.btnCapsule)
            times.addAll(m.times)
            findViewById<View>(R.id.btnDelete).apply {
                visibility = View.VISIBLE
                setOnClickListener { confirmDelete(m) }
            }
            findViewById<View>(R.id.btnArchive).apply {
                visibility = View.VISIBLE
                setOnClickListener { archive(m) }
            }
        }
        renderTimes()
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
        val contact = etContact.text.toString().trim()
        pending = Med(editing?.id ?: System.currentTimeMillis(), name,
            toggle.checkedButtonId == R.id.btnLiquid, dose, times.toMutableList(), contact, editing?.enabled ?: true, false, editing?.profileId ?: Profiles.currentId(this))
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
