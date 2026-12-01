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

    fun code(c: Context): String {
        var v = p(c).getString("code", null)
        if (v == null) { v = UUID.randomUUID().toString().replace("-", "").take(10); p(c).edit().putString("code", v).apply() }
        return v
    }

    private fun secret(c: Context): String {
        var v = p(c).getString("secret", null)
        if (v == null) { v = UUID.randomUUID().toString().replace("-", ""); p(c).edit().putString("secret", v).apply() }
        return v
    }

    fun link(c: Context) = baseUrl(c) + "/?c=" + code(c)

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

    // onDone é chamado numa thread de fundo com "ok" ou o erro
    fun pushState(c: Context, onDone: ((String) -> Unit)? = null) {
        val app = c.applicationContext
        thread {
            val taken = DoseLog.todayKeys(app)
            val meds = JSONArray()
            val tk = JSONArray()
            for (m in Store.load(app).filter { !it.archived }) {
                meds.put(JSONObject()
                    .put("name", m.name).put("dose", m.doseShort()).put("liquid", m.liquid)
                    .put("times", JSONArray(m.times)).put("enabled", m.enabled))
                for (t in m.times) if ("${m.id}|$t" in taken) tk.put(JSONObject().put("med", m.name).put("time", t))
            }
            val r = post(app, "/api/sync", JSONObject().put("code", code(app)).put("secret", secret(app))
                .put("patient", Store.patient(app)).put("meds", meds)
                .put("taken", tk).put("day", DoseLog.dayKey(System.currentTimeMillis())))
            onDone?.invoke(r)
        }
    }

    // chamar fora da thread principal
    fun event(c: Context, type: String, m: Med, time: String) {
        post(c, "/api/event", JSONObject().put("code", code(c)).put("secret", secret(c))
            .put("type", type).put("med", m.name).put("dose", m.doseShort()).put("time", time)
            .put("day", DoseLog.dayKey(System.currentTimeMillis())))
    }
}
