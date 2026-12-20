-- TaskTrek v1.0 DDL
-- Одна схема для телефона (drift/SQLite) и ПК (rusqlite/SQLite).
-- Различаются только крейты/библиотеки — SQL одинаковый.
-- Истина: SQLite на телефоне. ПК: кэш + sync_queue.

-- ============================================================
-- 0. Включение WAL (выполняется на каждом соединении, не DDL)
-- ============================================================
-- PRAGMA journal_mode=WAL;
-- PRAGMA foreign_keys=ON;
-- PRAGMA busy_timeout=5000;

-- ============================================================
-- 1. User (v1 — только гостевой режим)
-- ============================================================
CREATE TABLE IF NOT EXISTS "User" (
    id           TEXT PRIMARY KEY,          -- 'guest' в v1
    email        TEXT,                       -- NULL в v1 (аккаунты — v2)
    password_hash TEXT,                      -- NULL в v1
    created_at   INTEGER NOT NULL,          -- unix ms
    settings_json TEXT NOT NULL DEFAULT '{}'
);

-- Гостевая строка создаётся при первом запуске телефона.
INSERT OR IGNORE INTO "User" (id, email, password_hash, created_at, settings_json)
VALUES ('guest', NULL, NULL, (strftime('%s','now') * 1000), '{}');

-- ============================================================
-- 2. Project
-- ============================================================
CREATE TABLE IF NOT EXISTS "Project" (
    id          TEXT PRIMARY KEY,
    user_id     TEXT NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    name        TEXT NOT NULL,
    color       TEXT NOT NULL DEFAULT '#00BFA5',
    icon        TEXT NOT NULL DEFAULT 'folder',
    goal        TEXT,
    deadline    INTEGER,                       -- unix ms, NULL = без дедлайна
    "order"     INTEGER NOT NULL DEFAULT 0,   -- ручная сортировка
    created_at  INTEGER NOT NULL,
    updated_at  INTEGER NOT NULL,
    deleted_at  INTEGER,                       -- soft delete
    version     INTEGER NOT NULL DEFAULT 1    -- только телефон увеличивает
);

CREATE INDEX IF NOT EXISTS idx_project_user ON "Project"(user_id);
CREATE INDEX IF NOT EXISTS idx_project_deleted ON "Project"(deleted_at);

-- ============================================================
-- 3. Task
-- ============================================================
CREATE TABLE IF NOT EXISTS "Task" (
    id               TEXT PRIMARY KEY,
    user_id          TEXT NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    project_id       TEXT REFERENCES "Project"(id) ON DELETE SET NULL,
    title            TEXT NOT NULL,
    description      TEXT,
    status           TEXT NOT NULL DEFAULT 'todo' CHECK (status IN ('todo','in_progress','done','cancelled')),
    priority         TEXT NOT NULL DEFAULT 'medium' CHECK (priority IN ('low','medium','high','critical')),
    due_date         INTEGER,                   -- unix ms (дата без времени)
    due_time         INTEGER,                   -- unix ms (время, если есть)
    repeat_rule      TEXT,                      -- 'daily'|'weekly'|'monthly'|'yearly'|'custom'|NULL
    repeat_interval  INTEGER,                   -- N дней (для 'custom')
    location_reminder TEXT,                     -- v2 (не используется в v1)
    created_at       INTEGER NOT NULL,
    updated_at       INTEGER NOT NULL,
    deleted_at       INTEGER,
    version          INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX IF NOT EXISTS idx_task_user ON "Task"(user_id);
CREATE INDEX IF NOT EXISTS idx_task_project ON "Task"(project_id);
CREATE INDEX IF NOT EXISTS idx_task_status ON "Task"(status);
CREATE INDEX IF NOT EXISTS idx_task_due ON "Task"(due_date, due_time);
CREATE INDEX IF NOT EXISTS idx_task_deleted ON "Task"(deleted_at);
CREATE INDEX IF NOT EXISTS idx_task_updated ON "Task"(updated_at);

-- FTS5 для поиска (телефон и ПК — одинаково)
CREATE VIRTUAL TABLE IF NOT EXISTS "TaskFTS" USING fts5(
    title,
    description,
    content="Task",
    content_rowid="rowid"
);

-- Триггеры для FTS (одинаковые на обеих сторонах)
CREATE TRIGGER IF NOT EXISTS task_fts_insert AFTER INSERT ON "Task" BEGIN
    INSERT INTO "TaskFTS"(rowid, title, description) VALUES (new.rowid, new.title, new.description);
END;
CREATE TRIGGER IF NOT EXISTS task_fts_delete AFTER DELETE ON "Task" BEGIN
    INSERT INTO "TaskFTS"("TaskFTS", rowid, title, description) VALUES('delete', old.rowid, old.title, old.description);
END;
CREATE TRIGGER IF NOT EXISTS task_fts_update AFTER UPDATE ON "Task" BEGIN
    INSERT INTO "TaskFTS"("TaskFTS", rowid, title, description) VALUES('delete', old.rowid, old.title, old.description);
    INSERT INTO "TaskFTS"(rowid, title, description) VALUES (new.rowid, new.title, new.description);
END;

-- ============================================================
-- 4. Subtask
-- ============================================================
CREATE TABLE IF NOT EXISTS "Subtask" (
    id         TEXT PRIMARY KEY,
    task_id    TEXT NOT NULL REFERENCES "Task"(id) ON DELETE CASCADE,
    user_id    TEXT NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    title      TEXT NOT NULL,
    is_done    INTEGER NOT NULL DEFAULT 0 CHECK (is_done IN (0,1)),
    due_date   INTEGER,
    "order"    INTEGER NOT NULL DEFAULT 0,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted_at INTEGER,
    version    INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX IF NOT EXISTS idx_subtask_task ON "Subtask"(task_id);
CREATE INDEX IF NOT EXISTS idx_subtask_user ON "Subtask"(user_id);
CREATE INDEX IF NOT EXISTS idx_subtask_deleted ON "Subtask"(deleted_at);

-- ============================================================
-- 5. Tag + TaskTag
-- ============================================================
CREATE TABLE IF NOT EXISTS "Tag" (
    id         TEXT PRIMARY KEY,
    user_id    TEXT NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    name       TEXT NOT NULL,
    color      TEXT NOT NULL DEFAULT '#00BFA5',
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted_at INTEGER,
    version    INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE IF NOT EXISTS "TaskTag" (
    task_id TEXT NOT NULL REFERENCES "Task"(id) ON DELETE CASCADE,
    tag_id  TEXT NOT NULL REFERENCES "Tag"(id) ON DELETE CASCADE,
    PRIMARY KEY (task_id, tag_id)
);

CREATE INDEX IF NOT EXISTS idx_tag_user ON "Tag"(user_id);

-- ============================================================
-- 6. Reminder
-- ============================================================
CREATE TABLE IF NOT EXISTS "Reminder" (
    id          TEXT PRIMARY KEY,
    task_id     TEXT NOT NULL REFERENCES "Task"(id) ON DELETE CASCADE,
    user_id     TEXT NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    remind_at   INTEGER NOT NULL,              -- unix ms
    channel     TEXT NOT NULL DEFAULT 'local' CHECK (channel IN ('local','push','email')),
    is_sent     INTEGER NOT NULL DEFAULT 0 CHECK (is_sent IN (0,1)),
    snooze_count INTEGER NOT NULL DEFAULT 0,
    created_at  INTEGER NOT NULL,
    updated_at  INTEGER NOT NULL,
    deleted_at  INTEGER,
    version     INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX IF NOT EXISTS idx_reminder_task ON "Reminder"(task_id);
CREATE INDEX IF NOT EXISTS idx_reminder_user ON "Reminder"(user_id);
CREATE INDEX IF NOT EXISTS idx_reminder_time ON "Reminder"(remind_at, is_sent);
CREATE INDEX IF NOT EXISTS idx_reminder_deleted ON "Reminder"(deleted_at);

-- ============================================================
-- 6.1 Attachment (закреплённые файлы/фото; локальный путь, sync только метаданных)
-- ============================================================
CREATE TABLE IF NOT EXISTS "Attachment" (
    id         TEXT PRIMARY KEY,
    task_id    TEXT NOT NULL REFERENCES "Task"(id) ON DELETE CASCADE,
    user_id    TEXT NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    kind       TEXT NOT NULL DEFAULT 'file' CHECK (kind IN ('file','photo')),
    name       TEXT NOT NULL,
    path       TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted_at INTEGER,
    version    INTEGER NOT NULL DEFAULT 1
);
CREATE INDEX IF NOT EXISTS idx_attachment_task ON "Attachment"(task_id);
CREATE INDEX IF NOT EXISTS idx_attachment_user ON "Attachment"(user_id);

-- ============================================================
-- 7. FocusTask (фокус дня)
-- ============================================================
CREATE TABLE IF NOT EXISTS "FocusTask" (
    user_id  TEXT NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    task_id  TEXT NOT NULL REFERENCES "Task"(id) ON DELETE CASCADE,
    date     INTEGER NOT NULL,                  -- unix ms (начало дня)
    PRIMARY KEY (user_id, task_id, date)
);

-- ============================================================
-- 8. SyncQueue — КЛЮЧЕВАЯ ТАБЛИЦА (урок AZS)
-- ============================================================
CREATE TABLE IF NOT EXISTS "SyncQueue" (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id       TEXT NOT NULL,
    entity        TEXT NOT NULL CHECK (entity IN ('task','subtask','project','tag','reminder','focus_task')),
    action        TEXT NOT NULL CHECK (action IN ('upsert','delete')),
    entity_id     TEXT NOT NULL,
    client_uuid   TEXT NOT NULL,                 -- UUIDv4, идемпотентность
    payload_json  TEXT NOT NULL,                 -- JSON полного состояния сущности
    version       INTEGER NOT NULL DEFAULT 1,
    ts            INTEGER NOT NULL,              -- unix ms
    retry_count   INTEGER NOT NULL DEFAULT 0,
    next_retry_at INTEGER NOT NULL,              -- unix ms
    status        TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','sent','acknowledged')),
    direction     TEXT NOT NULL DEFAULT 'to_phone' CHECK (direction IN ('to_phone','to_cloud'))
);

-- Идемпотентность: дубликат client_uuid на принимающей стороне игнорируется.
-- На телефоне — уникальный индекс. На ПК — тоже (если телефон когда-нибудь шлёт обратно).
CREATE UNIQUE INDEX IF NOT EXISTS idx_syncqueue_uuid ON "SyncQueue"(user_id, client_uuid);

CREATE INDEX IF NOT EXISTS idx_syncqueue_pending ON "SyncQueue"(status, next_retry_at);
CREATE INDEX IF NOT EXISTS idx_syncqueue_entity ON "SyncQueue"(entity, entity_id);

-- ============================================================
-- 9. AuditLog — только на телефоне (конфликты, история)
-- ============================================================
CREATE TABLE IF NOT EXISTS "AuditLog" (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id     TEXT NOT NULL,
    action      TEXT NOT NULL CHECK (action IN ('create','update','delete','conflict')),
    entity      TEXT NOT NULL,
    entity_id   TEXT NOT NULL,
    payload_json TEXT NOT NULL,
    ts          INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_auditlog_entity ON "AuditLog"(entity, entity_id);
CREATE INDEX IF NOT EXISTS idx_auditlog_ts ON "AuditLog"(ts);

-- ============================================================
-- 10. Мета (одна строка, хранит last_sync_ts и версию схемы)
-- ============================================================
CREATE TABLE IF NOT EXISTS "Meta" (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);

-- last_sync_ts: unix ms последнего успешного pull. 0 = никогда.
INSERT OR IGNORE INTO "Meta" (key, value) VALUES ('last_sync_ts', '0');
INSERT OR IGNORE INTO "Meta" (key, value) VALUES ('schema_version', '1');
