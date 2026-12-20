//! FTS5-поиск. Один запрос на телефоне и ПК (одна схема TaskFTS).
//!
//! В v1 — поиск по названию/описанию задач. Триггеры поддержания индекса
//! объявлены в `sql/ddl.sql` (одинаково на обеих сторонах).

use rusqlite::{params, Connection};

/// Инициализация не требуется — триггеры в ddl.sql уже поддерживают индекс.
/// Здесь только сам поиск.

/// Полнотекстовый поиск задач пользователя. Возвращает id подходящих задач.
pub fn search_tasks(
    conn: &Connection,
    user_id: &str,
    query: &str,
) -> Result<Vec<String>, rusqlite::Error> {
    // fts5: match по префиксу слова.
    let q = query.replace('"', "").replace("'", "");
    if q.trim().is_empty() {
        return Ok(Vec::new());
    }
    let terms: Vec<&str> = q.split_whitespace().collect();
    let fts_query = if terms.iter().any(|t| t.ends_with('*')) {
        q.clone()
    } else {
        terms
            .iter()
            .map(|t| format!("{}*", t))
            .collect::<Vec<_>>()
            .join(" ")
    };

    // TaskFTS — external content fts5 над Task. rowid совпадает с rowid Task.
    // Без алиасов, чтобы не спотыкаться о «no such column».
    let sql = "SELECT \"Task\".id FROM \"Task\" WHERE \"Task\".user_id=?1 AND \"Task\".rowid IN (SELECT rowid FROM \"TaskFTS\" WHERE \"TaskFTS\" MATCH ?2) ORDER BY \"Task\".priority DESC, \"Task\".due_date ASC";
    let mut stmt = conn.prepare(sql)?;
    let rows = stmt.query_map(params![user_id, fts_query], |r| r.get(0))?;
    let mut out = Vec::new();
    for r in rows {
        out.push(r?);
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::migrate::open_inmem;

    #[test]
    fn fts_finds_title() {
        let mut conn = open_inmem().unwrap();
        conn.execute_batch(
            "INSERT INTO \"Task\" (id, user_id, title, description, status, priority, created_at, updated_at, version)
             VALUES ('t1','guest','купить молоко','свежее','todo','medium',0,0,1);
             INSERT INTO \"Task\" (id, user_id, title, description, status, priority, created_at, updated_at, version)
             VALUES ('t2','guest','задача про отчёт','...','todo','medium',0,0,1);",
        ).unwrap();
        let hits = search_tasks(&conn, "guest", "молоко").unwrap();
        assert!(hits.contains(&"t1".to_string()));
    }
}
