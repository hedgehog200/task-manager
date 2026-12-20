package com.tasktrek.phone.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Миграция базы данных с версии 1 на версию 2.
 * Добавляет таблицу Reminder для хранения напоминаний с привязкой ко времени.
 */
object Migration_1_2 : Migration(1, 2) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // Создаем таблицу напоминаний
        database.execSQL("""
            CREATE TABLE IF NOT EXISTS `Reminder` (
                `id` TEXT NOT NULL,
                `task_id` TEXT NOT NULL,
                `user_id` TEXT NOT NULL,
                `remind_at` INTEGER NOT NULL,
                `title` TEXT NOT NULL,
                `body` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `deleted_at` INTEGER,
                `version` INTEGER NOT NULL DEFAULT 1,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`task_id`) REFERENCES `Task`(`id`) ON DELETE CASCADE,
                FOREIGN KEY(`user_id`) REFERENCES `User`(`id`) ON DELETE CASCADE
            )
        """.trimIndent())

        // Индексы для быстрой выборки ближайших напоминаний
        database.execSQL("CREATE INDEX IF NOT EXISTS `idx_reminder_task` ON `Reminder` (`task_id`)")
        database.execSQL("CREATE INDEX IF NOT EXISTS `idx_reminder_user` ON `Reminder` (`user_id`)")
        database.execSQL("CREATE INDEX IF NOT EXISTS `idx_reminder_time` ON `Reminder` (`remind_at`)")
    }
}