package com.hilario.remedios

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

// Uma dose prevista para um dia. at = 0 -> não tomada
data class DayDose(val med: String, val dose: String, val time: String, val at: Long)

object DayHistory {
    private const val DAY = 86_400_000L
    private fun prefs(c: Context) = c.getSharedPreferences("remedios", Context.MODE_PRIVATE)

    fun dowOf(day: String): Int {
        val c = Calendar.getInstance()
        c.set(day.substring(0, 4).toInt(), day.substring(5, 7).toInt() - 1, day.substring(8, 10).toInt(), 12, 0, 0)
        return c.get(Calendar.DAY_OF_WEEK) - 1
    }

    // chave: "perfil|yyyy-MM-dd"
    fun loadSnaps(c: Context): MutableMap<String, List<DayDose>> {
        val o = JSONObject(prefs(c).getString("days", "{}") ?: "{}")
        val out = mutableMapOf<String, List<DayDose>>()
        for (k in o.keys()) {
            val a = o.getJSONArray(k)
            val l = mutableListOf<DayDose>()
            for (i in 0 until a.length()) {
                val x = a.getJSONObject(i)
                l.add(DayDose(x.getString("n"), x.getString("d"), x.getString("t"), x.getLong("a")))
            }
            out[k] = l
        }
        return out
    }

    private fun saveSnaps(c: Context, m: Map<String, List<DayDose>>) {
        val keep = m.entries.sortedBy { it.key.substringAfter('|') }.takeLast(2500)
        val o = JSONObject()
        for ((k, l) in keep) {
            val a = JSONArray()
            for (x in l) a.put(JSONObject().put("n", x.med).put("d", x.dose).put("t", x.time).put("a", x.at))
            o.put(k, a)
        }
        prefs(c).edit().putString("days", o.toString()).apply()
    }

    fun removeProfile(c: Context, pid: Long) {
        saveSnaps(c, loadSnaps(c).filterKeys { !it.startsWith("$pid|") })
    }

    // Doses de um dia, calculadas pela agenda dos remédios + doses tomadas.
    fun compute(day: String, meds: List<Med>, log: List<Dose>): List<DayDose> {
        val dow = dowOf(day)
        val taken = log.filter { DoseLog.dayKey(it.at) == day }
        val used = HashSet<Dose>()
        val out = mutableListOf<DayDose>()
        for (m in meds) {
            if (!m.enabled) continue
            if (m.id > 1_000_000_000_000L && DoseLog.dayKey(m.id) > day) continue // cadastrado depois desse dia
            if (!m.activeOn(day, dow)) continue
            for (t in m.times) {
                val d = taken.find { it.medId == m.id && it.time == t }
                if (d != null) used.add(d)
                out.add(DayDose(m.name, m.doseShort(), t, d?.at ?: 0L))
            }
        }
        for (d in taken) if (d !in used) out.add(DayDose(d.name, d.dose, d.time, d.at)) // remédios removidos/arquivados
        return out.sortedBy { it.time }
    }

    // Congela o resumo dos dias que já passaram (últimos 60), para o histórico não mudar se a agenda mudar depois.
    fun finalize(c: Context) {
        val snaps = loadSnaps(c)
        val meds = Store.load(c).filter { !it.archived }
        val log = DoseLog.load(c)
        var changed = false
        val now = System.currentTimeMillis()
        for (p in Profiles.all(c)) {
            val pm = meds.filter { it.profileId == p.id }
            val pl = log.filter { it.profileId == p.id }
            for (i in 1..60) {
                val day = DoseLog.dayKey(now - i * DAY)
                val key = "${p.id}|$day"
                if (snaps.containsKey(key)) continue
                val list = compute(day, pm, pl)
                if (list.isNotEmpty()) { snaps[key] = list; changed = true }
            }
        }
        if (changed) saveSnaps(c, snaps)
    }
}

// Carrega tudo uma vez e responde por dia (snapshot, se existir; senão cálculo ao vivo)
class DayData(c: Context, private val pid: Long) {
    private val snaps = DayHistory.loadSnaps(c)
    private val log = DoseLog.load(c).filter { it.profileId == pid }
    private val meds = Store.load(c).filter { it.profileId == pid && !it.archived }

    fun doses(day: String): List<DayDose> = snaps["$pid|$day"] ?: DayHistory.compute(day, meds, log)
}
