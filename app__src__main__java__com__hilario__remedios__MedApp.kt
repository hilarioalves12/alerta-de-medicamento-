package com.hilario.remedios

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.RingtoneManager

class MedApp : Application() {
    companion object { const val CHANNEL = "meds_alarm_v1" }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL, "Lembretes de remédios", NotificationManager.IMPORTANCE_HIGH)
        ch.description = "Alarme na hora de tomar o remédio"
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), attrs)
        ch.enableVibration(true)
        ch.vibrationPattern = longArrayOf(0, 700, 300, 700, 300, 700)
        ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        ch.setBypassDnd(true)
        nm.createNotificationChannel(ch)
    }
}
