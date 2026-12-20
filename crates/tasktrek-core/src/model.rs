//! serde-типы протокола синхронизации (один код на телефоне и ПК).
//!
//! Телефон (`axum`) сериализует их в тело ответа; ПК (`reqwest`) десериализует
//! из тела ответа. Один и тот же `SyncChange` / `SyncRequest` / `SyncResponse`
//! с обеих сторон — расхождения невозможны по построению.

use chrono::Utc;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

/// Kind сущности в `SyncQueue` и в `payload`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum EntityKind {
    Task,
    Subtask,
    Project,
    Tag,
    Reminder,
    Attachment,
    FocusTask,
}

impl EntityKind {
    pub fn as_str(&self) -> &'static str {
        match self {
            EntityKind::Task => "task",
            EntityKind::Subtask => "subtask",
            EntityKind::Project => "project",
            EntityKind::Tag => "tag",
            EntityKind::Reminder => "reminder",
            EntityKind::Attachment => "attachment",
            EntityKind::FocusTask => "focus_task",
        }
    }
}

/// Действие в изменении.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum Action {
    Upsert,
    Delete,
}

impl Action {
    pub fn as_str(&self) -> &'static str {
        match self {
            Action::Upsert => "upsert",
            Action::Delete => "delete",
        }
    }
}

/// Одно изменение — единица push/pull.
/// Полное состояние сущности лежит в `payload` (JSON), применяется как upsert/delete.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SyncChange {
    pub entity: EntityKind,
    pub entity_id: Uuid,
    pub action: Action,
    pub version: i64,
    #[serde(deserialize_with = "deserialize_payload")]
    pub payload: serde_json::Value,
    pub client_uuid: Uuid,
    pub ts: i64,
}

/// kotlinx сериализует строковое поле payload как JSON-строку (`"{\"...\"}"`),
/// Rust-эталон — как объект. Принимаем оба вида, чтобы телефон и ПК понимали друг друга.
fn deserialize_payload<'de, D>(d: D) -> Result<serde_json::Value, D::Error>
where
    D: serde::Deserializer<'de>,
{
    let v = serde_json::Value::deserialize(d)?;
    match v {
        serde_json::Value::String(s) => serde_json::from_str(&s)
            .map_err(serde::de::Error::custom),
        other => Ok(other),
    }
}

/// Запрос ПК → телефон: `POST /api/sync/push`.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SyncRequest {
    pub changes: Vec<SyncChange>,
    pub client_ts: i64,
}

/// Ответ телефона: содержит и ack, и чужие изменения (pull в том же ответе).
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SyncResponse {
    pub acknowledged: Vec<Uuid>,
    pub changes: Vec<SyncChange>,
    pub server_ts: i64,
}

/// Строка таблицы SyncQueue (для внутренней работы, не для протокола).
#[derive(Debug, Clone)]
pub struct SyncQueueRow {
    pub id: i64,
    pub user_id: String,
    pub entity: EntityKind,
    pub entity_id: Uuid,
    pub client_uuid: Uuid,
    pub payload_json: String,
    pub ts: i64,
    pub retry_count: i32,
    pub next_retry_at: i64,
    pub status: SyncQueueStatus,
    pub direction: SyncDirection,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SyncQueueStatus {
    Pending,
    Sent,
    Acknowledged,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SyncDirection {
    ToPhone,
    ToCloud,
}

impl SyncQueueStatus {
    pub fn as_str(&self) -> &'static str {
        match self {
            SyncQueueStatus::Pending => "pending",
            SyncQueueStatus::Sent => "sent",
            SyncQueueStatus::Acknowledged => "acknowledged",
        }
    }
}

impl SyncDirection {
    pub fn as_str(&self) -> &'static str {
        match self {
            SyncDirection::ToPhone => "to_phone",
            SyncDirection::ToCloud => "to_cloud",
        }
    }
}

/// Результат верификации одной таблицы (ответ /api/sync/verify).
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VerifyTable {
    pub count: i64,
    pub max_ts: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VerifyResponse {
    pub tables: std::collections::BTreeMap<String, VerifyTable>,
}

/// Текущее время в unix ms.
pub fn now_ms() -> i64 {
    Utc::now().timestamp_millis()
}

/// UUID v4 для нового change.
pub fn new_client_uuid() -> Uuid {
    Uuid::new_v4()
}
