package com.hilario.remedios

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

class AlarmReceiver : BroadcastReceiver() {
    companion object {
        const val TAKEN = "com.hilario.remedios.TAKEN"
        const val SNOOZE = "com.hilario.remedios.SNOOZE"
    }

    override fun onReceive(c: Context, intent: Intent) {
        val pr = goAsync()
        Thread {
            try { handle(c.applicationContext, intent) } catch (_: Exception) {} finally { pr.finish() }
        }.start()
    }

    private fun handle(c: Context, intent: Intent) {
        val medId = intent.getLongExtra("medId", -1)
        val index = intent.getIntExtra("index", 0)
        val time = intent.getStringExtra("time") ?: ""
        val nid = Scheduler.code(medId, index.coerceAtMost(Scheduler.SNOOZE_INDEX))
        when (intent.action) {
            TAKEN -> {
                NotificationManagerCompat.from(c).cancel(intent.getIntExtra("nid", nid))
                Store.load(c).find { it.id == medId }?.let { if (DoseLog.add(c, it, time)) Sync.event(c, "taken", it, time) }
            }
            SNOOZE -> {
                NotificationManagerCompat.from(c).cancel(intent.getIntExtra("nid", nid))
                Scheduler.set(c, medId, Scheduler.SNOOZE_INDEX, time, System.currentTimeMillis() + 10 * 60_000)
            }
            Scheduler.ACTION_ALARM -> {
                try { DayHistory.finalize(c) } catch (_: Exception) {}
                fire(c, medId, index, time, nid)
            }
            Scheduler.ACTION_POLL -> poll(c)
        }
    }

    private fun poll(c: Context) {
        Sync.pull(c)
        val nm = c.getSystemService(NotificationManager::class.java)
        val pending = try { nm.activeNotifications.any { it.notification.channelId == MedApp.CHANNEL } } catch (_: Exception) { false }
        if (pending) Scheduler.schedulePoll(c, 30_000)
    }

    private fun fire(c: Context, medId: Long, index: Int, time: String, nid: Int) {
        val med = Store.load(c).find { it.id == medId } ?: return
        if (!med.enabled || med.archived) return
        if (index < Scheduler.SNOOZE_INDEX && time.isNotEmpty()) {
            val nx = Scheduler.nextTrigger(time, System.currentTimeMillis() + 60_000, med.days, med.endDate)
            if (nx > 0) Scheduler.set(c, medId, index, time, nx)
        }
        if (index < Scheduler.SNOOZE_INDEX && !med.activeToday()) return

        val who = Profiles.name(c, med.profileId)
        val msg = "Esta na hora de $who tomar ${med.name} (${med.doseShort()}). Horario: $time."
        val contact = med.contact.trim()
        val isEmail = contact.contains("@")
        val phone = contact.filter { it.isDigit() || it == '+' }
        val canSms = !isEmail && phone.length >= 8 &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

        if (canSms && index < Scheduler.SNOOZE_INDEX) try {
            val sms = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java)
                      else @Suppress("DEPRECATION") SmsManager.getDefault()
            sms.sendMultipartTextMessage(phone, null, sms.divideMessage(msg), null, null)
        } catch (_: Exception) {}

        val fl = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(c, nid, Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), fl)
        val taken = PendingIntent.getBroadcast(c, nid, Intent(c, AlarmReceiver::class.java)
            .setAction(TAKEN).putExtra("nid", nid).putExtra("medId", medId).putExtra("time", time), fl)
        val snooze = PendingIntent.getBroadcast(c, nid, Intent(c, AlarmReceiver::class.java)
            .setAction(SNOOZE).putExtra("nid", nid).putExtra("medId", medId).putExtra("time", time), fl)

        val b = NotificationCompat.Builder(c, MedApp.CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("💊 Hora do remédio")
            .setContentText("$who · ${med.name} — ${med.doseShort()} ($time)")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$who\n${med.name} · ${med.doseText()} · $time"))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true).setAutoCancel(false)
            .setContentIntent(open).setFullScreenIntent(open, true)
            .addAction(0, "Tomei ✓", taken)
            .addAction(0, "Adiar 10 min", snooze)

        if (contact.isNotEmpty() && !canSms) {
            val share = if (isEmail)
                Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$contact"))
                    .putExtra(Intent.EXTRA_SUBJECT, "Hora do remédio").putExtra(Intent.EXTRA_TEXT, msg)
            else Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")).putExtra("sms_body", msg)
            b.addAction(0, "Avisar", PendingIntent.getActivity(c, nid, share.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), fl))
        }

        val n = b.build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        if (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
            NotificationManagerCompat.from(c).notify(nid, n)
        if (index < Scheduler.SNOOZE_INDEX) Sync.event(c, "alarm", med, time)
        if (Sync.baseUrl(c).isNotBlank()) Scheduler.schedulePoll(c, 30_000)
    }
}
