package com.hilario.remedios

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

class MainActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private lateinit var tvPatient: TextView
    private lateinit var empty: View
    private lateinit var cardWarn: View
    private lateinit var tvWarn: TextView
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { updateWarn() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        list = findViewById(R.id.list); tvPatient = findViewById(R.id.tvPatient)
        empty = findViewById(R.id.empty); cardWarn = findViewById(R.id.cardWarn); tvWarn = findViewById(R.id.tvWarn)
        findViewById<View>(R.id.fabAdd).setOnClickListener { startActivity(Intent(this, EditActivity::class.java)) }
        tvPatient.setOnClickListener { askPatient() }
        cardWarn.setOnClickListener { fixPermission() }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        findViewById<View>(R.id.btnInvite).setOnClickListener { invite() }
        Scheduler.rescheduleAll(this)
        Sync.pushState(this)
    }

    override fun onResume() {
        super.onResume()
        render(); updateWarn()
    }

    private fun render() {
        val p = Store.patient(this)
        tvPatient.text = if (p.isBlank()) "Toque para informar o nome do paciente" else "Paciente: $p  ✎"
        val meds = Store.load(this)
        list.removeAllViews()
        empty.visibility = if (meds.isEmpty()) View.VISIBLE else View.GONE
        for (m in meds) {
            val v = layoutInflater.inflate(R.layout.item_med, list, false)
            v.findViewById<ImageView>(R.id.ivIcon).setImageResource(if (m.liquid) R.drawable.ic_drop else R.drawable.ic_capsule)
            v.findViewById<TextView>(R.id.tvName).text = m.name
            v.findViewById<TextView>(R.id.tvDose).text = m.doseText()
            v.findViewById<TextView>(R.id.tvTimes).text = m.times.sorted().joinToString("  ·  ")
            val sw = v.findViewById<MaterialSwitch>(R.id.sw)
            sw.isChecked = m.enabled
            sw.setOnCheckedChangeListener { _, on ->
                val all = Store.load(this)
                all.find { it.id == m.id }?.let { it.enabled = on; Scheduler.schedule(this, it) }
                Store.save(this, all)
                Sync.pushState(this)
            }
            v.setOnClickListener { startActivity(Intent(this, EditActivity::class.java).putExtra("id", m.id)) }
            list.addView(v)
        }
    }

    private fun updateWarn() {
        val nm = getSystemService(NotificationManager::class.java)
        val notifOk = NotificationManagerCompat.from(this).areNotificationsEnabled()
        val dndOk = nm.isNotificationPolicyAccessGranted
        cardWarn.visibility = if (notifOk && dndOk) View.GONE else View.VISIBLE
        tvWarn.text = if (!notifOk) "⚠️ Notificações desativadas. Toque para ativar."
        else "🔔 Toque aqui e permita “Não perturbe” para o alarme tocar mesmo no silencioso."
    }

    private fun fixPermission() {
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled())
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        else startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
    }

    private fun invite() {
        val et = EditText(this)
        et.hint = "https://seu-site.netlify.app"
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        et.setText(Sync.baseUrl(this))
        MaterialAlertDialogBuilder(this).setTitle("Endereço do seu site Netlify")
            .setMessage("Cole o endereço do site que você criou. O link de convite é gerado a partir dele.")
            .setView(et)
            .setPositiveButton("Compartilhar link") { _, _ ->
                Sync.setBaseUrl(this, et.text.toString())
                if (Sync.baseUrl(this).isNotBlank()) {
                    Sync.pushState(this)
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "Acompanhe meus remédios por aqui: " + Sync.link(this))
                    startActivity(Intent.createChooser(send, "Convidar alguém"))
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun askPatient() {
        val et = EditText(this)
        et.hint = "Nome do paciente"; et.setText(Store.patient(this))
        MaterialAlertDialogBuilder(this).setTitle("Quem toma os remédios?").setView(et)
            .setPositiveButton("Salvar") { _, _ -> Store.setPatient(this, et.text.toString().trim()); Sync.pushState(this); render() }
            .setNegativeButton("Cancelar", null).show()
    }
}
