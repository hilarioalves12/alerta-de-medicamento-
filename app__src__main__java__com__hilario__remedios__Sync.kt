package com.hilario.remedios

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.concurrent.thread

object Sync {
    private fun p(c: Context) = c.getSharedPreferences("sync", Context.MODE_PRIVATE)

    // minutos de tolerância antes de avisar o acompanhante que a dose não foi registrada (0 = desligado)
    fun grace(c: Context): Int = p(c).getInt("grace", 30)
    fun setGrace(c: Context, m: Int) = p(c).edit().putInt("grace", m).apply()

    private fun daysArr(d: Int): JSONArray {
        val a = JSONArray()
        for (i in 0..6) if (((d shr i) and 1) == 1) a.put(i)
        return a
    }

    fun baseUrl(c: Context): String = p(c).getString("url", "") ?: ""

    // Aceita endereço com http, com barra no fim ou até um link de convite colado; guarda só https://site
    fun setBaseUrl(c: Context, raw: String) {
        var u = raw.trim()
        if (u.isNotEmpty() && !u.startsWith("http")) u = "https://$u"
        try {
            val url = URL(u)
            u = "https://" + url.authority
        } catch (_: Exception) {
            u = u.trimEnd('/')
        }
        p(c).edit().putString("url", u).apply()
    }

    // Cada perfil tem seu próprio código (link) e sua própria senha de envio
    fun code(c: Context, pid: Long = Profiles.currentId(c)): String {
        val saved = p(c).getString("code_$pid", null) ?: (if (pid == 1L) p(c).getString("code", null) else null)
        val v = saved ?: UUID.randomUUID().toString().replace("-", "").take(10)
        if (saved == null) p(c).edit().putString("code_$pid", v).apply()
        return v
    }

    fun secret(c: Context, pid: Long = Profiles.currentId(c)): String {
        val saved = p(c).getString("secret_$pid", null) ?: (if (pid == 1L) p(c).getString("secret", null) else null)
        val v = saved ?: UUID.randomUUID().toString().replace("-", "")
        if (saved == null) p(c).edit().putString("secret_$pid", v).apply()
        return v
    }

    fun link(c: Context, pid: Long = Profiles.currentId(c)) = baseUrl(c) + "/?c=" + code(c, pid)

    // devolve "ok" ou a descrição do erro
    private fun post(c: Context, path: String, body: JSONObject): String {
        val base = baseUrl(c)
        if (base.isBlank()) return "Endereço do site não informado"
        return try {
            val con = URL(base + path).openConnection() as HttpURLConnection
            con.requestMethod = "POST"
            con.connectTimeout = 10000; con.readTimeout = 10000
            con.doOutput = true
            con.setRequestProperty("Content-Type", "application/json")
            con.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = con.responseCode
            val txt = try {
                (if (code in 200..299) con.inputStream else con.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            } catch (_: Exception) { "" }
            con.disconnect()
            if (code in 200..299) "ok" else "HTTP $code ${txt.take(120)}"
        } catch (e: Exception) {
            "sem conexão com o site (" + (e.message ?: e.javaClass.simpleName) + ")"
        }
    }

    // Envia o estado de todos os perfis. onDone roda numa thread de fundo com "ok" ou o erro.
    fun pushState(c: Context, onDone: ((String) -> Unit)? = null) {
        val app = c.applicationContext
        thread {
            DayHistory.finalize(app)
            val taken = DoseLog.todayKeys(app)
            val all = Store.load(app)
            var result = "ok"
            for (pr in Profiles.all(app)) {
                val meds = JSONArray()
                val tk = JSONArray()
                for (m in all.filter { !it.archived && it.profileId == pr.id }) {
                    meds.put(JSONObject()
                        .put("name", m.name).put("dose", m.doseShort()).put("liquid", m.liquid)
                        .put("times", JSONArray(m.times)).put("enabled", m.enabled)
                        .put("days", daysArr(m.days)).put("end", m.endDate))
                    for (t in m.times) if ("${m.id}|$t" in taken) tk.put(JSONObject().put("med", m.name).put("time", t))
                }
                val ms = JSONArray()
                for (m in Measures.forProfile(app, pr.id).take(300)) {
                    ms.put(JSONObject().put("id", m.id).put("type", m.type).put("v1", m.v1).put("v2", m.v2).put("at", m.at))
                }
                val dd = DayData(app, pr.id)
                val hist = JSONArray()
                for (i in 0 until 90) {
                    val day = DoseLog.dayKey(System.currentTimeMillis() - i * 86_400_000L)
                    val list = dd.doses(day)
                    if (list.isEmpty()) continue
                    val items = JSONArray()
                    for (x in list) items.put(JSONObject().put("n", x.med).put("dz", x.dose).put("t", x.time).put("a", x.at))
                    hist.put(JSONObject().put("d", day).put("i", items))
                }
                val r = post(app, "/api/sync", JSONObject()
                    .put("code", code(app, pr.id)).put("secret", secret(app, pr.id))
                    .put("patient", pr.name).put("meds", meds)
                    .put("taken", tk).put("measures", ms).put("hist", hist).put("day", DoseLog.dayKey(System.currentTimeMillis()))
                    .put("grace", grace(app)).put("tz", java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000))
                if (r != "ok") result = r
            }
            onDone?.invoke(result)
        }
    }

    private fun get(c: Context, path: String): String? {
        val base = baseUrl(c)
        if (base.isBlank()) return null
        return try {
            val con = URL(base + path).openConnection() as HttpURLConnection
            con.connectTimeout = 10000; con.readTimeout = 10000
            val code = con.responseCode
            val txt = if (code in 200..299) con.inputStream.bufferedReader().use { it.readText() } else null
            con.disconnect()
            txt
        } catch (e: Exception) { null }
    }

    // Aplica no app as marcações de "tomado" feitas pelos acompanhantes no site. true se algo mudou.
    // chamar fora da thread principal
    fun pull(c: Context): Boolean {
        val app = c.applicationContext
        if (baseUrl(app).isBlank()) return false
        var changed = false
        val today = DoseLog.dayKey(System.currentTimeMillis())
        for (pr in Profiles.all(app)) {
            try {
                val txt = get(app, "/api/room?c=" + code(app, pr.id)) ?: continue
                val o = JSONObject(txt)
                // aferições registradas pelos acompanhantes no site
                val mr = o.optJSONArray("mremote")
                if (mr != null && mr.length() > 0) {
                    val ids = JSONArray()
                    for (i in 0 until mr.length()) {
                        val x = mr.getJSONObject(i)
                        val mid = x.getString("id")
                        if (Measures.add(app, Measure(mid, pr.id, x.optString("type"), x.optDouble("v1"), x.optDouble("v2", 0.0), x.getLong("at")))) changed = true
                        ids.put(mid)
                    }
                    post(app, "/api/ack", JSONObject().put("code", code(app, pr.id)).put("secret", secret(app, pr.id))
                        .put("items", JSONArray()).put("mids", ids))
                    pushState(app)
                }
                if (o.optString("takenDay") != today) continue
                val rm = o.optJSONArray("remote") ?: continue
                val meds = Store.load(app)
                val acked = JSONArray()
                for (i in 0 until rm.length()) {
                    val x = rm.getJSONObject(i)
                    val name = x.optString("med")
                    val time = x.optString("time")
                    val m = meds.find { it.profileId == pr.id && !it.archived && it.name == name && time in it.times } ?: continue
                    if (DoseLog.add(app, m, time)) {
                        changed = true
                        val nm = NotificationManagerCompat.from(app)
                        val idx = m.times.indexOf(time)
                        if (idx >= 0) nm.cancel(Scheduler.code(m.id, idx))
                        nm.cancel(Scheduler.code(m.id, Scheduler.SNOOZE_INDEX))
                    }
                    acked.put(JSONObject().put("med", name).put("time", time))
                }
                if (acked.length() > 0) {
                    post(app, "/api/ack", JSONObject().put("code", code(app, pr.id)).put("secret", secret(app, pr.id)).put("items", acked))
                    pushState(app)
                }
            } catch (_: Exception) {}
        }
        return changed
    }

    // chamar fora da thread principal
    // apaga a sala de cada perfil no servidor (melhor esforço)
    fun clearRemote(c: Context) {
        for (pr in Profiles.all(c)) post(c, "/api/clear", JSONObject().put("code", code(c, pr.id)).put("secret", secret(c, pr.id)))
    }

    fun event(c: Context, type: String, m: Med, time: String) {
        post(c, "/api/event", JSONObject()
            .put("code", code(c, m.profileId)).put("secret", secret(c, m.profileId))
            .put("type", type).put("med", m.name).put("dose", m.doseShort()).put("time", time)
            .put("day", DoseLog.dayKey(System.currentTimeMillis())))
    }
}
