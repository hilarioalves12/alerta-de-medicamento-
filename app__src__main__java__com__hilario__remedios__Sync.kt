package com.hilario.remedios

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.concurrent.thread

object Sync {
    private fun p(c: Context) = c.getSharedPreferences("sync", Context.MODE_PRIVATE)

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
            val taken = DoseLog.todayKeys(app)
            val all = Store.load(app)
            var result = "ok"
            for (pr in Profiles.all(app)) {
                val meds = JSONArray()
                val tk = JSONArray()
                for (m in all.filter { !it.archived && it.profileId == pr.id }) {
                    meds.put(JSONObject()
                        .put("name", m.name).put("dose", m.doseShort()).put("liquid", m.liquid)
                        .put("times", JSONArray(m.times)).put("enabled", m.enabled))
                    for (t in m.times) if ("${m.id}|$t" in taken) tk.put(JSONObject().put("med", m.name).put("time", t))
                }
                val r = post(app, "/api/sync", JSONObject()
                    .put("code", code(app, pr.id)).put("secret", secret(app, pr.id))
                    .put("patient", pr.name).put("meds", meds)
                    .put("taken", tk).put("day", DoseLog.dayKey(System.currentTimeMillis())))
                if (r != "ok") result = r
            }
            onDone?.invoke(result)
        }
    }

    // chamar fora da thread principal
    fun event(c: Context, type: String, m: Med, time: String) {
        post(c, "/api/event", JSONObject()
            .put("code", code(c, m.profileId)).put("secret", secret(c, m.profileId))
            .put("type", type).put("med", m.name).put("dose", m.doseShort()).put("time", time)
            .put("day", DoseLog.dayKey(System.currentTimeMillis())))
    }
}
