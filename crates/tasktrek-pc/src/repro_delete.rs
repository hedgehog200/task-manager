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
        let id = load_tasks(&c).into_iter().find(|t| t.title == "Синхронизированная").unwrap().id;
        delete_task(&mut c, &id);
        assert_eq!(pending(&c), 2);
    }

    #[test]
    fn task_stays_deleted_after_refresh_opens_new_connection() {
        let path = PathBuf::from(format!("repro_delete_refresh_{}.db", std::process::id()));
        let mut c = open(&path);
        let before = load_tasks(&c);
        assert!(!before.is_empty());
        let id = before[0].id.clone();
        delete_task(&mut c, &id);
        drop(c);
        let after_open = open(&path);
        let after = load_tasks(&after_open);
        assert!(!after.iter().any(|t| t.id == id), "задача вернулась после refresh");
    }

    #[test]
    fn default_cache_path_is_writable_location() {
        std::env::remove_var("TASKTREK_PC_CACHE_PATH");
        std::env::set_var("LOCALAPPDATA", r"C:\Users\test\AppData\Local");
        let p = crate::cache_path();
        assert!(p.is_absolute(), "путь кэша должен быть абсолютным: {p:?}");
        assert!(p.to_string_lossy().contains("TaskTrek"), "кэш в LOCALAPPDATA\\TaskTrek: {p:?}");
    }

    #[test]
    fn deleting_all_tasks_does_not_reseed_demo() {
        let path = PathBuf::from(format!("repro_delete_all_{}.db", std::process::id()));
        for _ in 0..8 {
            let mut c = open(&path);
            let tasks = load_tasks(&c);
            if tasks.is_empty() { break; }
            let id = tasks[0].id.clone();
            delete_task(&mut c, &id);
        }
        let final_db = open(&path);
        assert!(load_tasks(&final_db).is_empty(), "демо-задачи воскресли");
    }

    #[test]
    #[ignore] // требует включённого телефона в LAN
    fn discover_phone_server() {
        let url = crate::discover::discover_phone(2000);
        println!("[DISCOVER] result={url:?}");
        assert!(url.is_some(), "ПК не нашёл сервер телефона в LAN");
    }

    #[tokio::test]
    #[ignore] // требует включённого телефона в LAN
    async fn push_pc_task_to_phone() {
        let path = PathBuf::from(format!("push_e2e_{}.db", std::process::id()));
        let url = "http://192.168.0.136:8080".to_string();
        let token = std::fs::read_to_string(
            std::path::PathBuf::from(std::env::var("LOCALAPPDATA").unwrap())
                .join("TaskTrek").join("token.txt"),
        ).unwrap().trim().to_string();
        let mut c = open(&path);
        add_task(&mut c, "ЗАДАЧА_С_ПК_DIRECTION_TEST", "high", 0);
        assert_eq!(pending(&c), 1);
        drop(c);
        let n = crate::backend::sync_once(&path, &url, &token).await;
        println!("[PUSH] sync_once={:?}", n);
        assert!(n.is_ok(), "sync failed: {:?}", n.err());
        let c = open(&path);
        assert_eq!(pending(&c), 0, "outbox не очищен после ack");
    }
}
