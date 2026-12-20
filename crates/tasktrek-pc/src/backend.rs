//! tasktrek-pc backend: кэш rusqlite + sync_queue + reqwest push/pull/verify (без UI). v0.2.0.
#![allow(dead_code)]

use std::path::PathBuf;
use rusqlite::{params, Connection};
use tasktrek_core::migrate::{migrate, open_db};
use tasktrek_core::model::{now_ms, Action, EntityKind, SyncDirection};
use tasktrek_core::sync::{apply_pull, enqueue_entity_change, enqueue_local_change, mark_outbox_acknowledged, pull_outbox};
use uuid::Uuid;

#[derive(Clone, Debug)]
pub struct TaskRow { pub id: String, pub title: String, pub project: String, pub due: i64, pub priority: String, pub done: bool, pub overdue: bool }

pub fn open(path: &PathBuf) -> Connection {
    let mut db = open_db(path).unwrap_or_else(|_| Connection::open_in_memory().unwrap());
    let _ = migrate(&db);
    seed_demo(&mut db);
    db
}

/// Демо-данные только в локальный кэш (без sync_queue), чтобы интерфейс было видно сразу.
fn seed_demo(db: &mut Connection) {
    let n: i64 = db.query_row("SELECT count(*) FROM \"Task\" WHERE deleted_at IS NULL AND trim(title) <> ''", [], |r| r.get(0)).unwrap_or(0);
    if n > 0 { return; }
    let ts = now_ms();
    let day = 86_400_000i64;
    let tx = db.transaction().unwrap();
    for (i, (id, name)) in [
        ("11111111-1111-1111-1111-111111111111", "Личное"),
        ("22222222-2222-2222-2222-222222222222", "Работа"),
        ("33333333-3333-3333-3333-333333333333", "Дом"),
    ].iter().enumerate() {
        let _ = tx.execute("INSERT OR IGNORE INTO \"Project\" (id,user_id,name,color,icon,\"order\",created_at,updated_at,version) VALUES (?1,'guest',?2,?3,'folder',?4,?5,?5,1)",
            params![id, name, ["#F5A623","#4C9AFF","#A98BFF"][i], i as i64, ts]);
    }
    for (id, title, project, prio, due, status) in [
        ("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1", "Организовать еженедельную встречу", "22222222-2222-2222-2222-222222222222", "high", ts + day, "todo"),
        ("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2", "Подготовить презентацию", "22222222-2222-2222-2222-222222222222", "medium", ts + 3 * day, "todo"),
        ("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa3", "Отправить коммерческое предложение", "22222222-2222-2222-2222-222222222222", "high", ts - day, "todo"),
        ("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa4", "Купить продукты", "11111111-1111-1111-1111-111111111111", "low", ts + 2 * day, "todo"),
        ("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa5", "Оплатить счета", "33333333-3333-3333-3333-333333333333", "medium", ts + 4 * day, "done"),
    ] {
        let _ = tx.execute("INSERT OR IGNORE INTO \"Task\" (id,user_id,title,status,priority,project_id,due_date,created_at,updated_at,version) VALUES (?1,'guest',?2,?3,?4,?5,?6,?7,?7,1)",
            params![id, title, status, prio, project, due, ts]);
    }
    let _ = tx.commit();
}

pub fn load_tasks(db: &Connection) -> Vec<TaskRow> {
    let mut st = match db.prepare("SELECT t.id, t.title, (SELECT p.name FROM \"Project\" p WHERE p.id=t.project_id), t.due_date, t.priority, t.status FROM \"Task\" t WHERE t.user_id='guest' AND t.deleted_at IS NULL AND trim(t.title) <> '' ORDER BY t.priority DESC, t.due_date ASC") { Ok(s) => s, Err(_) => return vec![] };
    let rows: Vec<(String,String,Option<String>,Option<i64>,String,String)> = st.query_map([], |r| Ok((r.get(0)?,r.get(1)?,r.get(2)?,r.get(3)?,r.get(4)?,r.get(5)?))).ok().map(|rr| rr.filter_map(Result::ok).collect()).unwrap_or_default();
    let now = now_ms();
    rows.into_iter().map(|(id,title,project,due,priority,status)| TaskRow { id, title, project: project.unwrap_or_default(), due: due.unwrap_or(0), priority, done: status=="done", overdue: due.map(|d| d>0 && d<now && status!="done").unwrap_or(false) }).collect()
}

pub fn load_projects(db: &Connection) -> Vec<(String,String,i64)> {
    let mut st = match db.prepare("SELECT id, name, (SELECT count(*) FROM \"Task\" t WHERE t.project_id=\"Project\".id AND t.deleted_at IS NULL) FROM \"Project\" WHERE user_id='guest' AND deleted_at IS NULL ORDER BY \"order\"") { Ok(s)=>s, Err(_)=>return vec![] };
    st.query_map([], |r| Ok((r.get::<_,String>(0)?,r.get::<_,String>(1)?,r.get::<_,i64>(2)?))).ok().map(|rr| rr.filter_map(Result::ok).collect()).unwrap_or_default()
}

pub fn pending(db: &Connection) -> i64 { db.query_row("SELECT count(*) FROM \"SyncQueue\" WHERE user_id='guest' AND direction='to_phone' AND status='pending'", [], |r| r.get(0)).unwrap_or(0) }

pub fn add_task(db: &mut Connection, title: &str, priority: &str, due: i64) {
    add_task_in(db, title, priority, due, None);
}

pub fn add_task_in(db: &mut Connection, title: &str, priority: &str, due: i64, project_id: Option<&str>) {
    let prio = if matches!(priority, "low" | "medium" | "high" | "critical") { priority } else { "medium" };
    let id=Uuid::new_v4(); let ts=now_ms(); let tx=db.transaction().unwrap();
    tx.execute("INSERT INTO \"Task\" (id,user_id,title,status,priority,project_id,due_date,created_at,updated_at,version) VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?8,1)",
        params![id.to_string(),"guest",title,"todo",prio,project_id,if due>0 {Some(due)} else {None},ts]).unwrap();
    enqueue_entity_change(&tx,"guest",EntityKind::Task,id,Action::Upsert,1,SyncDirection::ToPhone).unwrap(); tx.commit().unwrap();
}

pub fn delete_task(db: &mut Connection, id: &str) {
    let ts=now_ms(); let tx=db.transaction().unwrap();
    tx.execute("UPDATE \"Task\" SET deleted_at=?1, updated_at=?2 WHERE id=?3", params![ts,ts,id]).unwrap();
    enqueue_local_change(&tx,"guest",EntityKind::Task,Uuid::parse_str(id).unwrap_or(Uuid::nil()),Action::Delete,1,"{}",SyncDirection::ToPhone).unwrap(); tx.commit().unwrap();
}

pub fn add_project(db: &mut Connection, name: &str) {
    let id=Uuid::new_v4(); let ts=now_ms(); let tx=db.transaction().unwrap();
    tx.execute("INSERT INTO \"Project\" (id,user_id,name,color,icon,\"order\",created_at,updated_at,version) VALUES (?1,?2,?3,?4,?5,0,?6,?6,1)",
        params![id.to_string(),"guest",name,"#00BFA5","folder",ts]).unwrap();
    enqueue_entity_change(&tx,"guest",EntityKind::Project,id,Action::Upsert,1,SyncDirection::ToPhone).unwrap(); tx.commit().unwrap();
}

pub fn toggle_task(db: &mut Connection, id: &str) {
    let ts=now_ms(); let tx=db.transaction().unwrap();
    let cur: String = tx.query_row("SELECT status FROM \"Task\" WHERE id=?1", params![id], |r| r.get(0)).unwrap_or_else(|_| "todo".into());
    let next = if cur == "done" { "todo" } else { "done" };
    let ver: i64 = tx.query_row("SELECT version FROM \"Task\" WHERE id=?1", params![id], |r| r.get(0)).unwrap_or(1);
    tx.execute("UPDATE \"Task\" SET status=?1, updated_at=?2, version=version+1 WHERE id=?3", params![next,ts,id]).unwrap();
    let uid = Uuid::parse_str(id).unwrap_or(Uuid::nil());
    enqueue_entity_change(&tx,"guest",EntityKind::Task,uid,Action::Upsert,ver+1,SyncDirection::ToPhone).unwrap(); tx.commit().unwrap();
}

#[derive(Clone, Debug)]
pub struct AttachmentRow { pub id: String, pub task_id: String, pub name: String, pub kind: String, pub path: String }

pub fn load_attachments(db: &Connection) -> Vec<AttachmentRow> {
    let mut st = match db.prepare("SELECT id, task_id, name, kind, path FROM \"Attachment\" WHERE user_id='guest' AND deleted_at IS NULL ORDER BY created_at DESC") { Ok(s) => s, Err(_) => return vec![] };
    st.query_map([], |r| Ok((r.get::<_,String>(0)?, r.get::<_,String>(1)?, r.get::<_,String>(2)?, r.get::<_,String>(3)?, r.get::<_,String>(4)?)))
        .ok().map(|rr| rr.filter_map(Result::ok)
            .map(|(id,task_id,name,kind,path)| AttachmentRow{id,task_id,name,kind,path}).collect()).unwrap_or_default()
}

pub fn add_attachment(db: &mut Connection, task_id: &str, name: &str, path: &str, kind: &str) {
    let id=Uuid::new_v4(); let ts=now_ms();
    let tx=db.transaction().unwrap();
    tx.execute("INSERT INTO \"Attachment\" (id,task_id,user_id,kind,name,path,created_at,updated_at,version) VALUES (?1,?2,'guest',?3,?4,?5,?6,?6,1)",
        params![id.to_string(),task_id,kind,name,path,ts]).unwrap();
    let payload = serde_json::json!({"id":id.to_string(),"task_id":task_id,"user_id":"guest","kind":kind,"name":name,"path":path,"created_at":ts,"version":1}).to_string();
    enqueue_local_change(&tx,"guest",EntityKind::Attachment,id,Action::Upsert,1,&payload,SyncDirection::ToPhone).unwrap();
    tx.commit().unwrap();
}

pub async fn sync_once(db_path: &PathBuf, url: &str, token: &str) -> Result<usize,String> {
    let mut db=open(db_path);
    let last: i64 = db.query_row("SELECT value FROM \"Meta\" WHERE key='last_sync_ts'", [], |r| r.get::<_,String>(0)).unwrap_or("0".into()).parse().unwrap_or(0);
    let pending=pull_outbox(&db,"guest").map_err(|e| e.to_string())?;
    let client=reqwest::Client::new();
    let pull=client.get(format!("{}/api/sync/pull?since={}",url,last)).header("x-device-token",token).send().await.map_err(|e| e.to_string())?;
    if !pull.status().is_success() { return Err(format!("pull {}",pull.status())); }
    let body: tasktrek_core::model::SyncResponse=pull.json().await.map_err(|e| e.to_string())?;
    let n=body.changes.len(); apply_pull(&mut db,&body.changes,"guest").map_err(|e| e.to_string())?;
    if !pending.is_empty() {
        let req=tasktrek_core::model::SyncRequest{ changes: pending.clone(), client_ts: now_ms() };
        let resp=client.post(format!("{}/api/sync/push",url)).header("x-device-token",token).json(&req).send().await.map_err(|e| e.to_string())?;
        if !resp.status().is_success() { return Err(format!("push {}",resp.status())); }
        let ack: tasktrek_core::model::SyncResponse=resp.json().await.map_err(|e| e.to_string())?;
        let tx=db.transaction().map_err(|e| e.to_string())?; mark_outbox_acknowledged(&tx,&ack.acknowledged).map_err(|e| e.to_string())?; tx.commit().map_err(|e| e.to_string())?;
        return Ok(n+ack.changes.len());
    }
    Ok(n)
}
