package com.tasktrek.phone.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.TaskStackBuilder
import androidx.core.graphics.drawable.IconCompat
import com.tasktrek.phone.R
import com.tasktrek.phone.MainActivity
import kotlinx.coroutines.runBlocking

/**
 * Приемник для срабатывания будильника напоминания.
 * Показывает уведомление с высоким приоритетом и поддержкой пузырей (Android 13+).
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != "TASKTREK_REMINDER_TRIGGER") return

        val reminderId = intent.getStringExtra("reminder_id") ?: return
        val taskId = intent.getStringExtra("task_id") ?: return
        val title = intent.getStringExtra("title") ?: "Напоминание"
        val body = intent.getStringExtra("body") ?: ""

        // Запускаем сервис показа уведомления в foreground (чтобы система не убила процесс)
        val serviceIntent = Intent(context, ReminderService::class.java).apply {
            putExtra("reminder_id", reminderId)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent)
        } else {
            context.startService(serviceIntent)
        }

        // Показываем обычное уведомление
        showNotification(context, reminderId, taskId, title, body)
    }

    private fun showNotification(context: Context, reminderId: String, taskId: String, title: String, body: String) {
        val channelId = "tasktrek_reminders"
        createNotificationChannel(context, channelId)

        // Intent для открытия задачи при нажатии на уведомление
        val resultIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra("open_task_id", taskId)
        }

        val pendingIntent = TaskStackBuilder.create(context).run {
            addNextIntentWithParentStack(resultIntent)
            getPendingIntent(
                reminderId.hashCode(),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body.ifBlank { "Напоминание по задаче" })
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setDefaults(NotificationCompat.DEFAULT_ALL)

        // Поддержка пузырей (аналог Dynamic Island) для Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val bubbleIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                putExtra("open_task_id", taskId)
            }
            val bubblePendingIntent = PendingIntent.getActivity(
                context,
                reminderId.hashCode(),
                bubbleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val bubbleMetadata = NotificationCompat.BubbleMetadata.Builder(
                bubblePendingIntent,
                IconCompat.createWithResource(context, R.drawable.ic_notification)
            )
                .setDesiredHeight(600)
                .setSuppressNotification(true)
                .build()

            builder.setBubbleMetadata(bubbleMetadata)
        }

        NotificationManagerCompat.from(context).notify(reminderId.hashCode(), builder.build())
    }

    private fun createNotificationChannel(context: Context, channelId: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Напоминания TaskTrek"
            val descriptionText = "Уведомления о задачах и напоминаниях"
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(channelId, name, importance).apply {
                description = descriptionText
                enableVibration(true)
            }
            val notificationManager: NotificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }
}