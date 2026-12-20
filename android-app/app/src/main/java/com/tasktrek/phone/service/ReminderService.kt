package com.tasktrek.phone.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.tasktrek.phone.MainActivity
import com.tasktrek.phone.R

/**
 * Foreground-сервис показа уведомления напоминания.
 * Планирование точного будильника делает ReminderScheduler (AlarmManager) —
 * этот сервис только коротко живёт при срабатывании, чтобы показать уведомление.
 */
class ReminderService : Service() {

    companion object {
        private const val CHANNEL_ID = "tasktrek_reminders"
        private const val NOTIFICATION_ID = 1001
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, createNotification("TaskTrek", "Напоминания активны"))

        val reminderId = intent?.getStringExtra("reminder_id")
        if (!reminderId.isNullOrBlank()) {
            showReminderNotification(reminderId)
        }

        stopSelfDelayed(60_000L)
        return START_NOT_STICKY
    }

    private fun showReminderNotification(reminderId: String) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Напоминание")
            .setContentText("Время выполнения задачи")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()

        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID + reminderId.hashCode(), notification)
    }

    private fun createNotification(title: String, text: String): Notification {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Напоминания TaskTrek",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Уведомления о задачах и напоминаниях"
            enableVibration(true)
        }

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .build()
    }

    private fun stopSelfDelayed(delayMs: Long) {
        android.os.Handler(mainLooper).postDelayed({ stopSelf() }, delayMs)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
