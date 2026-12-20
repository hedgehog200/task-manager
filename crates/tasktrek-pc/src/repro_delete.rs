#[cfg(test)]
mod repro_delete {
    use crate::backend::{add_task, delete_task, load_tasks, open, pending};
    use std::path::PathBuf;

    fn db(name: &str) -> rusqlite::Connection {
        open(&PathBuf::from(format!("repro_delete_{}_{}.db", name, std::process::id())))
    }

    #[test]
    fn delete_demo_task_does_not_panic() {
        let mut c = db("demo");
        let tasks = load_tasks(&c);
        assert!(!tasks.is_empty(), "демо-задачи не загрузились");
        let id = tasks[0].id.clone();
        delete_task(&mut c, &id);
        assert_eq!(pending(&c), 1, "изменение не попало в очередь");
        assert!(!load_tasks(&c).iter().any(|t| t.id == id), "задача не удалена");
    }

    #[test]
    fn delete_synced_task_does_not_panic() {
        let mut c = db("synced");
        add_task(&mut c, "Синхронизированная", "high", 0);
        let id = load_tasks(&c)
            .into_iter()
            .find(|t| t.title == "Синхронизированная")
            .unwrap()
            .id;
        delete_task(&mut c, &id);
        assert_eq!(pending(&c), 2);
    }

    /// Точный сценарий UI: удаление → refresh() открывает НОВОе соединение.
    #[test]
    fn task_stays_deleted_after_refresh_opens_new_connection() {
        let path = PathBuf::from(format!("repro_delete_refresh_{}.db", std::process::id()));
        let mut c = open(&path);
        let before = load_tasks(&c);
        assert!(!before.is_empty());
        let id = before[0].id.clone();
        delete_task(&mut c, &id);
        drop(c);

        let after_open = open(&path); // как refresh(app)
        let after = load_tasks(&after_open);
        assert!(
            !after.iter().any(|t| t.id == id),
            "задача вернулась после refresh: {:?}",
            after.iter().map(|t| &t.title).collect::<Vec<_>>()
        );
    }

    /// Кэш не должен попадать в Program Files (иначе in-memory fallback теряет удаления).
    #[test]
    fn default_cache_path_is_writable_location() {
        std::env::remove_var("TASKTREK_PC_CACHE_PATH");
        std::env::set_var("LOCALAPPDATA", r"C:\Users\test\AppData\Local");
        let p = crate::cache_path();
        assert!(p.is_absolute(), "путь кэша должен быть абсолютным: {p:?}");
        assert!(p.to_string_lossy().contains("TaskTrek"), "кэш должен лежать в LOCALAPPDATA\\TaskTrek: {p:?}");
    }

    /// Удаление ВСЕХ задач по одной — демо не должно воскресать при refresh.
    #[test]
    fn deleting_all_tasks_does_not_reseed_demo() {
        let path = PathBuf::from(format!("repro_delete_all_{}.db", std::process::id()));
        for _ in 0..8 {
            let mut c = open(&path); // как refresh(app) после каждого удаления
            let tasks = load_tasks(&c);
            if tasks.is_empty() { break; }
            let id = tasks[0].id.clone();
            delete_task(&mut c, &id);
        }
        let final_db = open(&path);
        assert!(
            load_tasks(&final_db).is_empty(),
            "демо-задачи воскресли после удаления всех задач"
        );
    }

    /// ПК находит сервер телефона в LAN (824).
    #[test]
    fn discover_phone_server() {
        let url = crate::discover::discover_phone(2000);
        println!("[DISCOVER] result={url:?}");
        assert!(url.is_some(), "ПК не нашёл сервер телефона в LAN");
    }
}
