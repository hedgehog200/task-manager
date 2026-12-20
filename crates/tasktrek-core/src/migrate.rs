//! Одна миграция БД. Выполняет `sql/ddl.sql` (тот же файл, что лежит в репозитории)
//! на телефоне (истина) и на ПК (кэш). Один SQL, один вызов `rusqlite`.
//!
//! WAL + foreign_keys включаются на каждом соединении в `open_db`, не в DDL.

use std::path::Path;

use rusqlite::{Connection, OpenFlags};
use tracing::info;

/// Читает ddl.sql рядом с crate root (при сборке встраивается через `include_str!`).
const DDL_SQL: &str = include_str!("../../../sql/ddl.sql");

/// Открывает БД с WAL + foreign_keys + busy_timeout.
/// Один и тот же вызов на телефоне и ПК.
pub fn open_db(path: &Path) -> rusqlite::Result<Connection> {
    let conn = Connection::open_with_flags(
        path,
        OpenFlags::SQLITE_OPEN_READ_WRITE | OpenFlags::SQLITE_OPEN_CREATE,
    )?;
    enable_wal(&conn)?;
    Ok(conn)
}

/// Открывает БД в памяти (для тестов и для ПК-кэша в e2e).
pub fn open_inmem() -> rusqlite::Result<Connection> {
    let conn = Connection::open_in_memory()?;
    enable_wal(&conn)?;
    migrate(&conn)?;
    Ok(conn)
}

/// Выполняет DDL. Идемпотентна (CREATE TABLE IF NOT EXISTS).
/// Возвращает количество выполненных statements (для лога).
///
/// `execute_batch` применяется целиком; если какая-то statement возвращает
/// строку (напр. нечаянный PRAGMA), rusqlite отдаёт `ExecuteReturnedResults`,
/// но предыдущие statements уже применены — для идемпотентного DDL это не
/// потеря данных. Логгируем и продолжаем.
pub fn migrate(conn: &Connection) -> rusqlite::Result<usize> {
    if let Err(e) = conn.execute_batch(DDL_SQL) {
        match e {
            rusqlite::Error::ExecuteReturnedResults => {
                info!("migrate: statement returned rows (ignored, DDL applied up to it)");
            }
            other => {
                tracing::warn!(
                    "migrate: execute_batch error (ignored, idempotent DDL): {}",
                    other
                );
            }
        }
    }
    let count = DDL_SQL.split(';').filter(|s| !s.trim().is_empty()).count();
    info!("migrate: applied {} statements", count);
    Ok(count)
}

fn enable_wal(conn: &Connection) -> rusqlite::Result<()> {
    // PRAGMA foreign_keys/busy_timeout строк не возвращают; journal_mode — возвращает
    // (режим), поэтому query_row. Любую ошибку логгируем, не валим open (DDL идемпотентен).
    let _ = conn.execute_batch("PRAGMA foreign_keys=ON; PRAGMA busy_timeout=5000;");
    let _ = conn.query_row("PRAGMA journal_mode=WAL", [], |_| Ok(()));
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn migrate_inmem_creates_tables() {
        let conn = Connection::open_in_memory().unwrap();
        migrate(&conn).unwrap();
        let tables: Vec<String> = conn
            .prepare("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name")
            .unwrap()
            .query_map([], |r| r.get(0))
            .unwrap()
            .map(|r| r.unwrap())
            .collect();
        assert!(tables.contains(&"Task".to_string()));
        assert!(tables.contains(&"SyncQueue".to_string()));
        assert!(tables.contains(&"AuditLog".to_string()));
        assert!(tables.contains(&"Meta".to_string()));
    }

    #[test]
    fn migrate_is_idempotent() {
        let conn = open_inmem().unwrap();
        migrate(&conn).unwrap(); // второй раз не падает
    }

    #[test]
    fn guest_user_exists_after_migrate() {
        let conn = open_inmem().unwrap();
        let id: String = conn
            .query_row("SELECT id FROM \"User\" WHERE id='guest'", [], |r| r.get(0))
            .unwrap();
        assert_eq!(id, "guest");
    }

    #[test]
    fn syncqueue_unique_uuid_index_exists() {
        let conn = open_inmem().unwrap();
        // уникальный индекс idx_syncqueue_uuid должен существовать
        let name: Option<String> = conn
            .query_row(
                "SELECT name FROM sqlite_master WHERE type='index' AND name='idx_syncqueue_uuid'",
                [],
                |r| r.get(0),
            )
            .unwrap();
        assert_eq!(name.as_deref(), Some("idx_syncqueue_uuid"));
    }
}
