// TaskTrek телефон (Kotlin) — Room-сущности БД-истины. Схема 1:1 из sql/ddl.sql (тот же SQL,
// что crates/tasktrek-core миграция: SQLite на Rust-стороне — телефон/ПК и Room здесь один DDL).
// Имена колонок/таблиц — ровно как в ddl (кавычки верхнего регистра таблиц, snake-колонки).
// v0.2.0. Room хранит enum-names; enum-поля, что в DDL пишутся lowercase raw ("task" и т.п.),
// здесь String — сопоставление через entityKindStr/actionStr (protocol/SyncModels.kt), не Room-enum.

package com.tasktrek.phone.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

// ---------------------------------------------------------------------------
// Ниже — почти прямые @Entity по ddl.sql (одна схема). Типы: INTEGER→Long/Int,
// TEXT→String, 0/1-флаги→Int (is_sent), NULL→String? для deleted_at.
// ---------------------------------------------------------------------------

@Entity(tableName = "User")
data class UserRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "email") val email: String? = null,
    @ColumnInfo(name = "password_hash") val passwordHash: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "settings_json") val settingsJson: String = "{}",
)

@Entity(tableName = "Task")
data class TaskRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "project_id") val projectId: String? = null,
    val title: String,
    val description: String = "",
    val status: String = "todo",               // todo | in_progress | done | cancelled
    val priority: String = "medium",           // low | medium | high | critical
    @ColumnInfo(name = "due_date") val dueDate: Long? = null,
    @ColumnInfo(name = "due_time") val dueTime: Long? = null,
    @ColumnInfo(name = "repeat_rule") val repeatRule: String? = null,
    @ColumnInfo(name = "repeat_interval") val repeatInterval: Long? = null,
    @ColumnInfo(name = "location_reminder") val locationReminder: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    val version: Long = 1,
)

@Entity(tableName = "Subtask")
data class SubtaskRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "user_id") val userId: String,
    val title: String,
    @ColumnInfo(name = "is_done") val isDone: Int = 0,
    @ColumnInfo(name = "due_date") val dueDate: Long? = null,
    @ColumnInfo(name = "order") val order: Long = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    val version: Long = 1,
)

@Entity(tableName = "Tag")
data class TagRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    val name: String,
    val color: String = "#00BFA5",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    val version: Long = 1,
)

@Entity(tableName = "TaskTag", primaryKeys = ["task_id", "tag_id"])
data class TaskTagRow(
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "tag_id") val tagId: String,
)

@Entity(tableName = "Project")
data class ProjectRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    val name: String,
    val color: String = "#00BFA5",
    val icon: String = "folder",
    val goal: String? = null,
    val deadline: Long? = null,
    @ColumnInfo(name = "order") val order: Long = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    val version: Long = 1,
)

@Entity(tableName = "Reminder")
data class ReminderRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "remind_at") val remindAt: Long,
    val channel: String = "local",            // local | push | email
    @ColumnInfo(name = "is_sent") val isSent: Int = 0,   // 0/1 (ddl: INTEGER, дефолт 0)
    @ColumnInfo(name = "snooze_count") val snoozeCount: Int = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    val version: Long = 1,
)

@Entity(tableName = "FocusTask", primaryKeys = ["user_id", "task_id", "date"])
data class FocusTaskRow(
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "task_id") val taskId: String,
    val date: Long,
)

// ---------------------------------------------------------------------------
// SyncQueue — КЛЮЧЕВАЯ таблица (урок AZS). Ровно ddl.sql (action/entity/lowercase raw).
// ---------------------------------------------------------------------------

@Entity(tableName = "SyncQueue")
data class SyncQueueRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "user_id") val userId: String,
    val entity: String,       // "task" | "subtask" | ... (lowercase raw, entityKindStr)
    val action: String,       // "upsert" | "delete" (actionStr)
    @ColumnInfo(name = "entity_id") val entityId: String,
    @ColumnInfo(name = "client_uuid") val clientUuid: String,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    val version: Long = 1,
    val ts: Long,
    @ColumnInfo(name = "retry_count") val retryCount: Int = 0,
    @ColumnInfo(name = "next_retry_at") val nextRetryAt: Long,
    val status: String = "pending",
    val direction: String = "to_phone",
)

@Entity(tableName = "AuditLog")
data class AuditLogRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "user_id") val userId: String,
    val action: String,                    // create | update | delete | conflict
    val entity: String,
    @ColumnInfo(name = "entity_id") val entityId: String,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    val ts: Long,
)

@Entity(tableName = "Meta")
data class MetaRow(
    @PrimaryKey val key: String,
    val value: String,
)

// ---------------------------------------------------------------------------
// AppDatabase (этап 1: сущности + схема; DAO/события — этап 2/3).
// ---------------------------------------------------------------------------

@Database(
    entities = [
        UserRow::class, TaskRow::class, SubtaskRow::class, TagRow::class, TaskTagRow::class,
        ProjectRow::class, ReminderRow::class, FocusTaskRow::class,
        SyncQueueRow::class, AuditLogRow::class, MetaRow::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class TasktrekDatabase : RoomDatabase() {
    abstract fun metaDao(): MetaDao
}

@Dao
interface MetaDao {
    @Query("SELECT value FROM Meta WHERE key = 'last_sync_ts'")
    fun lastSyncTs(): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(row: MetaRow)

    @Query("SELECT count(*) FROM SyncQueue WHERE user_id = :user AND direction = 'to_phone' AND status = 'pending'")
    fun pendingOutboxCount(user: String): Int
}

/** Тип-конвертеры: сейчас тривиальны (Long даты как есть); расширение — этап 2. */
class TrekConverters { companion object }
