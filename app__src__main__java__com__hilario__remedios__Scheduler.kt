package com.hilario.remedios

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.Calendar

object Scheduler {
    const val ACTION_ALARM = "com.hilario.remedios.ALARM"
    const val ACTION_POLL = "com.hilario.remedios.POLL"
    const val SNOOZE_INDEX = 99

    // Próximo disparo de "HH:mm" depois de `after`, respeitando dias da semana e data final. -1 = não há mais.
    fun nextTrigger(time: String, after: Long = System.currentTimeMillis(), days: Int = 127, endDate: String = ""): Long {
        val p = time.split(":")
        val c = Calendar.getInstance()
        c.timeInMillis = after
        c.set(Calendar.HOUR_OF_DAY, p[0].toInt()); c.set(Calendar.MINUTE, p[1].toInt())
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= after) c.add(Calendar.DAY_OF_YEAR, 1)
        for (i in 0..7) {
            val dow = c.get(Calendar.DAY_OF_WEEK) - 1
            if (endDate.isNotEmpty() && DoseLog.dayKey(c.timeInMillis) > endDate) return -1L
            if (((days shr dow) and 1) == 1) return c.timeInMillis
            c.add(Calendar.DAY_OF_YEAR, 1)
        }
        return -1L
    }

    fun code(medId: Long, index: Int) = (medId % 1_000_000).toInt() * 100 + index

    private fun pi(c: Context, medId: Long, index: Int, time: String, flags: Int): PendingIntent? {
        val i = Intent(c, AlarmReceiver::class.java).setAction(ACTION_ALARM)
            .putExtra("medId", medId).putExtra("index", index).putExtra("time", time)
        return PendingIntent.getBroadcast(c, code(medId, index), i, flags or PendingIntent.FLAG_IMMUTABLE)
    }

    fun set(c: Context, medId: Long, index: Int, time: String, at: Long) {
        val am = c.getSystemService(AlarmManager::class.java)
        val p = pi(c, medId, index, time, PendingIntent.FLAG_UPDATE_CURRENT)!!
        val show = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), p)
        } catch (e: SecurityException) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) } catch (_: Exception) {}
        } catch (_: Exception) {}
    }

    // Confere no site se algum acompanhante marcou a dose como tomada (enquanto o alarme está ativo)
    fun schedulePoll(c: Context, delayMs: Long) {
        val am = c.getSystemService(AlarmManager::class.java)
        val p = PendingIntent.getBroadcast(c, 7, Intent(c, AlarmReceiver::class.java).setAction(ACTION_POLL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val at = System.currentTimeMillis() + delayMs
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        }
    }

    fun cancelAll(c: Context, medId: Long) {
        val am = c.getSystemService(AlarmManager::class.java)
        for (i in 0..SNOOZE_INDEX) {
            val p = pi(c, medId, i, "", PendingIntent.FLAG_NO_CREATE) ?: continue
            am.cancel(p); p.cancel()
        }
    }

    fun schedule(c: Context, m: Med) {
        cancelAll(c, m.id)
        if (!m.enabled || m.archived) return
        m.times.forEachIndexed { i, t ->
            val at = nextTrigger(t, System.currentTimeMillis(), m.days, m.endDate)
            if (at > 0) set(c, m.id, i, t, at)
        }
    }

    fun rescheduleAll(c: Context) {
        try { Store.load(c).forEach { schedule(c, it) } } catch (_: Exception) {}
    }
}
