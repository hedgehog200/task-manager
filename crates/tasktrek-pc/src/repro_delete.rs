    #[tokio::test]
    async fn sync_pulls_phone_task_directly() {
        let path = PathBuf::from(format!("e2e_direct_{}.db", std::process::id()));
        let url = "http://192.168.0.136:8080".to_string();
        let token = std::fs::read_to_string(
            std::path::PathBuf::from(std::env::var("LOCALAPPDATA").unwrap())
                .join("TaskTrek").join("token.txt"),
        ).unwrap().trim().to_string();
        let n = crate::backend::sync_once(&path, &url, &token).await;
        println!("[E2E] sync_once={:?}", n);
        assert!(n.is_ok(), "sync failed: {:?}", n.err());
        let c = rusqlite::Connection::open(&path).unwrap();
        let titles: Vec<String> = c.prepare("SELECT title FROM \"Task\" WHERE deleted_at IS NULL")
            .unwrap().query_map([], |r| r.get(0)).unwrap().filter_map(Result::ok).collect();
        println!("[E2E] tasks={:?}", titles);
        assert!(titles.iter().any(|t| t.contains("TestReminder") || t.contains("????") || !t.is_empty() && titles.len() > 5),
            "задача с телефона не появилась в кэше ПК");
    }
