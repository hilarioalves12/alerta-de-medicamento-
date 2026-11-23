package com.hilario.remedios

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Med(
    val id: Long,
    var name: String,
    var liquid: Boolean,
    var amount: Double,
    var times: MutableList<String>,
    var contact: String,
    var enabled: Boolean = true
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
                o.getDouble("amount"), times, o.optString("contact", ""), o.optBoolean("enabled", true)))
        }
        return out
    }

    fun save(c: Context, list: List<Med>) {
        val arr = JSONArray()
        for (m in list) arr.put(JSONObject()
            .put("id", m.id).put("name", m.name).put("liquid", m.liquid).put("amount", m.amount)
            .put("times", JSONArray(m.times)).put("contact", m.contact).put("enabled", m.enabled))
        prefs(c).edit().putString("meds", arr.toString()).apply()
    }

    fun patient(c: Context): String = prefs(c).getString("patient", "") ?: ""
    fun setPatient(c: Context, n: String) = prefs(c).edit().putString("patient", n).apply()
}
