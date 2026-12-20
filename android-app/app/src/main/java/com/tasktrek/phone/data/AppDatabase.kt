package com.tasktrek.phone.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * База напоминаний (схема v2, title/body — как в Migration_1_2).
 * Отделена от TasktrekDatabase (каноническая схема ddl.sql), чтобы не смешивать
 * двеdifferent схемы таблицы Reminder в одной Room-базе.
 */
@Database(entities = [ReminderEntity::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun reminderDao(): ReminderDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "tasktrek-reminders.db",
                )
                    .addMigrations(Migration_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
