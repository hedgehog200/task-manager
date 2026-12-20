//! tasktrek-core — общий код телефона (Rust NDK) и ПК (Rust Windows).
//!
//! Содержит:
//! - `migrate` — выполнение `sql/ddl.sql` (одна DDL, одна миграция);
//! - `model` — serde-типы протокола (SyncChange, SyncRequest, SyncResponse, ...);
//! - `sync` — транзакционная работа с `SyncQueue` и алгоритм push/pull/verify;
//! - `conflict` — разрешение конфликтов по `version` (телефон — единственный инкрементатор);
//! - `fts` — FTS5-поиск.
//!
//! Ноль зависимостей на eframe/axum/reqwest — чистый `rusqlite` + serde.

pub mod conflict;
pub mod fts;
pub mod migrate;
pub mod model;
pub mod sync;

pub use migrate::migrate;
pub use rusqlite::Connection;
pub use sync::{
    apply_pull, apply_push, due_reminders, enqueue_entity_change, enqueue_local_change,
    mark_outbox_acknowledged, mark_reminder_sent, pull_changes, pull_outbox, verify_integrity,
};
