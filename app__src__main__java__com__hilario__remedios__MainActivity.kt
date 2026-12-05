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
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private lateinit var groups: LinearLayout
    private lateinit var tvAll: TextView
    private var allOpen = false
    private lateinit var listArchived: LinearLayout
    private lateinit var tvPatient: TextView
    private lateinit var tvProgress: TextView
    private lateinit var tvProgressNote: TextView
    private lateinit var tvArchived: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var empty: View
    private lateinit var cardWarn: View
    private lateinit var tvWarn: TextView
    private var archivedOpen = false
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { updateWarn() }
    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) doExport(uri)
    }
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) doImport(uri)
    }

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
        setContentView(R.layout.activity_main)
        list = findViewById(R.id.list); listArchived = findViewById(R.id.listArchived)
        groups = findViewById(R.id.groups); tvAll = findViewById(R.id.tvAll)
        tvAll.setOnClickListener { allOpen = !allOpen; render() }
        tvPatient = findViewById(R.id.tvPatient); tvProgress = findViewById(R.id.tvProgress)
        tvProgressNote = findViewById(R.id.tvProgressNote); tvArchived = findViewById(R.id.tvArchived)
        progress = findViewById(R.id.progress)
        empty = findViewById(R.id.empty); cardWarn = findViewById(R.id.cardWarn); tvWarn = findViewById(R.id.tvWarn)
        findViewById<View>(R.id.fabAdd).setOnClickListener { startActivity(Intent(this, EditActivity::class.java)) }
        findViewById<View>(R.id.btnHistory).setOnClickListener { startActivity(Intent(this, CalendarActivity::class.java)) }
        findViewById<View>(R.id.btnMeasures).setOnClickListener { startActivity(Intent(this, MeasuresActivity::class.java)) }
        findViewById<View>(R.id.btnInvite).setOnClickListener { invite() }
        findViewById<View>(R.id.cardProfile).setOnClickListener { profileMenu() }
        findViewById<View>(R.id.tvBackup).setOnClickListener { backupMenu() }
        cardWarn.setOnClickListener { fixPermission() }
        tvArchived.setOnClickListener { archivedOpen = !archivedOpen; render() }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        Scheduler.rescheduleAll(this)
        Sync.pushState(this)
        if (!Profiles.asked(this)) firstProfile()
    }

    override fun onResume() {
        super.onResume()
        archiveEnded()
        val app = applicationContext
        Thread { DayHistory.finalize(app) }.start()
        render(); updateWarn()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun render() {
        val curId = Profiles.currentId(this)
        val pname = Profiles.name(this, curId)
        tvPatient.text = pname
        findViewById<TextView>(R.id.tvAvatar).text = pname.trim().take(1).uppercase()
        val all = Store.load(this).filter { it.profileId == curId }
        val meds = all.filter { !it.archived }
        val arch = all.filter { it.archived }
        val taken = DoseLog.todayKeys(this)

        groups.removeAllViews()
        list.removeAllViews()
        empty.visibility = if (meds.isEmpty()) View.VISIBLE else View.GONE

        // ---- hoje: agrupado por período (manhã/tarde/noite) e por horário ----
        val entries = meds.filter { it.enabled && it.activeToday() }.flatMap { m -> m.times.map { t -> Pair(m, t) } }
        val byTime = entries.groupBy { it.second }.toSortedMap(compareBy<String> { sortKey(it) })
        val periodNames = listOf("🌅  Manhã", "☀️  Tarde", "🌙  Noite")
        if (entries.isEmpty() && meds.isNotEmpty()) {
            val t = layoutInflater.inflate(R.layout.item_period, groups, false) as TextView
            t.text = "Nenhuma dose prevista para hoje."
            groups.addView(t)
        }
        for (p in 0..2) {
            val times = byTime.keys.filter { periodOf(it) == p }
            if (times.isEmpty()) continue
            val inP = times.flatMap { byTime[it] ?: emptyList() }
            val doneP = inP.count { "${it.first.id}|${it.second}" in taken }
            val title = layoutInflater.inflate(R.layout.item_period, groups, false) as TextView
            title.text = periodNames[p] + "  ·  " + doneP + "/" + inP.size
            groups.addView(title)
            for (t in times) {
                val group = byTime[t] ?: continue
                val card = layoutInflater.inflate(R.layout.item_timecard, groups, false)
                val allDone = group.all { "${it.first.id}|$t" in taken }
                card.findViewById<TextView>(R.id.tvTime).text = t
                card.findViewById<TextView>(R.id.tvCount).text =
                    if (allDone) "✅ tudo tomado" else group.size.toString() + (if (group.size == 1) " remédio" else " remédios")
                card.alpha = if (allDone) 0.75f else 1f
                val btnAll = card.findViewById<View>(R.id.btnAll)
                btnAll.visibility = if (allDone || group.size < 2) View.GONE else View.VISIBLE
                btnAll.setOnClickListener {
                    for ((m, tt) in group) if ("${m.id}|$tt" !in taken) toggleDose(m, tt, true)
                    render()
                }
                val rows = card.findViewById<LinearLayout>(R.id.rows)
                for ((m, tt) in group) {
                    val row = layoutInflater.inflate(R.layout.item_dose, rows, false)
                    row.findViewById<TextView>(R.id.tvIcon).text = if (m.liquid) "💧" else "💊"
                    row.findViewById<TextView>(R.id.tvName).text = m.name
                    row.findViewById<TextView>(R.id.tvDose).text = m.doseText()
                    val cb = row.findViewById<MaterialCheckBox>(R.id.cb)
                    cb.isChecked = "${m.id}|$tt" in taken
                    cb.setOnCheckedChangeListener { _, on ->
                        toggleDose(m, tt, on)
                        groups.post { render() }
                    }
                    row.setOnClickListener { startActivity(Intent(this, EditActivity::class.java).putExtra("id", m.id)) }
                    rows.addView(row)
                }
                groups.addView(card)
            }
        }

        // ---- todos os remédios (cadastro): liga/desliga, editar ----
        tvAll.visibility = if (meds.isEmpty()) View.GONE else View.VISIBLE
        tvAll.text = "💊  Todos os remédios (" + meds.size + ")  " + (if (allOpen) "▴" else "▾")
        list.visibility = if (allOpen && meds.isNotEmpty()) View.VISIBLE else View.GONE
        for (m in meds) {
            val v = layoutInflater.inflate(R.layout.item_med, list, false)
            v.findViewById<ImageView>(R.id.ivIcon).setImageResource(if (m.liquid) R.drawable.ic_drop else R.drawable.ic_capsule)
            v.findViewById<TextView>(R.id.tvName).text = m.name
            v.findViewById<TextView>(R.id.tvDose).text = m.doseText() + "\n" + m.scheduleText()
            v.findViewById<View>(R.id.chips).visibility = View.GONE
            v.findViewById<TextView>(R.id.tvTimes).apply {
                text = (if (m.activeToday()) "" else "Hoje não é dia deste remédio\n") + "Horários: " + m.times.sorted().joinToString(" · ")
                visibility = View.VISIBLE
            }
            v.alpha = if (m.enabled) 1f else 0.55f
            val sw = v.findViewById<MaterialSwitch>(R.id.sw)
            sw.isChecked = m.enabled
            sw.setOnCheckedChangeListener { _, on ->
                val cur = Store.load(this)
                cur.find { it.id == m.id }?.let { it.enabled = on; Scheduler.schedule(this, it) }
                Store.save(this, cur)
                Sync.pushState(this)
                v.alpha = if (on) 1f else 0.55f
                groups.post { render() }
            }
            v.setOnClickListener { startActivity(Intent(this, EditActivity::class.java).putExtra("id", m.id)) }
            list.addView(v)
        }

        listArchived.removeAllViews()
        tvArchived.visibility = if (arch.isEmpty()) View.GONE else View.VISIBLE
        tvArchived.text = "📦  Arquivados (" + arch.size + ")  " + (if (archivedOpen) "▴" else "▾")
        listArchived.visibility = if (archivedOpen && arch.isNotEmpty()) View.VISIBLE else View.GONE
        for (m in arch) {
            val v = layoutInflater.inflate(R.layout.item_med, listArchived, false)
            v.findViewById<ImageView>(R.id.ivIcon).setImageResource(if (m.liquid) R.drawable.ic_drop else R.drawable.ic_capsule)
            v.findViewById<TextView>(R.id.tvName).text = m.name
            v.findViewById<TextView>(R.id.tvDose).text = m.doseText()
            v.findViewById<View>(R.id.chips).visibility = View.GONE
            v.findViewById<View>(R.id.sw).visibility = View.GONE
            v.findViewById<TextView>(R.id.tvTimes).apply { text = "Toque para restaurar ou excluir"; visibility = View.VISIBLE }
            v.alpha = 0.8f
            v.setOnClickListener { archivedDialog(m) }
            listArchived.addView(v)
        }
        updateProgress()
    }

    private fun periodOf(t: String): Int {
        val h = t.substring(0, 2).toInt()
        return if (h in 5..11) 0 else if (h in 12..17) 1 else 2
    }

    // madrugada (00h-04h59) vem depois das 23h dentro da noite
    private fun sortKey(t: String): Int {
        val h = t.substring(0, 2).toInt()
        return (if (h < 5) h + 24 else h) * 60 + t.substring(3, 5).toInt()
    }

    private fun toggleDose(m: Med, time: String, on: Boolean) {
        if (on) {
            if (DoseLog.add(this, m, time)) {
                val app = applicationContext
                Thread { Sync.event(app, "taken", m, time) }.start()
            }
            val idx = m.times.indexOf(time)
            if (idx >= 0) NotificationManagerCompat.from(this).cancel(Scheduler.code(m.id, idx))
        } else {
            DoseLog.remove(this, m.id, time)
            Sync.pushState(this)
        }
        updateProgress()
    }

    private fun updateProgress() {
        val meds = Store.load(this).filter { !it.archived && it.enabled && it.activeToday() && it.profileId == Profiles.currentId(this) }
        val taken = DoseLog.todayKeys(this)
        var total = 0
        var done = 0
        for (m in meds) for (t in m.times) { total++; if ("${m.id}|$t" in taken) done++ }
        progress.setProgressCompat(if (total == 0) 0 else done * 100 / total, true)
        tvProgress.text = if (total == 0) "Sem doses hoje" else "$done de $total doses"
        tvProgressNote.text = when {
            total == 0 -> "Cadastre um remédio para começar."
            done == total -> "🎉 Tudo em dia hoje!"
            else -> "Faltam ${total - done}. Toque no horário para marcar como tomado."
        }
    }

    private fun archivedDialog(m: Med) {
        MaterialAlertDialogBuilder(this).setTitle(m.name)
            .setItems(arrayOf("Restaurar", "Excluir definitivamente")) { _, which ->
                val cur = Store.load(this)
                if (which == 0) {
                    cur.find { it.id == m.id }?.let { it.archived = false; Scheduler.schedule(this, it) }
                } else {
                    cur.removeAll { it.id == m.id }
                    Scheduler.cancelAll(this, m.id)
                }
                Store.save(this, cur)
                Sync.pushState(this)
                render()
            }.setNegativeButton("Cancelar", null).show()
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
                    Sync.pushState(this) { r ->
                        runOnUiThread {
                            Toast.makeText(this, if (r == "ok") "Sincronizado com o site ✓" else "Falha ao sincronizar: $r",
                                Toast.LENGTH_LONG).show()
                        }
                    }
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "Acompanhe os remédios de " + Profiles.name(this, Profiles.currentId(this)) + " por aqui: " + Sync.link(this))
                    startActivity(Intent.createChooser(send, "Convidar alguém"))
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun backupMenu() {
        MaterialAlertDialogBuilder(this).setTitle("Backup")
            .setItems(arrayOf("💾  Exportar backup", "📥  Importar backup")) { _, which ->
                if (which == 0) {
                    val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    exportLauncher.launch("remedios-backup-$day.json")
                } else {
                    MaterialAlertDialogBuilder(this).setTitle("Importar backup?")
                        .setMessage("Isso substitui os remédios e o histórico atuais pelos do arquivo.")
                        .setPositiveButton("Escolher arquivo") { _, _ -> importLauncher.launch(arrayOf("*/*")) }
                        .setNegativeButton("Cancelar", null).show()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun doExport(uri: android.net.Uri) {
        try {
            contentResolver.openOutputStream(uri)?.use { it.write(Backup.export(this).toByteArray()) }
            Toast.makeText(this, "Backup salvo ✓", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Não foi possível salvar o backup", Toast.LENGTH_LONG).show()
        }
    }

    private fun doImport(uri: android.net.Uri) {
        val text = try {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        } catch (e: Exception) { null }
        if (text != null && Backup.import(this, text)) {
            Scheduler.rescheduleAll(this)
            Sync.pushState(this)
            render()
            Toast.makeText(this, "Backup restaurado ✓", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "Arquivo de backup inválido", Toast.LENGTH_LONG).show()
        }
    }

    private fun nameDialog(title: String, initial: String, onOk: (String) -> Unit) {
        val et = EditText(this)
        et.hint = "Nome"
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        et.setText(initial)
        et.setSelection(et.text.length)
        MaterialAlertDialogBuilder(this).setTitle(title).setView(et)
            .setPositiveButton("Salvar") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isNotEmpty()) onOk(n)
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun firstProfile() {
        Profiles.setAsked(this)
        val id = Profiles.currentId(this)
        val now = Profiles.name(this, id)
        nameDialog("Quem vai tomar os remédios?", if (now == "Meu perfil") "" else now) { n ->
            Profiles.rename(this, id, n)
            Sync.pushState(this)
            render()
        }
    }

    private fun profileMenu() {
        val ps = Profiles.all(this)
        val cur = Profiles.currentId(this)
        val items = ps.map { (if (it.id == cur) "✓  " else "      ") + it.name }.toMutableList()
        items.add("➕  Novo perfil")
        items.add("✏️  Renomear este perfil")
        items.add("⏱  Alerta de dose esquecida: " + graceLabel())
        if (ps.size > 1) items.add("🗑  Excluir este perfil")
        MaterialAlertDialogBuilder(this).setTitle("Perfis")
            .setItems(items.toTypedArray()) { _, which ->
                if (which < ps.size) {
                    Profiles.setCurrent(this, ps[which].id)
                    render()
                } else if (which == ps.size) {
                    nameDialog("Novo perfil", "") { n ->
                        val id = Profiles.add(this, n)
                        Profiles.setCurrent(this, id)
                        Sync.pushState(this)
                        render()
                    }
                } else if (which == ps.size + 1) {
                    nameDialog("Renomear perfil", Profiles.name(this, cur)) { n ->
                        Profiles.rename(this, cur, n)
                        Sync.pushState(this)
                        render()
                    }
                } else if (which == ps.size + 2) {
                    graceDialog()
                } else {
                    confirmDeleteProfile(cur)
                }
            }.setNegativeButton("Fechar", null).show()
    }

    private fun graceLabel(): String {
        val g = Sync.grace(this)
        return if (g <= 0) "desativado" else if (g >= 60) (g / 60).toString() + " h" else "$g min"
    }

    private fun graceDialog() {
        val opts = arrayOf("15 minutos", "30 minutos", "1 hora", "Desativar")
        val vals = intArrayOf(15, 30, 60, 0)
        MaterialAlertDialogBuilder(this).setTitle("Avisar o acompanhante se a dose não for registrada")
            .setItems(opts) { _, which ->
                Sync.setGrace(this, vals[which])
                Sync.pushState(this)
                Toast.makeText(this, "Alerta: " + opts[which], Toast.LENGTH_SHORT).show()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun archiveEnded() {
        val today = DoseLog.dayKey(System.currentTimeMillis())
        val all = Store.load(this)
        val ended = all.filter { !it.archived && it.endDate.isNotEmpty() && it.endDate < today }
        if (ended.isEmpty()) return
        ended.forEach { it.archived = true; Scheduler.cancelAll(this, it.id) }
        Store.save(this, all)
        Sync.pushState(this)
        Toast.makeText(this, "Tratamento encerrado e arquivado: " + ended.joinToString { it.name }, Toast.LENGTH_LONG).show()
    }

    private fun confirmDeleteProfile(id: Long) {
        MaterialAlertDialogBuilder(this).setTitle("Excluir " + Profiles.name(this, id) + "?")
            .setMessage("Os remédios e o histórico deste perfil serão apagados.")
            .setPositiveButton("Excluir") { _, _ ->
                Store.load(this).filter { it.profileId == id }.forEach { Scheduler.cancelAll(this, it.id) }
                Profiles.delete(this, id)
                Sync.pushState(this)
                render()
            }.setNegativeButton("Cancelar", null).show()
    }
}
