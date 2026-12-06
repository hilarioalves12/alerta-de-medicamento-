package com.hilario.remedios

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Relatório em PDF do perfil ativo (PdfDocument do Android, sem bibliotecas extras)
object ReportPdf {
    private class Line(
        val text: String, val size: Float, val bold: Boolean = false,
        val indent: Float = 0f, val red: Boolean = false, val gap: Float = 0f
    )

    fun write(c: Context, days: Int, out: OutputStream) {
        val pid = Profiles.currentId(c)
        val dd = DayData(c, pid)
        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L
        val loc = Locale("pt", "BR")
        val fDate = SimpleDateFormat("dd/MM/yyyy", loc)
        val fDow = SimpleDateFormat("EEE", loc)
        val fHm = SimpleDateFormat("HH:mm", loc)
        val today = DoseLog.dayKey(now)
        val nowHm = fHm.format(Date(now))

        var done = 0
        var total = 0
        var fullDays = 0
        var daysWith = 0
        val dayLines = mutableListOf<Line>()
        for (i in 0 until days) {
            val t = now - i * dayMs
            val key = DoseLog.dayKey(t)
            val list = dd.doses(key)
            if (list.isEmpty()) continue
            val d = list.count { it.at > 0 }
            val past = key < today
            if (past) {
                done += d; total += list.size; daysWith++
                if (d == list.size) fullDays++
            }
            dayLines.add(Line(fDate.format(Date(t)) + " (" + fDow.format(Date(t)) + ")  -  " + d + " de " + list.size + " doses",
                11f, bold = true, red = past && d < list.size, gap = 8f))
            for (x in list) {
                val upcoming = key == today && x.time > nowHm
                val st = if (x.at > 0) "tomado às " + fHm.format(Date(x.at)) else if (upcoming) "previsto" else "NÃO TOMADO"
                dayLines.add(Line(x.time + "   " + x.med + " " + x.dose + "  -  " + st, 10f, indent = 14f, red = x.at == 0L && !upcoming))
            }
        }

        val lines = mutableListOf<Line>()
        lines.add(Line("Relatório de medicamentos", 20f, bold = true))
        lines.add(Line("Paciente: " + Profiles.name(c, pid), 13f, bold = true, gap = 4f))
        lines.add(Line("Período: últimos " + days + " dias  ·  gerado em " + fDate.format(Date(now)) + " " + fHm.format(Date(now)), 10f))
        lines.add(Line("Resumo", 14f, bold = true, gap = 14f))
        lines.add(Line(
            if (total > 0) "Adesão: " + (done * 100 / total) + "% (" + done + " de " + total + " doses tomadas)  ·  Dias completos: " + fullDays + " de " + daysWith
            else "Sem doses previstas no período.", 11f))
        lines.add(Line("Remédios cadastrados", 14f, bold = true, gap = 14f))
        val meds = Store.load(c).filter { it.profileId == pid && !it.archived }
        if (meds.isEmpty()) lines.add(Line("Nenhum remédio cadastrado.", 10f))
        for (m in meds) {
            val paused = if (m.enabled) "" else "  (pausado)"
            lines.add(Line("- " + m.name + " " + m.doseText() + "  |  horários: " + m.times.sorted().joinToString(", ") +
                "  |  " + m.scheduleText() + paused, 10f, indent = 8f))
        }
        lines.add(Line("Dia a dia", 14f, bold = true, gap = 14f))
        if (dayLines.isEmpty()) lines.add(Line("Nenhuma dose no período.", 10f))
        lines.addAll(dayLines)
        val ms = Measures.forProfile(c, pid).filter { it.at >= now - days * dayMs }
        lines.add(Line("Aferições", 14f, bold = true, gap = 14f))
        if (ms.isEmpty()) lines.add(Line("Nenhuma aferição no período.", 10f))
        for (m in ms) {
            lines.add(Line(fDate.format(Date(m.at)) + " " + fHm.format(Date(m.at)) + "   " + Measures.label(m.type) + ": " + Measures.value(m),
                10f, indent = 8f))
        }
        render(lines, out)
    }

    private fun render(lines: List<Line>, out: OutputStream) {
        val doc = PdfDocument()
        val w = 595
        val h = 842
        val margin = 40f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var num = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, num).create())
        var y = margin
        for (l in lines) {
            paint.textSize = l.size
            paint.typeface = if (l.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.color = if (l.red) Color.parseColor("#DC2626") else Color.BLACK
            val lh = l.size * 1.45f
            val maxW = w - margin * 2 - l.indent
            var rest = l.text
            y += l.gap
            while (rest.isNotEmpty()) {
                val n = paint.breakText(rest, true, maxW, null).coerceAtLeast(1)
                if (y + lh > h - margin) {
                    doc.finishPage(page)
                    num++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, num).create())
                    y = margin
                }
                y += lh
                page.canvas.drawText(rest.substring(0, n), margin + l.indent, y - l.size * 0.3f, paint)
                rest = rest.substring(n).trimStart()
            }
        }
        doc.finishPage(page)
        doc.writeTo(out)
        doc.close()
    }
}
