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

    fun setBaseUrl(c: Context, raw: String) {
        var u = raw.trim().trimEnd('/')
        if (u.isNotEmpty() && !u.startsWith("http")) u = "https://$u"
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

    private fun post(c: Context, path: String, body: JSONObject) {
        val base = baseUrl(c)
        if (base.isBlank()) return
        try {
            val con = URL(base + path).openConnection() as HttpURLConnection
            con.requestMethod = "POST"
            con.connectTimeout = 8000; con.readTimeout = 8000
            con.doOutput = true
            con.setRequestProperty("Content-Type", "application/json")
            con.outputStream.use { it.write(body.toString().toByteArray()) }
            con.responseCode
            con.disconnect()
        } catch (_: Exception) {}
    }

    fun pushState(c: Context) {
        val app = c.applicationContext
        thread {
            val meds = JSONArray()
            for (m in Store.load(app).filter { !it.archived }) meds.put(JSONObject()
                .put("name", m.name).put("dose", m.doseShort()).put("liquid", m.liquid)
                .put("times", JSONArray(m.times)).put("enabled", m.enabled))
            post(app, "/api/sync", JSONObject().put("code", code(app)).put("secret", secret(app))
                .put("patient", Store.patient(app)).put("meds", meds))
        }
    }

    // chamar fora da thread principal
    fun event(c: Context, type: String, m: Med, time: String) {
        post(c, "/api/event", JSONObject().put("code", code(c)).put("secret", secret(c))
            .put("type", type).put("med", m.name).put("dose", m.doseShort()).put("time", time))
    }
}
