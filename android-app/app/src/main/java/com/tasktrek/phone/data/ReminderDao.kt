package com.tasktrek.phone.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * DAO для таблицы напоминаний.
 * Оптимизация: метод findNextUpcoming возвращает только ближайшее событие,
 * чтобы планировщик не сканировал всю таблицу.
 */
@Dao
interface ReminderDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(reminder: ReminderEntity)

    @Delete
    suspend fun delete(reminder: ReminderEntity)

    @Query("UPDATE Reminder SET deleted_at = :deletedAt, updated_at = :updatedAt WHERE id = :id")
    suspend fun softDelete(id: String, deletedAt: Long, updatedAt: Long)

    /**
     * Находит ближайшее активное напоминание (не удаленное) для пользователя.
     * Используется планировщиком для установки точного будильника.
     */
    @Query("SELECT * FROM Reminder WHERE user_id = :userId AND deleted_at IS NULL AND remind_at > :now ORDER BY remind_at ASC LIMIT 1")
    suspend fun findNextUpcoming(userId: String, now: Long): ReminderEntity?

    /**
     * Возвращает все активные напоминания для задачи (для отображения в карточке).
     */
    @Query("SELECT * FROM Reminder WHERE task_id = :taskId AND deleted_at IS NULL ORDER BY remind_at ASC")
    fun getByTaskId(taskId: String): Flow<List<ReminderEntity>>

    /**
     * Возвращает все активные напоминания пользователя (для списка напоминаний).
     */
    @Query("SELECT * FROM Reminder WHERE user_id = :userId AND deleted_at IS NULL ORDER BY remind_at ASC")
    fun getAllActive(userId: String): Flow<List<ReminderEntity>>

    /**
     * Возвращает все напоминания, которые должны были сработать до указанного времени.
     * Используется для восстановления пропущенных уведомлений после перезагрузки.
     */
    @Query("SELECT * FROM Reminder WHERE user_id = :userId AND deleted_at IS NULL AND remind_at <= :deadline")
    suspend fun getMissed(userId: String, deadline: Long): List<ReminderEntity>
}