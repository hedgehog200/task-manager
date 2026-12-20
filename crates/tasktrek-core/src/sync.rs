//! Транзакционная работа с `SyncQueue` и алгоритм push/pull/verify.
//!
//! Ключевое правило (урок AZS):
//!   изменение основной таблицы + запись в `SyncQueue` = **одна** транзакция.
//!
//! Функции не зависят от eframe/axum/reqwest. Телефон вызывает их внутри axum-обработчика,
//! ПК — внутри reqwest-ответа. Один код на обеих сторонах.

use rusqlite::{params, Connection, Transaction};
use tracing::info;
use uuid::Uuid;

use crate::model::{
    now_ms, Action, EntityKind, SyncChange, SyncDirection, SyncRequest, SyncResponse,
    VerifyResponse, VerifyTable,
};

// ---------------------------------------------------------------------------
// 1. Вставка локального изменения в SyncQueue (в той же транзакции, что и строка).
// ---------------------------------------------------------------------------

/// Добавить запись в `SyncQueue`. Вызывается **внутри** существующей транзакции `tx`,
/// в которой уже изменена основная таблица (Task/Project/...). payload — полный JSON
/// строки (здесь — прочитанный `enqueue_entity_change` из json_object(...)).
pub fn enqueue_local_change(
    tx: &Transaction,
    user_id: &str,
    entity: EntityKind,
    entity_id: Uuid,
    action: Action,
    version: i64,
    payload_json: &str,
    direction: SyncDirection,
) -> Result<(), rusqlite::Error> {
    let client_uuid = Uuid::new_v4();
    let ts = now_ms();
    tx.execute(
        "INSERT INTO \"SyncQueue\"
         (user_id, entity, action, entity_id, client_uuid, payload_json, version, ts, retry_count, next_retry_at, status, direction)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, 0, ?8, 'pending', ?9)",
        params![user_id, entity.as_str(), action.as_str(), entity_id.to_string(), client_uuid.to_string(), payload_json, version, ts, direction.as_str()],
    )?;
    Ok(())
}

/// Изменение сущности + payload = `json_object('колонка', значение, ...)` строки — в той же
/// транзакции, что и изменение основной таблицы. Полный payload → применяющая сторона
/// (apply_entity_change, ON CONFLICT DO UPDATE) не затирает отсутствующие колонки.
pub fn enqueue_entity_change(
    tx: &Transaction,
    user_id: &str,
    entity: EntityKind,
    entity_id: Uuid,
    action: Action,
    version: i64,
    direction: SyncDirection,
) -> Result<(), rusqlite::Error> {
    let table = entity_table(entity);
    let pairs = match entity {
        EntityKind::Task => "json_object('id', id, 'user_id', user_id, 'title', title, 'status', status, 'priority', priority, 'created_at', created_at, 'updated_at', updated_at, 'deleted_at', deleted_at, 'version', version)",
        _ => "json_object('id', id, 'updated_at', updated_at, 'deleted_at', deleted_at, 'version', version)",
    };
    let payload: String = tx.query_row(
        &format!("SELECT {pairs} FROM \"{table}\" WHERE id=?1"),
        [entity_id.to_string()],
        |r| r.get(0),
    )?;
    enqueue_local_change(
        tx, user_id, entity, entity_id, action, version, &payload, direction,
    )
}

// ---------------------------------------------------------------------------
// 2. apply_push — сторона ТЕЛЕФОНА (истина). Транзакция + конфликт + pull в ответе.
// ---------------------------------------------------------------------------

/// Применяет push от ПК на телефоне (истина). Одна транзакция.
/// Дубликат `client_uuid` → игнорируется (идемпотентность, ack).
pub fn apply_push(
    conn: &mut Connection,
    req: &SyncRequest,
    user_id: &str,
) -> Result<SyncResponse, ApplyError> {
    let tx = conn.transaction()?;
    let mut acknowledged = Vec::new();
    let mut conflict_log: Vec<(EntityKind, Uuid, serde_json::Value)> = Vec::new();
    let mut latest_ts = req.client_ts;

    for change in &req.changes {
        let already: bool = tx.query_row(
            "SELECT EXISTS(SELECT 1 FROM \"SyncQueue\" WHERE user_id=?1 AND client_uuid=?2)",
            params![user_id, change.client_uuid.to_string()],
            |r| r.get(0),
        )?;
        if already {
            acknowledged.push(change.client_uuid);
            continue;
        }

        let current_version: Option<i64> =
            current_entity_version(&tx, change.entity, &change.entity_id.to_string())?;
        if let Some(cv) = current_version {
            if change.version < cv {
                conflict_log.push((change.entity, change.entity_id, change.payload.clone()));
                acknowledged.push(change.client_uuid);
                continue;
            }
        }

        apply_entity_change(&tx, change, user_id)?;
        tx.execute(
            "INSERT INTO \"SyncQueue\"
             (user_id, entity, action, entity_id, client_uuid, payload_json, version, ts, retry_count, next_retry_at, status, direction)
             VALUES (?1, ?2, 'upsert', ?3, ?4, ?5, ?6, ?7, 0, ?7, 'acknowledged', 'to_phone')",
            params![user_id, change.entity.as_str(), change.entity_id.to_string(), change.client_uuid.to_string(), change.payload.to_string(), change.version, change.ts],
        )?;
        acknowledged.push(change.client_uuid);
        if change.ts > latest_ts {
            latest_ts = change.ts;
        }
    }

    for (entity, entity_id, payload) in conflict_log {
        tx.execute(
            "INSERT INTO \"AuditLog\" (user_id, action, entity, entity_id, payload_json, ts)
             VALUES (?1, 'conflict', ?2, ?3, ?4, ?5)",
            params![
                user_id,
                entity.as_str(),
                entity_id.to_string(),
                payload.to_string(),
                now_ms()
            ],
        )?;
    }

    let changes = pull_changes(&tx, user_id, req.client_ts)?;
    let server_ts = now_ms();
    tx.commit()?;
    info!(
        ack = acknowledged.len(),
        changes = changes.len(),
        "push applied"
    );
    Ok(SyncResponse {
        acknowledged,
        changes,
        server_ts,
    })
}

// ---------------------------------------------------------------------------
// 3. apply_pull — сторона ПК (кэш). Не пишет в SyncQueue.
// ---------------------------------------------------------------------------

pub fn apply_pull(
    conn: &mut Connection,
    changes: &[SyncChange],
    user_id: &str,
) -> Result<(), ApplyError> {
    let tx = conn.transaction()?;
    for change in changes {
        apply_entity_change(&tx, change, user_id)?;
    }
    tx.execute(
        "INSERT OR REPLACE INTO \"Meta\" (key, value) VALUES ('last_sync_ts', ?1)",
        params![now_ms().to_string()],
    )?;
    tx.commit()?;
    Ok(())
}

// ---------------------------------------------------------------------------
// 4. pull_changes — изменения с `ts > since` (полный JSON-пейлоад json_object).
// ---------------------------------------------------------------------------

pub fn pull_changes(
    conn: &Connection,
    user_id: &str,
    since: i64,
) -> Result<Vec<SyncChange>, rusqlite::Error> {
    pull_changes_tx(conn, user_id, since)
}

fn pull_changes_tx(
    conn: &Connection,
    user_id: &str,
    since: i64,
) -> Result<Vec<SyncChange>, rusqlite::Error> {
    let mut out = Vec::new();
    pull_table(conn, user_id, since, EntityKind::Task, "Task", &mut out)?;
    pull_table(
        conn,
        user_id,
        since,
        EntityKind::Subtask,
        "Subtask",
        &mut out,
    )?;
    pull_table(
        conn,
        user_id,
        since,
        EntityKind::Project,
        "Project",
        &mut out,
    )?;
    pull_table(conn, user_id, since, EntityKind::Tag, "Tag", &mut out)?;
    pull_table(
        conn,
        user_id,
        since,
        EntityKind::Reminder,
        "Reminder",
        &mut out,
    )?;
    pull_table(
        conn,
        user_id,
        since,
        EntityKind::Attachment,
        "Attachment",
        &mut out,
    )?;
    Ok(out)
}

fn pull_table(
    conn: &Connection,
    user_id: &str,
    since: i64,
    entity: EntityKind,
    table: &str,
    out: &mut Vec<SyncChange>,
) -> Result<(), rusqlite::Error> {
    let pairs = match entity {
        EntityKind::Task => "json_object('id', id, 'user_id', user_id, 'title', title, 'status', status, 'priority', priority, 'created_at', created_at, 'updated_at', updated_at, 'deleted_at', deleted_at, 'version', version)",
        _ => "json_object('id', id, 'updated_at', updated_at, 'deleted_at', deleted_at, 'version', version)",
    };
    let sql = format!("SELECT id, version, updated_at, deleted_at, {pairs} FROM \"{table}\" WHERE user_id=?1 AND updated_at > ?2");
    let mut stmt = conn.prepare(&sql)?;
    let rows = stmt.query_map(params![user_id, since], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, i64>(1)?,
            r.get::<_, i64>(2)?,
            r.get::<_, Option<i64>>(3)?,
            r.get::<_, String>(4)?,
        ))
    })?;

    for row in rows {
        let (id, version, updated_at, deleted_at, payload_str) = row?;
        let entity_id = Uuid::parse_str(&id).unwrap_or(Uuid::nil());
        let payload: serde_json::Value =
            serde_json::from_str(&payload_str).unwrap_or(serde_json::Value::Null);
        let action = if deleted_at.is_some() {
            Action::Delete
        } else {
            Action::Upsert
        };
        out.push(SyncChange {
            entity,
            entity_id,
            action,
            version,
            payload,
            client_uuid: Uuid::nil(),
            ts: updated_at,
        });
    }
    Ok(())
}

// ---------------------------------------------------------------------------
// 5. verify_integrity — count + max(updated_at) по каждой таблице.
// ---------------------------------------------------------------------------

pub fn verify_integrity(
    conn: &Connection,
    user_id: &str,
) -> Result<VerifyResponse, rusqlite::Error> {
    let tables = ["Task", "Subtask", "Project", "Tag", "Reminder"];
    let mut map = std::collections::BTreeMap::new();
    for t in tables {
        let (count, max_ts): (i64, Option<i64>) = conn.query_row(
            &format!("SELECT count(*), max(updated_at) FROM \"{t}\" WHERE user_id=?1"),
            [user_id],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )?;
        map.insert(
            t.to_string(),
            VerifyTable {
                count,
                max_ts: max_ts.unwrap_or(0),
            },
        );
    }
    Ok(VerifyResponse { tables: map })
}

// ---------------------------------------------------------------------------
// 6. Исходящая очередь ПК: SELECT pending → SyncChange[]; mark acknowledged.
// ---------------------------------------------------------------------------

pub fn pull_outbox(conn: &Connection, user_id: &str) -> Result<Vec<SyncChange>, rusqlite::Error> {
    let mut stmt = conn.prepare(
        "SELECT entity, action, entity_id, client_uuid, payload_json, ts, version
         FROM \"SyncQueue\" WHERE user_id=?1 AND direction='to_phone' AND status='pending' AND next_retry_at <= ?2
         ORDER BY id LIMIT 100",
    )?;
    let rows = stmt.query_map(params![user_id, now_ms()], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, String>(1)?,
            r.get::<_, String>(2)?,
            r.get::<_, String>(3)?,
            r.get::<_, String>(4)?,
            r.get::<_, i64>(5)?,
            r.get::<_, i64>(6)?,
        ))
    })?;

    let mut out = Vec::new();
    for row in rows {
        let (entity_str, action_str, entity_id, client_uuid, payload_json, ts, version) = row?;
        let entity = match entity_str.as_str() {
            "task" => EntityKind::Task,
            "subtask" => EntityKind::Subtask,
            "project" => EntityKind::Project,
            "tag" => EntityKind::Tag,
            "reminder" => EntityKind::Reminder,
            "attachment" => EntityKind::Attachment,
            "focus_task" => EntityKind::FocusTask,
            other => {
                return Err(rusqlite::Error::InvalidColumnName(format!(
                    "unknown entity {other}"
                )))
            }
        };
        let action = match action_str.as_str() {
            "upsert" => Action::Upsert,
            "delete" => Action::Delete,
            other => {
                return Err(rusqlite::Error::InvalidColumnName(format!(
                    "unknown action {other}"
                )))
            }
        };
        let payload: serde_json::Value =
            serde_json::from_str(&payload_json).unwrap_or(serde_json::Value::Null);
        out.push(SyncChange {
            entity,
            entity_id: Uuid::parse_str(&entity_id).unwrap_or(Uuid::nil()),
            action,
            version,
            payload,
            client_uuid: Uuid::parse_str(&client_uuid).unwrap_or(Uuid::nil()),
            ts,
        });
    }
    Ok(out)
}

/// Помечает записи outbox как acknowledged по client_uuid (после успешного push).
pub fn mark_outbox_acknowledged(
    tx: &Transaction,
    client_uuids: &[Uuid],
) -> Result<(), rusqlite::Error> {
    if client_uuids.is_empty() {
        return Ok(());
    }
    let mut sql =
        String::from("UPDATE \"SyncQueue\" SET status='acknowledged' WHERE client_uuid IN (");
    let ph: Vec<String> = (1..=client_uuids.len()).map(|i| format!("?{i}")).collect();
    sql.push_str(&ph.join(", "));
    sql.push(')');
    // Один execute со всеми UUID: SQL имеет N плейсхолдеров, поэтому и параметров
    // должно быть N. Вызов execute с одним параметром давал "Got 1, needed N".
    let vals: Vec<String> = client_uuids.iter().map(|u| u.to_string()).collect();
    tx.execute(&sql, rusqlite::params_from_iter(vals))?;
    Ok(())
}

// ---------------------------------------------------------------------------
// 7. Напоминания (FR-2.3): due_reminders + mark_reminder_sent.
// ---------------------------------------------------------------------------

/// Напоминания с `remind_at <= now`, `is_sent=0`, без delete (id, task_title, remind_at).
pub fn due_reminders(
    conn: &Connection,
    user_id: &str,
    now: i64,
) -> Result<Vec<(String, String, i64)>, rusqlite::Error> {
    let mut stmt = conn.prepare(
        "SELECT r.id, t.title, r.remind_at FROM \"Reminder\" r JOIN \"Task\" t ON t.id = r.task_id
         WHERE r.user_id=?1 AND r.remind_at <= ?2 AND r.is_sent = 0 AND r.deleted_at IS NULL AND t.deleted_at IS NULL
         ORDER BY r.remind_at ASC LIMIT 20",
    )?;
    let rows = stmt.query_map(params![user_id, now], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, String>(1)?,
            r.get::<_, i64>(2)?,
        ))
    })?;
    let mut out = Vec::new();
    for row in rows {
        out.push(row?);
    }
    Ok(out)
}

/// Отметить напоминание отправленным (is_sent=1) после toast/уведомления.
pub fn mark_reminder_sent(conn: &Connection, reminder_id: &str) -> Result<(), rusqlite::Error> {
    conn.execute(
        "UPDATE \"Reminder\" SET is_sent=1, updated_at=?1 WHERE id=?2",
        params![now_ms(), reminder_id],
    )?;
    Ok(())
}

// ---------------------------------------------------------------------------
// 8. Хелперы
// ---------------------------------------------------------------------------

fn current_entity_version(
    tx: &Transaction,
    entity: EntityKind,
    entity_id: &str,
) -> Result<Option<i64>, rusqlite::Error> {
    let table = entity_table(entity);
    let v: Option<i64> = tx
        .query_row(
            &format!("SELECT version FROM \"{table}\" WHERE id=?1"),
            [entity_id],
            |r| r.get(0),
        )
        .ok();
    Ok(v)
}

fn entity_table(entity: EntityKind) -> &'static str {
    match entity {
        EntityKind::Task => "Task",
        EntityKind::Subtask => "Subtask",
        EntityKind::Project => "Project",
        EntityKind::Tag => "Tag",
        EntityKind::Reminder => "Reminder",
        EntityKind::Attachment => "Attachment",
        EntityKind::FocusTask => "FocusTask",
    }
}

/// Применяет одно изменение (upsert/delete). Полный маппинг колонок (этап 2):
/// payload — json_object строки; upsert = INSERT … ON CONFLICT(id) DO UPDATE SET только
/// колонки из payload → отсутствующие сохраняются (не затираются NULL).
fn apply_entity_change(
    tx: &Transaction,
    change: &SyncChange,
    _user_id: &str,
) -> Result<(), ApplyError> {
    let table = entity_table(change.entity);
    match change.action {
        Action::Upsert => {
            let id = change.entity_id.to_string();
            // Телефон (kotlinx) шлёт payload как JSON-строку, Rust-эталон — как объект.
            // Принимаем оба: строку распарсим, чтобы replies при push оставались строкой.
            let payload: serde_json::Value = match &change.payload {
                serde_json::Value::String(s) => serde_json::from_str(s).unwrap_or(serde_json::Value::Null),
                other => other.clone(),
            };
            let obj = payload.as_object().ok_or(ApplyError::BadPayload)?;
            if obj.is_empty() {
                return Ok(());
            }
            let mut cols: Vec<&str> = obj.keys().map(|k| k.as_str()).collect();
            let mut values: Vec<rusqlite::types::Value> = Vec::with_capacity(cols.len() + 1);
            let mut id_idx: Option<usize> = None;
            for (i, c) in cols.iter().enumerate() {
                values.push(json_to_sqlite(
                    obj.get(*c).unwrap_or(&serde_json::Value::Null),
                ));
                if *c == "id" {
                    id_idx = Some(i);
                }
            }
            match id_idx {
                Some(i) => values[i] = rusqlite::types::Value::Text(id.clone()),
                None => {
                    cols.insert(0, "id");
                    values.insert(0, rusqlite::types::Value::Text(id.clone()));
                }
            }
            let placeholders: Vec<String> = (1..=cols.len()).map(|i| format!("?{i}")).collect();
            let quoted: Vec<String> = cols.iter().map(|c| format!("\"{c}\"")).collect();
            let set_clause: Vec<String> = cols
                .iter()
                .filter(|c| **c != "id")
                .map(|c| format!("\"{}\"=excluded.\"{}\"", c, c))
                .collect();
            let sql = if set_clause.is_empty() {
                format!(
                    "INSERT INTO \"{table}\" ({}) VALUES ({}) ON CONFLICT(id) DO NOTHING",
                    quoted.join(", "),
                    placeholders.join(", ")
                )
            } else {
                format!(
                    "INSERT INTO \"{table}\" ({}) VALUES ({}) ON CONFLICT(id) DO UPDATE SET {}",
                    quoted.join(", "),
                    placeholders.join(", "),
                    set_clause.join(", ")
                )
            };
            tx.execute(&sql, rusqlite::params_from_iter(values))?;
            Ok(())
        }
        Action::Delete => {
            let now = now_ms();
            tx.execute(
                &format!("UPDATE \"{table}\" SET deleted_at=?1, updated_at=?1 WHERE id=?2"),
                params![now, change.entity_id.to_string()],
            )?;
            Ok(())
        }
    }
}

fn json_to_sqlite(v: &serde_json::Value) -> rusqlite::types::Value {
    match v {
        serde_json::Value::Null => rusqlite::types::Value::Null,
        serde_json::Value::Bool(b) => rusqlite::types::Value::Integer(if *b { 1 } else { 0 }),
        serde_json::Value::Number(n) => {
            if let Some(i) = n.as_i64() {
                rusqlite::types::Value::Integer(i)
            } else if let Some(f) = n.as_f64() {
                rusqlite::types::Value::Real(f)
            } else {
                rusqlite::types::Value::Null
            }
        }
        serde_json::Value::String(s) => rusqlite::types::Value::Text(s.clone()),
        serde_json::Value::Array(_) | serde_json::Value::Object(_) => {
            rusqlite::types::Value::Text(v.to_string())
        }
    }
}

#[derive(Debug, thiserror::Error)]
pub enum ApplyError {
    #[error("rusqlite: {0}")]
    Sql(#[from] rusqlite::Error),
    #[error("bad payload")]
    BadPayload,
}

// ---------------------------------------------------------------------------
// Тесты (чистый core, на хосте без эмулятора)
// ---------------------------------------------------------------------------
#[cfg(test)]
mod tests {
    use super::*;
    use crate::migrate::open_inmem;
    use crate::migrate::{migrate as mg, open_db as dbop};
    use rusqlite::params;
    use serde_json::json;

    fn guest_conn() -> Connection {
        open_inmem().unwrap()
    }

    fn seed_task(conn: &Connection, id: Uuid, version: i64, title: &str) {
        let ts = now_ms();
        conn.execute("INSERT INTO \"Task\" (id, user_id, title, status, priority, created_at, updated_at, version) VALUES (?1,?2,?3,?4,?5,?6,?7,?8)",
            params![id.to_string(), "guest", title, "todo", "medium", ts, ts, version]).unwrap();
    }

    #[test]
    fn enqueue_and_push_is_one_transaction() {
        let mut conn = guest_conn();
        let user = "guest";
        let task_id = Uuid::new_v4();
        let tx = conn.transaction().unwrap();
        seed_task(&tx, task_id, 1, "t1");
        enqueue_entity_change(
            &tx,
            user,
            EntityKind::Task,
            task_id,
            Action::Upsert,
            1,
            SyncDirection::ToPhone,
        )
        .unwrap();
        tx.commit().unwrap();
        let n: i64 = conn
            .query_row("SELECT count(*) FROM \"SyncQueue\"", [], |r| r.get(0))
            .unwrap();
        assert_eq!(n, 1);
    }

    #[test]
    fn duplicate_client_uuid_is_ignored() {
        let mut conn = guest_conn();
        let user = "guest";
        let task_id = Uuid::new_v4();
        let cu = Uuid::new_v4();
        let payload = json!({"id": task_id.to_string(), "user_id": user, "title": "t1", "status": "todo", "priority": "medium", "created_at": now_ms(), "updated_at": now_ms(), "version": 1});
        let req = SyncRequest {
            changes: vec![SyncChange {
                entity: EntityKind::Task,
                entity_id: task_id,
                action: Action::Upsert,
                version: 1,
                payload: payload.clone(),
                client_uuid: cu,
                ts: now_ms(),
            }],
            client_ts: 0,
        };
        let _ = apply_push(&mut conn, &req, user).unwrap();
        let req2 = SyncRequest {
            changes: vec![SyncChange {
                entity: EntityKind::Task,
                entity_id: task_id,
                action: Action::Upsert,
                version: 1,
                payload,
                client_uuid: cu,
                ts: now_ms(),
            }],
            client_ts: 0,
        };
        let resp = apply_push(&mut conn, &req2, user).unwrap();
        assert!(resp.acknowledged.contains(&cu));
        let n: i64 = conn
            .query_row("SELECT count(*) FROM \"Task\"", [], |r| r.get(0))
            .unwrap();
        assert_eq!(n, 1);
    }

    #[test]
    fn conflict_phone_version_wins() {
        let mut conn = guest_conn();
        let user = "guest";
        let task_id = Uuid::new_v4();
        seed_task(&conn, task_id, 5, "phone_title");
        let payload = json!({"id": task_id.to_string(), "user_id": user, "title": "pc_title", "status": "todo", "priority": "medium", "created_at": now_ms(), "updated_at": now_ms(), "version": 3});
        let req = SyncRequest {
            changes: vec![SyncChange {
                entity: EntityKind::Task,
                entity_id: task_id,
                action: Action::Upsert,
                version: 3,
                payload,
                client_uuid: Uuid::new_v4(),
                ts: now_ms(),
            }],
            client_ts: 0,
        };
        let resp = apply_push(&mut conn, &req, user).unwrap();
        assert!(!resp.acknowledged.is_empty());
        let title: String = conn
            .query_row(
                "SELECT title FROM \"Task\" WHERE id=?1",
                [task_id.to_string()],
                |r| r.get(0),
            )
            .unwrap();
        assert_eq!(title, "phone_title");
        let audit: i64 = conn
            .query_row(
                "SELECT count(*) FROM \"AuditLog\" WHERE action='conflict'",
                [],
                |r| r.get(0),
            )
            .unwrap();
        assert_eq!(audit, 1);
    }

    #[test]
    fn pull_returns_changes_after_ts() {
        let conn = guest_conn();
        let user = "guest";
        let task_id = Uuid::new_v4();
        let before = now_ms();
        let inserted_at = before + 1000;
        conn.execute("INSERT INTO \"Task\" (id, user_id, title, status, priority, created_at, updated_at, version) VALUES (?1,?2,?3,?4,?5,?6,?7,?8)",
            params![task_id.to_string(), user, "t1", "todo", "medium", inserted_at, inserted_at, 1i64]).unwrap();
        let changes = pull_changes(&conn, user, before).unwrap();
        assert!(!changes.is_empty());
        assert_eq!(
            changes[0].payload.get("title").and_then(|v| v.as_str()),
            Some("t1")
        );
        let none = pull_changes(&conn, user, inserted_at + 1000).unwrap();
        assert!(none.is_empty());
    }

    #[test]
    fn verify_counts_match() {
        let conn = guest_conn();
        let v = verify_integrity(&conn, "guest").unwrap();
        assert_eq!(v.tables["Task"].count, 0);
    }

    #[test]
    fn sync_queue_wal_survives_reopen() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("phone.db");
        let user = "guest";
        let task_id = Uuid::new_v4();
        let version = 1i64;
        {
            let mut conn = dbop(&path).unwrap();
            mg(&conn).unwrap();
            let tx = conn.transaction().unwrap();
            seed_task(&tx, task_id, version, "wal-t1");
            enqueue_entity_change(
                &tx,
                user,
                EntityKind::Task,
                task_id,
                Action::Upsert,
                version,
                SyncDirection::ToPhone,
            )
            .unwrap();
            tx.commit().unwrap();
        }
        let mut reopened = dbop(&path).unwrap();
        mg(&reopened).unwrap();
        let pending = pull_outbox(&reopened, user).unwrap();
        assert_eq!(pending.len(), 1, "outbox пережил повторное открытие (WAL)");
        assert_eq!(pending[0].entity, EntityKind::Task);
        assert_eq!(pending[0].entity_id, task_id);
        assert_eq!(
            pending[0].payload.get("title").and_then(|v| v.as_str()),
            Some("wal-t1")
        );
    }

    #[test]
    fn reminder_due_and_mark_sent() {
        let mut conn = open_inmem().unwrap();
        let user = "guest";
        let task_id = Uuid::new_v4();
        let reminder_id = Uuid::new_v4();
        let ts = now_ms();
        conn.execute("INSERT INTO \"Task\" (id, user_id, title, status, priority, created_at, updated_at, version) VALUES (?1,?2,?3,?4,?5,?6,?7,?8)",
            params![task_id.to_string(), user, "otchet", "todo", "medium", ts, ts, 1i64]).unwrap();
        conn.execute("INSERT INTO \"Reminder\" (id, task_id, user_id, remind_at, channel, is_sent, created_at, updated_at, version) VALUES (?1,?2,?3,?4,'local',0,?5,?5,1)",
            params![reminder_id.to_string(), task_id.to_string(), user, ts - 10000, ts]).unwrap();
        let due = due_reminders(&conn, user, ts).unwrap();
        assert_eq!(due.len(), 1);
        assert_eq!(due[0].0, reminder_id.to_string());
        mark_reminder_sent(&conn, &reminder_id.to_string()).unwrap();
        assert_eq!(due_reminders(&conn, user, ts).unwrap().len(), 0);
    }
}
