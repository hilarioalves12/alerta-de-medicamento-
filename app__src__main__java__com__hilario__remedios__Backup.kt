package com.hilario.remedios

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object Backup {
    private fun r(c: Context) = c.getSharedPreferences("remedios", Context.MODE_PRIVATE)
    private fun s(c: Context) = c.getSharedPreferences("sync", Context.MODE_PRIVATE)

    fun export(c: Context): String {
        val sync = JSONObject()
            .put("url", s(c).getString("url", "") ?: "")
            .put("code", s(c).getString("code", "") ?: "")
            .put("secret", s(c).getString("secret", "") ?: "")
        return JSONObject().put("app", "remedios").put("version", 1)
            .put("meds", JSONArray(r(c).getString("meds", "[]") ?: "[]"))
            .put("log", JSONArray(r(c).getString("log", "[]") ?: "[]"))
            .put("patient", Store.patient(c))
            .put("sync", sync).toString(2)
    }

    private fun parse(text: String): JSONObject? {
        try {
            val o = JSONObject(text)
            if (o.optString("app") != "remedios") return null
            val meds = o.getJSONArray("meds")
            for (i in 0 until meds.length()) {
                val m = meds.getJSONObject(i)
                m.getLong("id"); m.getString("name"); m.getBoolean("liquid"); m.getDouble("amount"); m.getJSONArray("times")
            }
            val log = o.optJSONArray("log") ?: JSONArray()
            for (i in 0 until log.length()) {
                val d = log.getJSONObject(i)
                d.getLong("m"); d.getString("n"); d.getString("d"); d.getString("t"); d.getLong("a")
            }
            return o
        } catch (e: Exception) {
            return null
        }
    }

    // Substitui os dados atuais pelos do arquivo. Retorna false se o arquivo for inválido.
    fun import(c: Context, text: String): Boolean {
        val o = parse(text) ?: return false
        try { Store.load(c).forEach { Scheduler.cancelAll(c, it.id) } } catch (_: Exception) {}
        r(c).edit()
            .putString("meds", o.getJSONArray("meds").toString())
            .putString("log", (o.optJSONArray("log") ?: JSONArray()).toString())
            .putString("patient", o.optString("patient", ""))
            .apply()
        o.optJSONObject("sync")?.let { sy ->
            val e = s(c).edit()
            for (k in listOf("url", "code", "secret")) {
                val v = sy.optString(k, "")
                if (v.isNotBlank()) e.putString(k, v)
            }
            e.apply()
        }
        return true
    }
}
