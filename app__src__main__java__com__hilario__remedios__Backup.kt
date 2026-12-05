package com.hilario.remedios

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object Backup {
    private fun r(c: Context) = c.getSharedPreferences("remedios", Context.MODE_PRIVATE)
    private fun s(c: Context) = c.getSharedPreferences("sync", Context.MODE_PRIVATE)

    fun export(c: Context): String {
        val profiles = JSONArray()
        val codes = JSONObject()
        for (p in Profiles.all(c)) {
            profiles.put(JSONObject().put("id", p.id).put("name", p.name))
            codes.put(p.id.toString(), JSONObject().put("code", Sync.code(c, p.id)).put("secret", Sync.secret(c, p.id)))
        }
        return JSONObject().put("app", "remedios").put("version", 2)
            .put("profiles", profiles).put("current", Profiles.currentId(c))
            .put("meds", JSONArray(r(c).getString("meds", "[]") ?: "[]"))
            .put("log", JSONArray(r(c).getString("log", "[]") ?: "[]"))
            .put("measures", JSONArray(r(c).getString("measures", "[]") ?: "[]"))
            .put("days", JSONObject(r(c).getString("days", "{}") ?: "{}"))
            .put("sync", JSONObject().put("url", Sync.baseUrl(c)).put("codes", codes))
            .toString(2)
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
            val ms = o.optJSONArray("measures") ?: JSONArray()
            for (i in 0 until ms.length()) {
                val x = ms.getJSONObject(i)
                x.getString("id"); x.getLong("p"); x.getString("t"); x.getDouble("a"); x.getDouble("b"); x.getLong("at")
            }
            if (o.has("profiles")) {
                val ps = o.getJSONArray("profiles")
                if (ps.length() == 0) return null
                for (i in 0 until ps.length()) { val p = ps.getJSONObject(i); p.getLong("id"); p.getString("name") }
            }
            return o
        } catch (e: Exception) {
            return null
        }
    }

    // Substitui os dados atuais pelos do arquivo (aceita backups antigos, sem perfis). false = arquivo inválido.
    fun import(c: Context, text: String): Boolean {
        val o = parse(text) ?: return false
        try { Store.load(c).forEach { Scheduler.cancelAll(c, it.id) } } catch (_: Exception) {}
        val e = r(c).edit()
        val se = s(c).edit()
        val sy = o.optJSONObject("sync")
        e.putString("meds", o.getJSONArray("meds").toString())
        e.putString("log", (o.optJSONArray("log") ?: JSONArray()).toString())
        e.putString("measures", (o.optJSONArray("measures") ?: JSONArray()).toString())
        e.putString("days", (o.optJSONObject("days") ?: JSONObject()).toString())
        if (o.has("profiles")) {
            e.putString("profiles", o.getJSONArray("profiles").toString())
            e.putLong("current", o.optLong("current", -1L))
            val cs = sy?.optJSONObject("codes")
            if (cs != null) {
                for (k in cs.keys()) {
                    val x = cs.optJSONObject(k) ?: continue
                    val cd = x.optString("code", "")
                    val sc = x.optString("secret", "")
                    if (cd.isNotBlank()) se.putString("code_$k", cd)
                    if (sc.isNotBlank()) se.putString("secret_$k", sc)
                }
            }
        } else {
            val name = o.optString("patient", "").ifBlank { "Meu perfil" }
            e.putString("profiles", JSONArray().put(JSONObject().put("id", 1L).put("name", name)).toString())
            e.putLong("current", 1L)
            if (sy != null) for (k in listOf("code", "secret")) {
                val v = sy.optString(k, "")
                if (v.isNotBlank()) se.putString(k, v)
            }
        }
        val url = sy?.optString("url", "") ?: ""
        if (url.isNotBlank()) se.putString("url", url)
        e.apply(); se.apply()
        return true
    }
}
