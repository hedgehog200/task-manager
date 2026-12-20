// TaskTrek телефон (Kotlin) — БД-истина: sqlite-слой сервера + pull-роль B; построчный порт
// `crates/tasktrek-core/src/sync.rs` (tx=одна транзакция; DDL=sql/ddl.sql — источник схемы у Room/Rust).
// Тип дескриптора — framework `android.database.sqlite.SQLiteDatabase` (Room тут не оборачиваем:
// main открывает тот же файл напрямую — openDatabase — один процесс, та же истина, как core Connection).
// v0.2.0.

package com.tasktrek.phone.server

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.tasktrek.phone.protocol.Action
import com.tasktrek.phone.protocol.EntityKind
import com.tasktrek.phone.protocol.PushRequest
import com.tasktrek.phone.protocol.PushResult
import com.tasktrek.phone.protocol.SyncChange

// -- 0. миграция/wal: PRAGMA + CREATEs 1:1 ddl.sql (идемпотентно, ровно Rust migrate) --

fun SQLiteDatabase.enableTrekWal() {
    // PRAGMA возвращают строку — их нельзя выполнять через execSQL (Android кидает SQLiteException).
    rawQuery("PRAGMA foreign_keys=ON", null).use { it.moveToFirst() }
    rawQuery("PRAGMA busy_timeout=5000", null).use { it.moveToFirst() }
    rawQuery("PRAGMA journal_mode=WAL", null).use { it.moveToFirst() }
}

fun SQLiteDatabase.migrateTrek1() {
    listOf(
        "CREATE TABLE IF NOT EXISTS \"User\" (id TEXT PRIMARY KEY, email TEXT, password_hash TEXT, created_at INTEGER NOT NULL, settings_json TEXT NOT NULL DEFAULT '{}')",
        "CREATE TABLE IF NOT EXISTS \"Task\" (id TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES \"User\"(id) ON DELETE CASCADE, project_id TEXT REFERENCES \"Project\"(id) ON DELETE SET NULL, title TEXT NOT NULL, description TEXT, status TEXT NOT NULL DEFAULT 'todo' CHECK (status IN ('todo','in_progress','done','cancelled')), priority TEXT NOT NULL DEFAULT 'medium' CHECK (priority IN ('low','medium','high','critical')), due_date INTEGER, due_time INTEGER, repeat_rule TEXT, repeat_interval INTEGER, location_reminder TEXT, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER, version INTEGER NOT NULL DEFAULT 1)",
        "CREATE TABLE IF NOT EXISTS \"Subtask\" (id TEXT PRIMARY KEY, task_id TEXT NOT NULL REFERENCES \"Task\"(id) ON DELETE CASCADE, user_id TEXT NOT NULL REFERENCES \"User\"(id) ON DELETE CASCADE, title TEXT NOT NULL, is_done INTEGER NOT NULL DEFAULT 0, due_date INTEGER, \"order\" INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER, version INTEGER NOT NULL DEFAULT 1)",
        "CREATE TABLE IF NOT EXISTS \"Project\" (id TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES \"User\"(id) ON DELETE CASCADE, name TEXT NOT NULL, color TEXT NOT NULL DEFAULT '#00BFA5', icon TEXT NOT NULL DEFAULT 'folder', goal TEXT, deadline INTEGER, \"order\" INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER, version INTEGER NOT NULL DEFAULT 1)",
        "CREATE TABLE IF NOT EXISTS \"Tag\" (id TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES \"User\"(id) ON DELETE CASCADE, name TEXT NOT NULL, color TEXT NOT NULL DEFAULT '#00BFA5', created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER, version INTEGER NOT NULL DEFAULT 1)",
        "CREATE TABLE IF NOT EXISTS \"TaskTag\" (task_id TEXT NOT NULL REFERENCES \"Task\"(id) ON DELETE CASCADE, tag_id TEXT NOT NULL REFERENCES \"Tag\"(id) ON DELETE CASCADE, PRIMARY KEY (task_id, tag_id))",
        "CREATE TABLE IF NOT EXISTS \"Reminder\" (id TEXT PRIMARY KEY, task_id TEXT NOT NULL REFERENCES \"Task\"(id) ON DELETE CASCADE, user_id TEXT NOT NULL REFERENCES \"User\"(id) ON DELETE CASCADE, remind_at INTEGER NOT NULL, channel TEXT NOT NULL DEFAULT 'local' CHECK (channel IN ('local','push','email')), is_sent INTEGER NOT NULL DEFAULT 0, snooze_count INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER, version INTEGER NOT NULL DEFAULT 1)",
        "CREATE TABLE IF NOT EXISTS \"FocusTask\" (user_id TEXT NOT NULL REFERENCES \"User\"(id) ON DELETE CASCADE, task_id TEXT NOT NULL REFERENCES \"Task\"(id) ON DELETE CASCADE, date INTEGER NOT NULL, PRIMARY KEY (user_id, task_id, date))",
        "CREATE TABLE IF NOT EXISTS \"SyncQueue\" (id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT NOT NULL, entity TEXT NOT NULL, action TEXT NOT NULL, entity_id TEXT NOT NULL, client_uuid TEXT NOT NULL, payload_json TEXT NOT NULL, version INTEGER NOT NULL DEFAULT 1, ts INTEGER NOT NULL, retry_count INTEGER NOT NULL DEFAULT 0, next_retry_at INTEGER NOT NULL, status TEXT NOT NULL DEFAULT 'pending', direction TEXT NOT NULL DEFAULT 'to_phone', UNIQUE(user_id, client_uuid))",
        "CREATE TABLE IF NOT EXISTS \"AuditLog\" (id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT NOT NULL, action TEXT NOT NULL, entity TEXT NOT NULL, entity_id TEXT NOT NULL, payload_json TEXT NOT NULL, ts INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS \"Meta\" (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
        "CREATE TABLE IF NOT EXISTS \"Attachment\" (id TEXT PRIMARY KEY, task_id TEXT NOT NULL REFERENCES \"Task\"(id) ON DELETE CASCADE, user_id TEXT NOT NULL REFERENCES \"User\"(id) ON DELETE CASCADE, kind TEXT NOT NULL DEFAULT 'file' CHECK (kind IN ('file','photo')), name TEXT NOT NULL, path TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER, version INTEGER NOT NULL DEFAULT 1)",
        "CREATE INDEX IF NOT EXISTS idx_attachment_task ON \"Attachment\"(task_id)",
        "INSERT OR IGNORE INTO \"Meta\" (key, value) VALUES ('last_sync_ts', '0')",
        // guest должен существовать: Task/Project/SyncQueue ссылаются на User(id).
        "INSERT OR IGNORE INTO \"User\" (id, email, password_hash, created_at, settings_json) VALUES ('guest','guest@tasktrek.local','',0,'{}')",
    ).forEach { execSQL(it) }
}

// -- 1. raw-слой (реальные API, параметро-форма, без extension-приёмников в теле) --

private fun nowMs(): Long = System.currentTimeMillis()

private fun oneText(db: SQLiteDatabase, sql: String, arg: String): String? =
    db.rawQuery(sql, arrayOf(arg)).use { c: Cursor -> if (c.moveToFirst()) c.getString(0) else null }

private fun entityTable(e: String): String = when (e) {
    "task" -> "Task"; "subtask" -> "Subtask"; "project" -> "Project"; "tag" -> "Tag"
    "reminder" -> "Reminder"; "attachment" -> "Attachment"; "focus_task" -> "FocusTask"; else -> e
}

private fun payloadOf(json: String?, key: String): String = try {
    org.json.JSONObject(json ?: "{}").optString(key, "")
} catch (_: Exception) { "" }

private fun rowTableJson(db: SQLiteDatabase, table: String, id: String): String =
    db.rawQuery("SELECT json_object('id', id, 'user_id', user_id, 'title', title, 'status', status, 'priority', priority, 'created_at', created_at, 'updated_at', updated_at, 'deleted_at', deleted_at, 'version', version) FROM \"$table\" WHERE id=?1", arrayOf(id)).use { c: Cursor -> if (c.moveToFirst()) c.getString(0) else "{}" }

// -- 2. enqueue_entity_change: строка + outbox ОДНОЙ транзакцией (урок AZS, как core) --

fun enqueueEntityChange(db: SQLiteDatabase, user: String, entity: String, entityId: String, version: Long) {
    db.beginTransaction()
    try {
        db.execSQL("INSERT OR REPLACE INTO \"Task\" (id, user_id, title, status, priority, created_at, updated_at, version) VALUES (?1,?2,?3,?4,?5,?6,?7,?8)", arrayOf(entityId, user, "", "todo", "medium", nowMs(), nowMs(), version))
        db.execSQL("INSERT OR REPLACE INTO \"SyncQueue\" (user_id, entity, action, entity_id, client_uuid, payload_json, version, ts, retry_count, next_retry_at, status, direction) VALUES (?1,?2,'upsert',?3,?4,?5,?6,?7,0,?7,'pending','to_phone')", arrayOf(user, entity, entityId, java.util.UUID.randomUUID().toString(), rowTableJson(db, entityTable(entity), entityId), version, nowMs()))
        db.setTransactionSuccessful()
    } finally { db.endTransaction() }
}

// -- 3. apply_push: idempotent client_uuid; конфликт version→AuditLog; pull в ответе --

data class PushChange(val entity: String, val entityId: String, val action: String, val version: Long, val payload: String?, val clientUuid: String, val ts: Long)
data class PushRequestW(val changes: List<PushChange>, val clientTs: Long)
data class PushResultW(val acknowledged: List<String>, val changes: List<SyncChange>, val serverTs: Long)

fun SQLiteDatabase.applyPush(user: String, req: PushRequest): PushResult {
    beginTransaction()
    try {
        val ack = ArrayList<String>()
        val conflicts = ArrayList<Triple<String, String, String>>()
        var latestTs = req.clientTs
        for (ch in req.changes) {
            val already = oneText(this, "SELECT EXISTS(SELECT 1 FROM \"SyncQueue\" WHERE user_id=?1 AND client_uuid=?2)", ch.clientUuid)?.toInt() ?: 0
            if (already == 1) { ack.add(ch.clientUuid); continue }
            val curVer = oneText(this, "SELECT version FROM \"${entityTable(ch.entity)}\" WHERE id=?1", ch.entityId)?.toLongOrNull()
            if (curVer != null && ch.version < curVer) {
                conflicts.add(Triple(ch.entity, ch.entityId, ch.payloadString() ?: "{}"))
                ack.add(ch.clientUuid)
                continue
            }
            if (ch.action.equals("delete", ignoreCase = true)) {
                val ts = nowMs()
                execSQL("UPDATE \"${entityTable(ch.entity)}\" SET deleted_at=?1, updated_at=?1 WHERE id=?2", arrayOf(ts, ch.entityId))
            } else if (ch.entity.equals("project", ignoreCase = true)) {
                execSQL("INSERT OR REPLACE INTO \"Project\" (id, user_id, name, color, icon, \"order\", created_at, updated_at, version) VALUES (?1,?2,?3,?4,?5,0,?6,?6,?7)", arrayOf(ch.entityId, user, payloadOf(ch.payloadString(), "name"), "#00BFA5", "folder", nowMs(), ch.version))
            } else if (ch.entity.equals("attachment", ignoreCase = true)) {
                val ts = nowMs()
                execSQL("INSERT OR REPLACE INTO \"Attachment\" (id,task_id,user_id,kind,name,path,created_at,updated_at,version) VALUES (?1,?2,?3,?4,?5,?6,?7,?7,?8)",
                    arrayOf(ch.entityId, payloadOf(ch.payloadString(), "task_id"), user,
                        payloadOf(ch.payloadString(), "kind").ifBlank { "file" }, payloadOf(ch.payloadString(), "name"),
                        payloadOf(ch.payloadString(), "path"), ts, ch.version))
            } else {
                val ts = nowMs()
                // created_at NOT NULL в ddl.sql; status ограничен CHECK-ом.
                val rawStatus = payloadOf(ch.payloadString(), "status")
                val status = if (rawStatus in setOf("todo", "in_progress", "done", "cancelled")) rawStatus else "todo"
                val prio = payloadOf(ch.payloadString(), "priority").takeIf { it in setOf("low", "medium", "high", "critical") } ?: "medium"
                execSQL("INSERT OR REPLACE INTO \"${entityTable(ch.entity)}\" (id, user_id, title, status, priority, created_at, updated_at, version) VALUES (?1,?2,?3,?4,?5,?6,?6,?7)", arrayOf(ch.entityId, user, payloadOf(ch.payloadString(), "title"), status, prio, ts, ch.version))
            }
            try {
                execSQL("INSERT INTO \"SyncQueue\" (user_id, entity, action, entity_id, client_uuid, payload_json, version, ts, retry_count, next_retry_at, status, direction) VALUES (?1,?2,'upsert',?3,?4,?5,?6,?7,0,?7,'acknowledged','to_phone')", arrayOf(user, ch.entity, ch.entityId, ch.clientUuid, ch.payloadString() ?: "{}", ch.version, ch.ts))
            } catch (e: android.database.sqlite.SQLiteConstraintException) {
                // Идемпотентность: тот же client_uuid уже в очереди (например nil-UUID
                // от повторного push) — не падаем, просто подтверждаем как в Rust.
                android.util.Log.d("TaskTrekSync", "duplicate client_uuid acknowledged: ${ch.clientUuid}")
            }
            if (ch.ts > latestTs) latestTs = ch.ts
            ack.add(ch.clientUuid)
        }
        for ((e, i, p) in conflicts) execSQL("INSERT INTO \"AuditLog\" (user_id, action, entity, entity_id, payload_json, ts) VALUES (?1,'conflict',?2,?3,?4,?5)", arrayOf(user, e, i, p, nowMs()))
        val out = pullSinceDb(this, user, req.clientTs)
        setTransactionSuccessful()
        return PushResult(ack, out, nowMs())
    } finally { endTransaction() }
}

// -- 4. pull (json_object как в Rust core — json(*) нет в системном SQLite Android), verify, outbox, ack --

fun pullSince(db: SQLiteDatabase, user: String, since: Long): List<SyncChange> = pullSinceDb(db, user, since)

private fun pullSinceDb(db: SQLiteDatabase, user: String, since: Long): List<SyncChange> {
    val out = ArrayList<SyncChange>()
    // FocusTask has a composite PK (no id column) and isn't part of pull in the Rust
    // reference (pull_changes_tx covers Task/Subtask/Project/Tag/Reminder/Attachment).
    for (t in listOf("Task", "Subtask", "Project", "Tag", "Reminder")) {
        // Явный json_object: на Android нет json(*), но есть json_object().
        val pairs = if (t == "Task") {
            "json_object('id', id, 'user_id', user_id, 'title', title, 'status', status, 'priority', priority, 'created_at', created_at, 'updated_at', updated_at, 'deleted_at', deleted_at, 'version', version)"
        } else {
            "json_object('id', id, 'updated_at', updated_at, 'deleted_at', deleted_at, 'version', version)"
        }
        db.rawQuery("SELECT id, version, updated_at, deleted_at, $pairs FROM \"$t\" WHERE user_id=?1 AND updated_at > ?2", arrayOf(user, since.toString())).use { c: Cursor ->
            // client_uuid обязан быть валидным UUID: Rust десериализует его в Uuid,
            // пустая строка ломает ответ ("error decoding response body").
            val nilUuid = "00000000-0000-0000-0000-000000000000"
            while (c.moveToNext()) out.add(SyncChange(entityOf(t), c.getString(0), if (!c.isNull(3)) Action.Delete else Action.Upsert, c.getLong(1), c.getString(4), nilUuid, c.getLong(2)))
        }
    }
    return out
}

private fun entityOf(t: String) = when (t) { "Task" -> EntityKind.Task; "Subtask" -> EntityKind.Subtask; "Project" -> EntityKind.Project; "Tag" -> EntityKind.Tag; "Reminder" -> EntityKind.Reminder; else -> EntityKind.FocusTask }

data class VerifyCounts(val count: Long, val maxTs: Long)

fun SQLiteDatabase.verifyCounts(user: String) = buildMap<String, VerifyCounts> {
    for (t in listOf("Task", "Subtask", "Project", "Tag", "Reminder", "FocusTask")) {
        rawQuery("SELECT count(*), max(updated_at) FROM \"$t\" WHERE user_id=?1", arrayOf(user)).use { c: Cursor -> put(t, if (c.moveToFirst()) VerifyCounts(c.getLong(0), c.getLong(1)) else VerifyCounts(0, 0)) }
    }
}

data class SyncQueueRow(val entity: String, val action: String, val entityId: String, val clientUuid: String, val payload: String, val version: Long, val ts: Long)

fun SQLiteDatabase.pollOutbox(user: String): List<SyncQueueRow> {
    val out = ArrayList<SyncQueueRow>()
    rawQuery("SELECT entity, action, entity_id, client_uuid, payload_json, version, ts FROM \"SyncQueue\" WHERE user_id=?1 AND direction='to_phone' AND status='pending' AND next_retry_at <= ?2 ORDER BY id LIMIT 100", arrayOf(user, nowMs().toString())).use { c: Cursor ->
        while (c.moveToNext()) out.add(SyncQueueRow(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5), c.getLong(6)))
    }
    return out
}

fun SQLiteDatabase.markOutboxAcked(uuids: List<String>) {
    if (uuids.isEmpty()) return
    val ph = uuids.joinToString(",") { "?" }
    execSQL("UPDATE \"SyncQueue\" SET status='acknowledged' WHERE client_uuid IN ($ph)", uuids.toTypedArray())
}

// -- 5. pull ПК → истина телефона без outbox (роль B, как core apply_pull) --

fun applyPullChangesInto(db: SQLiteDatabase, changes: List<SyncChange>) {
    for (ch in changes) {
        if (ch.entity != EntityKind.Task) continue
        val p = org.json.JSONObject(ch.payload.ifBlank { "{}" })
        db.execSQL("INSERT OR REPLACE INTO \"Task\" (id, user_id, title, status, priority, created_at, updated_at, deleted_at, version) VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9)", arrayOf(ch.entityId, "guest", p.optString("title", ""), p.optString("status", "todo"), p.optString("priority", "medium"), p.optLong("created_at", nowMs()), p.optLong("updated_at", nowMs()), if (p.has("deleted_at") && !p.isNull("deleted_at")) p.optLong("deleted_at") else null, p.optLong("version", 1)))
    }
}

// -- 6. FR-2.3 напоминания (is_sent + чип) --

fun dueReminders(db: SQLiteDatabase, user: String, now: Long): List<Triple<String, String, Long>> {
    val out = ArrayList<Triple<String, String, Long>>()
    db.rawQuery("SELECT r.id, t.title, r.remind_at FROM \"Reminder\" r JOIN \"Task\" t ON t.id = r.task_id WHERE r.user_id=?1 AND r.remind_at <= ?2 AND r.is_sent = 0 AND r.deleted_at IS NULL AND t.deleted_at IS NULL ORDER BY r.remind_at ASC LIMIT 20", arrayOf(user, now.toString())).use { c: Cursor ->
        while (c.moveToNext()) out.add(Triple(c.getString(0), c.getString(1), c.getLong(2)))
    }
    return out
}

fun markReminderSent(db: SQLiteDatabase, reminderId: String) {
    db.execSQL("UPDATE \"Reminder\" SET is_sent=1, updated_at=?1 WHERE id=?2", arrayOf(nowMs(), reminderId))
}

// top-level имена, которые ждёт Main (алиасы совместимости импорта):
fun dueRemindersMail(db: SQLiteDatabase, user: String, now: Long) = dueReminders(db, user, now)
fun markReminderSentDb(db: SQLiteDatabase, reminderId: String) = markReminderSent(db, reminderId)