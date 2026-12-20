//! TaskTrek сервер роли A (host/Windows, истина = in-memory core) — тот же wire-контракт,
//! что телефон-Kotlin (`server/KtorSyncServer.kt` + `PhoneTruthDb.kt`): 7 маршрутов ТЗ §6.1,
//! X-Device-Token, apply_push (idempotent client_uuid, конфликт version → AuditLog, pull в ответе),
//! pull/verify/tasks/today/projects. Синхронный std::net TCP + thread-per-connection: без лишних
//! registry-депов (tokio/axum/hyper не нужны), работает в любой Windows-сессии. v0.2.0.
#![cfg_attr(target_os = "windows", windows_subsystem = "windows")]

use std::collections::BTreeMap;
use std::collections::HashMap;
use std::fs;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpStream, UdpSocket};
use std::sync::{Arc, Mutex, OnceLock};

use tasktrek_core::model::{now_ms, SyncRequest, SyncResponse, VerifyResponse};
use uuid::Uuid;

static SESSION: OnceLock<String> = OnceLock::new();
static PORT: OnceLock<u16> = OnceLock::new();
static TOKEN: OnceLock<String> = OnceLock::new();

fn session_id() -> &'static str { SESSION.get_or_init(|| Uuid::new_v4().to_string()) }
fn port() -> u16 { *PORT.get_or_init(|| 8080) }

/// Секретный токен сопряжения: генерируется один раз и хранится в файле рядом с exe.
/// Передаётся только через QR (из КП) — никогда не отдаётся в /api/discover.
fn srv_token() -> &'static str {
    TOKEN.get_or_init(|| {
        let path = std::env::var("TASKTREK_TOKEN_FILE").unwrap_or_else(|_| {
            let base = std::env::var("LOCALAPPDATA").or_else(|_| std::env::var("APPDATA"))
                .map(std::path::PathBuf::from).unwrap_or_else(|_| std::path::PathBuf::from("."));
            base.join("TaskTrek").join("token.txt").to_string_lossy().to_string()
        });
        if let Some(parent) = std::path::Path::new(&path).parent() { let _ = fs::create_dir_all(parent); }
        if let Ok(t) = fs::read_to_string(&path) {
            let t = t.trim().to_string();
            if t.len() >= 32 { return t; }
        }
        let t = format!("{}{}", Uuid::new_v4().simple(), Uuid::new_v4().simple());
        if let Err(e) = fs::write(&path, &t) {
            tracing::warn!("не удалось сохранить токен в {path}: {e}");
        }
        t
    })
}

/// LAN-адрес ПК. UDP-connect к 8.8.8.8 не шлёт пакеты, но при VPN/эмуляторе/WSL
/// может выбрать виртуальный адаптер (10.x / 172.22.x) — телефон тогда не сможет
/// подключиться. Предпочитаем реальный 192.168.*, как и в tasktrek-pc.
fn lan_ip() -> String {
    let default = UdpSocket::bind("0.0.0.0:0")
        .ok()
        .and_then(|s| s.connect("8.8.8.8:80").ok().map(|_| s))
        .and_then(|s| s.local_addr().ok())
        .map(|a| a.ip().to_string());
    if let Some(ip) = default.as_ref().filter(|ip| ip.starts_with("192.168.")) {
        return ip.clone();
    }
    if let Ok(out) = std::process::Command::new("ipconfig").output() {
        let text = String::from_utf8_lossy(&out.stdout);
        for line in text.lines() {
            let val = line.rsplit(':').next().unwrap_or("").trim();
            if val.starts_with("192.168.") && val.parse::<std::net::Ipv4Addr>().is_ok() {
                return val.to_string();
            }
        }
    }
    default.unwrap_or_else(|| "127.0.0.1".into())
}
use tasktrek_core::{migrate::{migrate, open_inmem}, Connection};
use tasktrek_core::sync::{apply_push, pull_changes, verify_integrity};

// ---------------------------------------------------------------------------
// Мини-HTTP: одна строка, заголовки, body. Метод/путь/заголовки/тело — примитивно и честно.
// ---------------------------------------------------------------------------

struct Req { method: String, path: String, headers: HashMap<String, String>, body: Vec<u8> }

fn parse_req(mut stream: &TcpStream) -> std::io::Result<Req> {
    let mut reader = BufReader::new(stream.try_clone()?);
    let mut line = String::new();
    reader.read_line(&mut line)?;
    let parts: Vec<&str> = line.trim().splitn(3, ' ').collect();
    let method = parts.get(0).copied().unwrap_or("GET").to_string();
    let mut path = parts.get(1).copied().unwrap_or("/").to_string();
    // Допускаем absolute-form (прокси/браузер): GET http://host:port/api/... HTTP/1.1
    if let Some(idx) = path.find("://") {
        if let Some(rest) = path[idx + 3..].find('/') {
            path = path[idx + 3 + rest..].to_string();
        }
    }
    let mut headers = HashMap::new();
    loop {
        let mut h = String::new();
        if reader.read_line(&mut h)? == 0 || h.trim().is_empty() { break; }
        if let Some((k, v)) = h.split_once(':') { headers.insert(k.trim().to_lowercase(), v.trim().to_string()); }
    }
    let len = headers.get("content-length").and_then(|s| s.parse::<usize>().ok()).unwrap_or(0);
    let mut body = vec![0u8; len];
    if len > 0 { reader.read_exact(&mut body)?; }
    Ok(Req { method, path, headers, body })
}

fn respond(mut stream: &TcpStream, status: u16, json: &str) -> std::io::Result<()> {
    let reason = match status { 200 => "OK", 400 => "Bad Request", 403 => "Forbidden", 404 => "Not Found", 500 => "Internal Server Error", _ => "OK" };
    let msg = format!("HTTP/1.1 {status} {reason}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{json}", json.len());
    stream.write_all(msg.as_bytes())?;
    stream.flush()
}

fn token_ok(headers: &HashMap<String, String>) -> bool {
    let expected = srv_token();
    headers.get("x-device-token").map(|v| v == expected).unwrap_or(false)
}

fn handle(stream: TcpStream, state: &Arc<Mutex<Connection>>) {
    // слушатель неблокирующий, но cliet-сокет должен быть блокирующим, иначе read_line → WSAEWOULDBLOCK.
    let _ = stream.set_nonblocking(false);
    let req = match parse_req(&stream) {
        Ok(r) => r,
        Err(e) => {
            tracing::warn!("bad request from {:?}: {e}", stream.peer_addr().ok());
            let _ = respond(&stream, 400, r#"{"error":"bad request"}"#);
            return;
        }
    };
    let (status, json) = route(&req, state);
    let _ = respond(&stream, status, &json);
}

fn route(req: &Req, state: &Arc<Mutex<Connection>>) -> (u16, String) {
    let unauth = (403, r#"{"error":"forbidden"}"#.to_string());
    let db_err = (500, r#"{"error":"db"}"#.to_string());
    let path = req.path.as_str();
    match (req.method.as_str(), path) {
        ("GET", "/api/health") => (200, serde_json::json!({"status": "ok", "ts": now_ms(), "role": "server"}).to_string()),
        ("GET", "/api/discover") => {
            // Отвечаем тем адресом, с которого пришли: в эмуляторе хост = 10.0.2.2.
            let host = req.headers.get("host").cloned().unwrap_or_default();
            let reachable = if host.is_empty() || host.starts_with("localhost") || host.starts_with("127.") {
                format!("{}:{}", lan_ip(), port())
            } else { host };
            (200, serde_json::json!({
            "name": "tasktrek-pc",
            "session": session_id(),
            "url": format!("http://{reachable}"),
            "port": port(),
            "version": env!("CARGO_PKG_VERSION"),
            "device": "host",
            "roles": ["server", "client"],
        }).to_string()) },
        ("POST", "/api/sync/push") => {
            if !token_ok(&req.headers) { return unauth; }
            let val = match serde_json::from_slice::<SyncRequest>(&req.body) { Ok(v) => v, Err(_) => return (400, r#"{"error":"bad push body"}"#.into()) };
            let mut db = state.lock().unwrap();
            match apply_push(&mut db, &val, "guest") { Ok(v) => (200, serde_json::to_string(&v).unwrap_or_default()), Err(_) => db_err }
        }
        ("GET", p) if p.starts_with("/api/sync/pull") => {
            if !token_ok(&req.headers) { return unauth; }
            let since = p.strip_prefix("/api/sync/pull?since=").and_then(|s| s.parse::<i64>().ok()).unwrap_or(0);
            let db = state.lock().unwrap();
            let changes = pull_changes(&db, "guest", since).unwrap_or_default();
            (200, serde_json::to_string(&SyncResponse { acknowledged: vec![], changes, server_ts: now_ms() }).unwrap_or_default())
        }
        ("GET", "/api/sync/verify") => {
            if !token_ok(&req.headers) { return unauth; }
            let db = state.lock().unwrap();
            let v = verify_integrity(&db, "guest").unwrap_or_else(|_| VerifyResponse { tables: BTreeMap::new() });
            (200, serde_json::to_string(&v).unwrap_or_default())
        }
        ("GET", "/api/tasks") => {
            if !token_ok(&req.headers) { return unauth; }
            let db = state.lock().unwrap();
            let mut stmt = match db.prepare("SELECT id, title, status FROM \"Task\" WHERE user_id='guest' AND deleted_at IS NULL ORDER BY priority DESC, updated_at ASC") { Ok(s) => s, Err(_) => return db_err };
            let items: Vec<serde_json::Value> = stmt
                .query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?, r.get::<_, String>(2)?)))
                .ok()
                .map(|rows| rows.filter_map(Result::ok)
                    .map(|(id, t, st)| serde_json::json!({"id": id, "title": t, "status": st})).collect())
                .unwrap_or_default();
            (200, serde_json::json!({"items": items}).to_string())
        }
        ("GET", "/api/tasks/today") => {
            if !token_ok(&req.headers) { return unauth; }
            let db = state.lock().unwrap();
            let items: Vec<serde_json::Value> = db.prepare("SELECT id, title FROM \"Task\" WHERE user_id='guest' AND deleted_at IS NULL ORDER BY priority DESC, due_date ASC")
                .ok().map(|mut s| match s.query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?))) { Ok(rows) => rows.filter_map(Result::ok).map(|(a, b)| serde_json::json!({"id": a, "title": b})).collect::<Vec<_>>(), Err(_) => Vec::new() })
                .unwrap_or_default();
            (200, serde_json::json!({"date": now_ms(), "items": items}).to_string())
        }
        ("GET", "/api/projects") => {
            if !token_ok(&req.headers) { return unauth; }
            let db = state.lock().unwrap();
            let items: Vec<serde_json::Value> = db.prepare("SELECT id, name FROM \"Project\" WHERE user_id='guest' AND deleted_at IS NULL ORDER BY \"order\"")
                .ok().map(|mut s| match s.query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?))) { Ok(rows) => rows.filter_map(Result::ok).map(|(a, b)| serde_json::json!({"id": a, "name": b})).collect::<Vec<_>>(), Err(_) => Vec::new() })
                .unwrap_or_default();
            (200, serde_json::json!({"items": items}).to_string())
        }
        _ => (404, r#"{"error":"not found"}"#.into()),
    }
}

fn main() {
    tracing_subscriber::fmt::init();
    let mut db = open_inmem().expect("srv inmem db");
    migrate(&db).expect("srv migrate1");
    let state = Arc::new(Mutex::new(db));

    let listen = std::env::var("TASKTREK_LISTEN_ADDR").unwrap_or_else(|_| "0.0.0.0:8080".into());
    let addr: std::net::SocketAddr = listen.parse().unwrap_or_else(|_| "0.0.0.0:8080".parse().unwrap());
    let _ = PORT.set(addr.port());
    tracing::info!("srv: роль A на {addr} session={} (истина=inmem core, wire=телефон Kotlin 1:1)", session_id());

    // Если порт уже занят (сервер уже запущен) — тихо выходим, без паники/окна.
    let listener = match std::net::TcpListener::bind(addr) {
        Ok(l) => l,
        Err(e) => {
            tracing::info!("srv: порт {addr} уже занят ({e}), выходим");
            return;
        }
    };
    listener.set_nonblocking(true).ok();
    loop {
        match listener.accept() {
            Ok((stream, _peer)) => { let st = state.clone(); std::thread::spawn(move || handle(stream, &st)); }
            Err(_) => std::thread::sleep(std::time::Duration::from_millis(20)),
        }
    }
}
