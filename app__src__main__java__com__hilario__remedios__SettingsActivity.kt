package com.hilario.remedios

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsActivity : AppCompatActivity() {
    private var pdfDays = 30
    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) doExport(uri)
    }
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) doImport(uri)
    }
    private val pdfLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) doPdf(uri)
    }

    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnExport).setOnClickListener { exportLauncher.launch("remedios-backup-" + today() + ".json") }
        findViewById<View>(R.id.btnImport).setOnClickListener {
            MaterialAlertDialogBuilder(this).setTitle("Importar backup?")
                .setMessage("Isso substitui os remédios, o histórico e os perfis atuais pelos do arquivo.")
                .setPositiveButton("Escolher arquivo") { _, _ -> importLauncher.launch(arrayOf("*/*")) }
                .setNegativeButton("Cancelar", null).show()
        }
        findViewById<View>(R.id.btnPdf).setOnClickListener { pdfDialog() }
        findViewById<View>(R.id.btnClear).setOnClickListener { confirmClear() }
    }

    private fun pdfDialog() {
        val opts = arrayOf("Últimos 7 dias", "Últimos 30 dias", "Últimos 90 dias")
        val vals = intArrayOf(7, 30, 90)
        MaterialAlertDialogBuilder(this).setTitle("Relatório em PDF")
            .setItems(opts) { _, which ->
                pdfDays = vals[which]
                pdfLauncher.launch("relatorio-remedios-" + today() + ".pdf")
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun doPdf(uri: Uri) {
        try {
            contentResolver.openOutputStream(uri)?.use { ReportPdf.write(this, pdfDays, it) }
            Toast.makeText(this, "PDF salvo ✓", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Não foi possível gerar o PDF", Toast.LENGTH_LONG).show()
        }
    }

    private fun doExport(uri: Uri) {
        try {
            contentResolver.openOutputStream(uri)?.use { it.write(Backup.export(this).toByteArray()) }
            Toast.makeText(this, "Backup salvo ✓", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Não foi possível salvar o backup", Toast.LENGTH_LONG).show()
        }
    }

    private fun doImport(uri: Uri) {
        val text = try {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        } catch (e: Exception) { null }
        if (text != null && Backup.import(this, text)) {
            Scheduler.rescheduleAll(this)
            Sync.pushState(this)
            Toast.makeText(this, "Backup restaurado ✓", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "Arquivo de backup inválido", Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmClear() {
        MaterialAlertDialogBuilder(this).setTitle("Limpar todos os dados?")
            .setMessage("Apaga remédios, histórico, aferições, perfis e as configurações de convite, no app e no site. Os links de acompanhamento atuais deixam de funcionar. Isso não pode ser desfeito. Exporte um backup antes se quiser guardar.")
            .setPositiveButton("Continuar") { _, _ ->
                MaterialAlertDialogBuilder(this).setTitle("Tem certeza?")
                    .setMessage("Todos os dados serão apagados agora.")
                    .setPositiveButton("Apagar tudo") { _, _ -> clearAll() }
                    .setNegativeButton("Cancelar", null).show()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun clearAll() {
        val app = applicationContext
        Thread {
            try { Sync.clearRemote(app) } catch (_: Exception) {}
            runOnUiThread {
                try { Store.load(app).forEach { Scheduler.cancelAll(app, it.id) } } catch (_: Exception) {}
                NotificationManagerCompat.from(app).cancelAll()
                app.getSharedPreferences("remedios", MODE_PRIVATE).edit().clear().apply()
                app.getSharedPreferences("sync", MODE_PRIVATE).edit().clear().apply()
                Toast.makeText(app, "Dados apagados", Toast.LENGTH_LONG).show()
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            }
        }.start()
    }
}
