package com.tasktrek.phone.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Напоминание, привязанное к задаче.
 * Оптимизация: индекс по remind_at позволяет быстро находить ближайшее событие.
 */
@Entity(
    tableName = "Reminder",
    indices = [
        Index(value = ["task_id"]),
        Index(value = ["remind_at"]),
        Index(value = ["user_id"])
    ]
)
data class ReminderEntity(
    @PrimaryKey val id: String,

    @ColumnInfo(name = "task_id") val taskId: String,

    @ColumnInfo(name = "user_id") val userId: String,

    /**
     * Время срабатывания в миллисекундах (Unix timestamp millis).
     */
    @ColumnInfo(name = "remind_at") val remindAt: Long,

    @ColumnInfo(name = "title") val title: String,

    @ColumnInfo(name = "body") val body: String?,

    @ColumnInfo(name = "created_at") val createdAt: Long,

    @ColumnInfo(name = "updated_at") val updatedAt: Long,

    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,

    @ColumnInfo(name = "version") val version: Int = 1
)