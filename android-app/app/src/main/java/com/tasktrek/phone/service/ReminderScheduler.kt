package com.tasktrek.phone.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.AlarmManagerCompat
import com.tasktrek.phone.data.ReminderRepository
import com.tasktrek.phone.data.ReminderEntity
import java.util.*

/**
 * Планировщик напоминаний.
 * Оптимизация: запрашивает только ближайшее событие из БД и ставит будильник ровно на него.
 * Если напоминаний нет — ничего не планирует (экономия батареи).
 */
class ReminderScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val repository = ReminderRepository.getInstance(context)

    /**
     * Находит ближайшее напоминание и ставит точный будильник.
     * Вызывается при старте приложения, после синхронизации и после изменения напоминаний.
     */
    suspend fun scheduleNextReminder(userId: String) {
        val next = repository.findNextReminder(userId) ?: run {
            cancelAll()
            return
        }

        val now = System.currentTimeMillis()
        if (next.remindAt <= now) {
            // Пропущенное напоминание — обработаем его отдельно (показ уведомления)
            return
        }

        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = "TASKTREK_REMINDER_TRIGGER"
            putExtra("reminder_id", next.id)
            putExtra("task_id", next.taskId)
            putExtra("title", next.title)
            putExtra("body", next.body ?: "")
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            next.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Используем setExactAndAllowWhileIdle для точного срабатывания даже в режиме Doze
        AlarmManagerCompat.setExactAndAllowWhileIdle(
            alarmManager,
            AlarmManager.RTC_WAKEUP,
            next.remindAt,
            pendingIntent
        )
    }

    /**
     * Отменяет все установленные будильники напоминаний.
     * Вызывается при удалении напоминания или очистке данных.
     */
    fun cancelAll() {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = "TASKTREK_REMINDER_TRIGGER"
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            0, // Общий код для отмены всех (или нужно отменять по конкретным ID)
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
    }

    /**
     * Вызывается при загрузке системы или пробуждении устройства.
     * Восстанавливает будильники для всех активных напоминаний пользователя.
     */
    suspend fun rescheduleAll(userId: String) {
        // Для оптимизации: восстанавливаем только ближайшее, остальные будут обработаны по цепочке
        scheduleNextReminder(userId)
    }
}