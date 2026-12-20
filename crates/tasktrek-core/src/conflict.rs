//! Разрешение конфликтов по `version`.
//!
//! Телефон — единственный, кто увеличивает `version`. ПК присылает свой `version`
//! в push; если он меньше телефонного — входящая правка проиграла.
//! Проигравшая запись пишется в `AuditLog` (не теряется, урок AZS).

use rusqlite::{params, Transaction};
use uuid::Uuid;

use crate::model::{now_ms, EntityKind};

/// Проверка конфликта внутри транзакции телефона.
/// Возвращает `true`, если входящее изменение должно быть применено
/// (нет текущей версии, или входящий version >= текущего).
pub fn incoming_wins(
    tx: &Transaction,
    entity: EntityKind,
    entity_id: &Uuid,
    incoming_version: i64,
) -> Result<bool, rusqlite::Error> {
    let table = match entity {
        EntityKind::Task => "Task",
        EntityKind::Subtask => "Subtask",
        EntityKind::Project => "Project",
        EntityKind::Tag => "Tag",
        EntityKind::Reminder => "Reminder",
        EntityKind::Attachment => "Attachment",
        EntityKind::FocusTask => "FocusTask",
    };
    let current: Option<i64> = tx
        .query_row(
            &format!("SELECT version FROM \"{}\" WHERE id=?1", table),
            [entity_id.to_string()],
            |r| r.get(0),
        )
        .ok();
    match current {
        Some(cv) => Ok(incoming_version >= cv),
        None => Ok(true), // новой сущности — нет конфликта
    }
}

/// Записать проигравшую правку в AuditLog (не теряем).
pub fn log_conflict(
    tx: &Transaction,
    user_id: &str,
    entity: EntityKind,
    entity_id: &Uuid,
    payload_json: &str,
) -> Result<(), rusqlite::Error> {
    tx.execute(
        "INSERT INTO \"AuditLog\" (user_id, action, entity, entity_id, payload_json, ts) VALUES (?1,'conflict',?2,?3,?4,?5)",
        params![user_id, entity.as_str(), entity_id.to_string(), payload_json, now_ms()],
    )?;
    Ok(())
}
