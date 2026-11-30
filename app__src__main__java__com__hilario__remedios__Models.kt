package com.hilario.remedios

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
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
    var archived: Boolean = false
) {
    private fun amt() = if (amount % 1.0 == 0.0) amount.toLong().toString() else amount.toString()
    fun doseShort() = amt() + if (liquid) " ml" else " mg"
    fun doseText() = doseShort() + if (liquid) " · líquido" else " · cápsula"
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
                o.optBoolean("enabled", true), o.optBoolean("archived", false)))
        }
        return out
    }

    fun save(c: Context, list: List<Med>) {
        val arr = JSONArray()
        for (m in list) arr.put(JSONObject()
            .put("id", m.id).put("name", m.name).put("liquid", m.liquid).put("amount", m.amount)
            .put("times", JSONArray(m.times)).put("contact", m.contact)
            .put("enabled", m.enabled).put("archived", m.archived))
        prefs(c).edit().putString("meds", arr.toString()).apply()
    }

    fun patient(c: Context): String = prefs(c).getString("patient", "") ?: ""
    fun setPatient(c: Context, n: String) = prefs(c).edit().putString("patient", n).apply()
}

data class Dose(val medId: Long, val name: String, val dose: String, val time: String, val at: Long)

object DoseLog {
    private fun prefs(c: Context) = c.getSharedPreferences("remedios", Context.MODE_PRIVATE)

    fun dayKey(t: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(t))

    fun load(c: Context): MutableList<Dose> {
        val arr = JSONArray(prefs(c).getString("log", "[]") ?: "[]")
        val out = mutableListOf<Dose>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(Dose(o.getLong("m"), o.getString("n"), o.getString("d"), o.getString("t"), o.getLong("a")))
        }
        return out
    }

    private fun save(c: Context, l: List<Dose>) {
        val arr = JSONArray()
        for (d in l) arr.put(JSONObject().put("m", d.medId).put("n", d.name).put("d", d.dose).put("t", d.time).put("a", d.at))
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
        l.add(Dose(m.id, m.name, m.doseShort(), time, System.currentTimeMillis()))
        save(c, l.takeLast(500))
        return true
    }

    fun remove(c: Context, medId: Long, time: String) {
        val today = dayKey(System.currentTimeMillis())
        save(c, load(c).filterNot { it.medId == medId && it.time == time && dayKey(it.at) == today })
    }
}
