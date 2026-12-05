package com.hilario.remedios

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class Med(
    val id: Long,
    var name: String,
    var liquid: Boolean,
    var amount: Double,
    var times: MutableList<String>,
    var contact: String,
    var enabled: Boolean = true,
    var archived: Boolean = false,
    var profileId: Long = 1L,
    var days: Int = 127,
    var endDate: String = ""
) {
    private fun amt() = if (amount % 1.0 == 0.0) amount.toLong().toString() else amount.toString()
    fun doseShort() = amt() + if (liquid) " ml" else " mg"
    fun doseText() = doseShort() + if (liquid) " · líquido" else " · cápsula"

    // days: bits 0..6 = dom..sáb. endDate: "yyyy-MM-dd" ou vazio (contínuo)
    fun activeOn(dayKey: String, dow: Int): Boolean =
        ((days shr dow) and 1) == 1 && (endDate.isEmpty() || dayKey <= endDate)

    fun activeToday(): Boolean {
        val c = Calendar.getInstance()
        return activeOn(DoseLog.dayKey(c.timeInMillis), c.get(Calendar.DAY_OF_WEEK) - 1)
    }

    fun scheduleText(): String {
        val names = listOf("Dom", "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb")
        val base = if ((days and 127) == 127) "Todos os dias"
            else names.filterIndexed { i, _ -> ((days shr i) and 1) == 1 }.joinToString(" · ")
        return if (endDate.length == 10) base + " · até " + endDate.substring(8, 10) + "/" + endDate.substring(5, 7) else base
    }
}

object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("remedios", Context.MODE_PRIVATE)

    fun load(c: Context): MutableList<Med> {
        val arr = JSONArray(prefs(c).getString("meds", "[]") ?: "[]")
        val out = mutableListOf<Med>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val t = o.getJSONArray("times")
            val times = mutableListOf<String>()
            for (j in 0 until t.length()) times.add(t.getString(j))
            out.add(Med(o.getLong("id"), o.getString("name"), o.getBoolean("liquid"),
                o.getDouble("amount"), times, o.optString("contact", ""),
                o.optBoolean("enabled", true), o.optBoolean("archived", false), o.optLong("profileId", 1L),
                o.optInt("days", 127), o.optString("end", "")))
        }
        return out
    }

    fun save(c: Context, list: List<Med>) {
        val arr = JSONArray()
        for (m in list) arr.put(JSONObject()
            .put("id", m.id).put("name", m.name).put("liquid", m.liquid).put("amount", m.amount)
            .put("times", JSONArray(m.times)).put("contact", m.contact)
            .put("enabled", m.enabled).put("archived", m.archived).put("profileId", m.profileId)
            .put("days", m.days).put("end", m.endDate))
        prefs(c).edit().putString("meds", arr.toString()).apply()
    }

    // legado (antes dos perfis)
    fun patient(c: Context): String = prefs(c).getString("patient", "") ?: ""
}

data class Profile(val id: Long, var name: String)

object Profiles {
    private fun prefs(c: Context) = c.getSharedPreferences("remedios", Context.MODE_PRIVATE)

    private fun saveAll(c: Context, l: List<Profile>) {
        val arr = JSONArray()
        for (p in l) arr.put(JSONObject().put("id", p.id).put("name", p.name))
        prefs(c).edit().putString("profiles", arr.toString()).apply()
    }

    fun all(c: Context): MutableList<Profile> {
        val arr = JSONArray(prefs(c).getString("profiles", "[]") ?: "[]")
        if (arr.length() == 0) {
            val legacy = Store.patient(c)
            val p = Profile(1L, legacy.ifBlank { "Meu perfil" })
            saveAll(c, listOf(p))
            prefs(c).edit().putLong("current", 1L).apply()
            return mutableListOf(p)
        }
        val out = mutableListOf<Profile>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(Profile(o.getLong("id"), o.getString("name")))
        }
        return out
    }

    fun currentId(c: Context): Long {
        val ps = all(c)
        val cur = prefs(c).getLong("current", -1L)
        return if (ps.any { it.id == cur }) cur else ps.first().id
    }

    fun setCurrent(c: Context, id: Long) = prefs(c).edit().putLong("current", id).apply()

    fun name(c: Context, id: Long): String = all(c).find { it.id == id }?.name ?: "Paciente"

    fun add(c: Context, name: String): Long {
        val ps = all(c)
        val p = Profile(System.currentTimeMillis(), name)
        ps.add(p)
        saveAll(c, ps)
        return p.id
    }

    fun rename(c: Context, id: Long, name: String) {
        val ps = all(c)
        ps.find { it.id == id }?.name = name
        saveAll(c, ps)
    }

    // apaga o perfil, seus remédios e seu histórico
    fun delete(c: Context, id: Long) {
        val ps = all(c)
        if (ps.size <= 1) return
        ps.removeAll { it.id == id }
        saveAll(c, ps)
        Store.save(c, Store.load(c).filter { it.profileId != id })
        DoseLog.removeProfile(c, id)
        Measures.removeProfile(c, id)
        DayHistory.removeProfile(c, id)
        if (prefs(c).getLong("current", -1L) == id) setCurrent(c, ps.first().id)
    }

    fun asked(c: Context): Boolean = prefs(c).getBoolean("profile_asked", false)
    fun setAsked(c: Context) = prefs(c).edit().putBoolean("profile_asked", true).apply()
}

data class Dose(val medId: Long, val name: String, val dose: String, val time: String, val at: Long, val profileId: Long = 1L)

object DoseLog {
    private fun prefs(c: Context) = c.getSharedPreferences("remedios", Context.MODE_PRIVATE)

    fun dayKey(t: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(t))

    fun load(c: Context): MutableList<Dose> {
        val arr = JSONArray(prefs(c).getString("log", "[]") ?: "[]")
        val out = mutableListOf<Dose>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(Dose(o.getLong("m"), o.getString("n"), o.getString("d"), o.getString("t"), o.getLong("a"), o.optLong("p", 1L)))
        }
        return out
    }

    private fun save(c: Context, l: List<Dose>) {
        val arr = JSONArray()
        for (d in l) arr.put(JSONObject().put("m", d.medId).put("n", d.name).put("d", d.dose).put("t", d.time).put("a", d.at).put("p", d.profileId))
        prefs(c).edit().putString("log", arr.toString()).apply()
    }

    fun todayKeys(c: Context): Set<String> {
        val today = dayKey(System.currentTimeMillis())
        return load(c).filter { dayKey(it.at) == today }.map { "${it.medId}|${it.time}" }.toSet()
    }

    // true se registrou agora (false se essa dose já estava marcada hoje)
    fun add(c: Context, m: Med, time: String): Boolean {
        if ("${m.id}|$time" in todayKeys(c)) return false
        val l = load(c)
        l.add(Dose(m.id, m.name, m.doseShort(), time, System.currentTimeMillis(), m.profileId))
        save(c, l.takeLast(3000))
        return true
    }

    fun remove(c: Context, medId: Long, time: String) {
        val today = dayKey(System.currentTimeMillis())
        save(c, load(c).filterNot { it.medId == medId && it.time == time && dayKey(it.at) == today })
    }

    fun removeProfile(c: Context, profileId: Long) {
        save(c, load(c).filter { it.profileId != profileId })
    }
}

// Aferições: pa (v1=sistólica, v2=diastólica), gl (mg/dL), bpm, spo2 (%)
data class Measure(val id: String, val profileId: Long, val type: String, val v1: Double, val v2: Double, val at: Long)

object Measures {
    val types = listOf("pa", "gl", "bpm", "spo2", "temp")
    private fun prefs(c: Context) = c.getSharedPreferences("remedios", Context.MODE_PRIVATE)

    fun load(c: Context): MutableList<Measure> {
        val arr = JSONArray(prefs(c).getString("measures", "[]") ?: "[]")
        val out = mutableListOf<Measure>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(Measure(o.getString("id"), o.getLong("p"), o.getString("t"), o.getDouble("a"), o.getDouble("b"), o.getLong("at")))
        }
        return out
    }

    private fun save(c: Context, l: List<Measure>) {
        val arr = JSONArray()
        for (m in l) arr.put(JSONObject().put("id", m.id).put("p", m.profileId).put("t", m.type).put("a", m.v1).put("b", m.v2).put("at", m.at))
        prefs(c).edit().putString("measures", arr.toString()).apply()
    }

    fun forProfile(c: Context, pid: Long): List<Measure> = load(c).filter { it.profileId == pid }.sortedByDescending { it.at }

    // false se já existia (mesmo id) ou o tipo é inválido
    fun add(c: Context, m: Measure): Boolean {
        if (m.type !in types) return false
        val l = load(c)
        if (l.any { it.id == m.id }) return false
        l.add(m)
        save(c, l.sortedBy { it.at }.takeLast(1000))
        return true
    }

    fun delete(c: Context, id: String) = save(c, load(c).filter { it.id != id })
    fun removeProfile(c: Context, pid: Long) = save(c, load(c).filter { it.profileId != pid })

    private fun num(x: Double) = if (x % 1.0 == 0.0) x.toLong().toString() else x.toString()
    fun value(m: Measure): String = when (m.type) {
        "pa" -> num(m.v1) + "/" + num(m.v2) + " mmHg"
        "gl" -> num(m.v1) + " mg/dL"
        "bpm" -> num(m.v1) + " bpm"
        "temp" -> num(m.v1).replace('.', ',') + " °C"
        else -> num(m.v1) + " %"
    }
    fun label(t: String): String = when (t) {
        "pa" -> "Pressão arterial"; "gl" -> "Glicemia"; "bpm" -> "Batimentos"; "temp" -> "Temperatura"; else -> "Oxigênio no sangue"
    }
    fun icon(t: String): String = when (t) {
        "pa" -> "🩺"; "gl" -> "🩸"; "bpm" -> "❤️"; "temp" -> "🌡️"; else -> "🌬️"
    }
}
