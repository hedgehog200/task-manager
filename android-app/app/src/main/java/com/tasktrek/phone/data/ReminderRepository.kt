package com.tasktrek.phone.data

import android.content.Context
import kotlinx.coroutines.flow.Flow
import java.util.*

/**
 * Репозиторий напоминаний.
 * Оптимизация: метод getNextReminder возвращает только ближайшее событие,
 * чтобы планировщик не сканировал всю таблицу.
 */
class ReminderRepository(private val dao: ReminderDao) {

    fun getByTaskId(taskId: String): Flow<List<ReminderEntity>> = dao.getByTaskId(taskId)

    fun getAllActive(userId: String): Flow<List<ReminderEntity>> = dao.getAllActive(userId)

    suspend fun insert(reminder: ReminderEntity) {
        dao.insert(reminder)
    }

    suspend fun delete(reminder: ReminderEntity) {
        dao.delete(reminder)
    }

    suspend fun softDelete(id: String, deletedAt: Long, updatedAt: Long) {
        dao.softDelete(id, deletedAt, updatedAt)
    }

    /**
     * Находит ближайшее активное напоминание для пользователя.
     * Используется планировщиком для установки точного будильника.
     */
    suspend fun findNextReminder(userId: String): ReminderEntity? {
        val now = System.currentTimeMillis()
        return dao.findNextUpcoming(userId, now)
    }

    /**
     * Возвращает все пропущенные напоминания (для восстановления уведомлений после перезагрузки).
     */
    suspend fun getMissed(userId: String, deadline: Long): List<ReminderEntity> {
        return dao.getMissed(userId, deadline)
    }

    companion object {
        @Volatile
        private var INSTANCE: ReminderRepository? = null

        fun getInstance(context: Context): ReminderRepository {
            val db = AppDatabase.getInstance(context)
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ReminderRepository(db.reminderDao()).also { INSTANCE = it }
            }
        }
    }
}