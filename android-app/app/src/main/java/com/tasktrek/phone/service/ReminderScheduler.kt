package com.tasktrek.phone.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import com.tasktrek.phone.AppState
import com.tasktrek.phone.showReminderNotificationCompat
import com.tasktrek.phone.server.dueRemindersMail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Планировщик напоминаний.
 *
 * Читает ту же БД-истину (`tasktrek_phone_truth.db`, через AppState.truth), что и
 * `AppState.addReminder` — раньше он читал отдельную Room-БД `tasktrek-reminders.db`,
 * поэтому добавленные напоминания никогда не попадали в будильник.
 *
 * Ставит точный будильник только на ближайшее событие (экономия батареи) и
 * дополнительно раз в 30 с проверяет «просроченные» — на случай, если OEM
 * (TECNO/HiOS и др.) не дал точный AlarmManager или приложение было убито.
 */
class ReminderScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private data class Next(val id: String, val taskId: String, val title: String, val remindAt: Long)

    /** Ближайшее активное напоминание из той же truth-БД, куда пишет addReminder. */
    private fun nextReminder(db: SQLiteDatabase): Next? {
        val now = System.currentTimeMillis()
        return db.rawQuery(
            "SELECT r.id, r.task_id, r.remind_at, t.title FROM \"Reminder\" r " +
                "JOIN \"Task\" t ON t.id = r.task_id " +
                "WHERE r.user_id='guest' AND r.is_sent=0 AND r.deleted_at IS NULL " +
                "AND t.deleted_at IS NULL AND r.remind_at > ?1 " +
                "ORDER BY r.remind_at ASC LIMIT 1",
            arrayOf(now.toString()),
        ).use { c ->
            if (c.moveToFirst()) Next(c.getString(0), c.getString(1), c.getString(2), c.getLong(3)) else null
        }
    }

    /** Показать все уже наступившие напоминания (и снять флаг is_sent). */
    private fun fireDue(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        for ((rid, title, _) in dueRemindersMail(db, "guest", now)) {
            showReminderNotificationCompat(context, title)
            db.execSQL("UPDATE \"Reminder\" SET is_sent=1, updated_at=?1 WHERE id=?2", arrayOf(now.toString(), rid))
        }
    }

    suspend fun scheduleNextReminder(userId: String) = withContext(Dispatchers.IO) {
        val db = AppState.truth ?: return@withContext
        fireDue(db)
        val next = nextReminder(db) ?: run { cancelAll(); return@withContext }

        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = "TASKTREK_REMINDER_TRIGGER"
            putExtra("reminder_id", next.id)
            putExtra("task_id", next.taskId)
            putExtra("title", next.title)
            putExtra("body", "")
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            next.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        try {
            androidx.core.app.AlarmManagerCompat.setExactAndAllowWhileIdle(
                alarmManager, AlarmManager.RTC_WAKEUP, next.remindAt, pendingIntent,
            )
        } catch (e: Exception) {
            android.util.Log.w("ReminderScheduler", "setExact failed: ${e.message}")
        }
    }

    fun cancelAll() {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = "TASKTREK_REMINDER_TRIGGER"
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager.cancel(pendingIntent)
    }

    suspend fun rescheduleAll(userId: String) = scheduleNextReminder(userId)
}
