//! TaskTrek ПК (Windows) — интерфейс на iced (Elm-архитектура, нативный рендер).
//! Дизайн: тёмная «премиальная» оболочка (NoteWise) + карточки/колонки как в Doneit. v0.2.0.
#![allow(dead_code)]
#![cfg_attr(target_os = "windows", windows_subsystem = "windows")]

mod backend;
mod discover;
#[cfg(test)]
mod repro_delete;

use std::path::PathBuf;
use iced::{
    application, font, time,
    widget::{
        button, column, container, progress_bar, qr_code, row, scrollable, text,
        text_input, Space,
    },
    alignment::Vertical,
    Background, Border, Color, Element, Font, Length, Shadow, Task, Theme, Vector,
};

type E<'a> = Element<'a, Message, Theme, iced::Renderer>;

const ICON: Font = Font::with_name("Font Awesome 6 Free Solid");
const ICON_R: Font = Font::with_name("Font Awesome 6 Free Regular");
const I_PLUS: char = '\u{f067}';
const I_SYNC: char = '\u{f021}';
const I_TRASH: char = '\u{f2ed}';
const I_FOLDER: char = '\u{f07b}';
const I_SEARCH: char = '\u{f002}';
const I_CALENDAR: char = '\u{f073}';
const I_QR: char = '\u{f029}';
const I_CHECK_SQ: char = '\u{f058}';
const I_CIRCLE: char = '\u{f111}';
const I_ATTACH: char = '\u{f0c6}';
const I_GRID: char = '\u{f00a}';
const I_LIST: char = '\u{f03a}';
const I_FILTER: char = '\u{f0b0}';
const I_SORT: char = '\u{f0dc}';
const I_USER: char = '\u{f007}';
const I_BRIEFCASE: char = '\u{f0b1}';
const I_HOME: char = '\u{f015}';
const I_TAG: char = '\u{f02b}';
const I_ELLIPSIS: char = '\u{f141}';

const BG: Color = Color::from_rgb8(0x0F, 0x11, 0x15);
const PANEL: Color = Color::from_rgb8(0x16, 0x19, 0x1F);
const ELEV: Color = Color::from_rgb8(0x1E, 0x22, 0x2A);
const CARD: Color = Color::from_rgb8(0x19, 0x1D, 0x23);
const BORDER: Color = Color::from_rgb8(0x2B, 0x30, 0x39);
const TEXT: Color = Color::from_rgb8(0xEC, 0xEE, 0xF2);
const DIM: Color = Color::from_rgb8(0x9A, 0xA2, 0xAF);
const MUTED: Color = Color::from_rgb8(0x6B, 0x73, 0x80);
const ACCENT: Color = Color::from_rgb8(0x2F, 0xD1, 0x8F);
const ACCENT_H: Color = Color::from_rgb8(0x3E, 0xE0, 0x9D);
const INK: Color = Color::from_rgb8(0x08, 0x16, 0x10);
const RED: Color = Color::from_rgb8(0xE8, 0x6A, 0x5A);
const AMBER: Color = Color::from_rgb8(0xE8, 0xB8, 0x4B);
const BLUE: Color = Color::from_rgb8(0x4C, 0x9A, 0xFF);
const PURPLE: Color = Color::from_rgb8(0xA9, 0x8B, 0xFF);
const ORANGE: Color = Color::from_rgb8(0xF5, 0xA6, 0x23);

fn rgba(c: Color, a: f32) -> Color { Color { a, ..c } }

fn rounded(radius: f32) -> Border { Border { color: Color::TRANSPARENT, width: 0.0, radius: radius.into() } }
fn hairline(radius: f32) -> Border { Border { color: BORDER, width: 1.0, radius: radius.into() } }

fn t(s: impl Into<String>, size: f32, color: Color) -> iced::widget::Text<'static, Theme, iced::Renderer> {
    text(s.into()).size(size).color(color)
}
fn ic(c: char, size: f32, color: Color) -> iced::widget::Text<'static, Theme, iced::Renderer> {
    text(c.to_string()).font(ICON).size(size).color(color)
}
fn ic_r(c: char, size: f32, color: Color) -> iced::widget::Text<'static, Theme, iced::Renderer> {
    text(c.to_string()).font(ICON_R).size(size).color(color)
}

fn btn_primary(_: &Theme, s: button::Status) -> button::Style {
    button::Style {
        background: Some((if s == button::Status::Hovered { ACCENT_H } else { ACCENT }).into()),
        text_color: INK,
        border: rounded(8.0),
        shadow: Shadow { color: rgba(BG, 0.35), offset: Vector::new(0.0, 2.0), blur_radius: 8.0 },
        snap: false,
    }
}
fn btn_ghost(_: &Theme, s: button::Status) -> button::Style {
    button::Style {
        background: Some((if s == button::Status::Hovered { ELEV } else { Color::TRANSPARENT }).into()),
        text_color: if s == button::Status::Hovered { TEXT } else { DIM },
        border: rounded(8.0),
        shadow: Shadow::default(),
        snap: false,
    }
}
fn btn_icon(_: &Theme, s: button::Status) -> button::Style {
    button::Style {
        background: Some((if s == button::Status::Hovered { ELEV } else { CARD }).into()),
        text_color: if s == button::Status::Hovered { TEXT } else { DIM },
        border: hairline(9.0),
        shadow: Shadow::default(),
        snap: false,
    }
}
fn btn_nav(active: bool) -> impl Fn(&Theme, button::Status) -> button::Style {
    move |_, s| button::Style {
        background: Some((if active {
            rgba(ACCENT, 0.13)
        } else if s == button::Status::Hovered {
            rgba(ELEV, 0.95)
        } else {
            Color::TRANSPARENT
        }).into()),
        text_color: if active { ACCENT } else if s == button::Status::Hovered { TEXT } else { DIM },
        border: rounded(9.0),
        shadow: Shadow::default(),
        snap: false,
    }
}
fn btn_danger(_: &Theme, s: button::Status) -> button::Style {
    button::Style {
        background: Some((if s == button::Status::Hovered { rgba(RED, 0.22) } else { rgba(RED, 0.13) }).into()),
        text_color: RED,
        border: Border { color: rgba(RED, 0.35), width: 1.0, radius: 8.0.into() },
        shadow: Shadow::default(),
        snap: false,
    }
}
fn card_style(_: &Theme) -> container::Style {
    container::Style {
        text_color: Some(TEXT),
        background: Some(CARD.into()),
        border: hairline(12.0),
        shadow: Shadow { color: rgba(Color::BLACK, 0.30), offset: Vector::new(0.0, 4.0), blur_radius: 14.0 },
        snap: false,
    }
}
fn panel_style(_: &Theme) -> container::Style {
    container::Style {
        text_color: Some(TEXT),
        background: Some(PANEL.into()),
        border: Border { color: BORDER, width: 1.0, radius: 0.0.into() },
        shadow: Shadow::default(),
        snap: false,
    }
}
fn input_style(_: &Theme, s: text_input::Status) -> text_input::Style {
    text_input::Style {
        background: Background::Color(Color::from_rgb8(0x13, 0x16, 0x1B)),
        border: if matches!(s, text_input::Status::Focused { .. }) {
            Border { color: ACCENT, width: 1.0, radius: 8.0.into() }
        } else {
            hairline(8.0)
        },
        icon: DIM,
        placeholder: MUTED,
        value: TEXT,
        selection: rgba(ACCENT, 0.35),
    }
}
fn progress_style(color: Color) -> impl Fn(&Theme) -> progress_bar::Style {
    move |_| progress_bar::Style {
        background: Background::Color(rgba(color, 0.15)),
        bar: Background::Color(color),
        border: rounded(3.0),
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
enum Screen { Today, All, Search, Projects }

#[derive(Debug, Clone)]
enum Message {
    None,
    Screen(Screen),
    NewTitle(String),
    NewPriority(String),
    CyclePriority,
    CycleProject,
    NewProjectId(Option<String>),
    Query(String),
    NewProject(String),
    ServerUrl(String),
    AddTask,
    AddProject,
    Sync,
    SyncDone(Result<usize, String>),
    AskDelete(String),
    ConfirmDelete,
    CancelDelete,
    ToggleTask(String),
    ToggleQr,
    AttachTask(String),
    AttachDone(Result<(String, String, String, String), String>),
    Tick,
}

struct App {
    cache_path: PathBuf,
    pc_url: String,
    qr_url: String,
    tasks: Vec<backend::TaskRow>,
    projects: Vec<(String, String, i64)>,
    attachments: Vec<backend::AttachmentRow>,
    new_title: String,
    new_priority: String,
    new_project_id: Option<String>,
    query: String,
    new_project: String,
    status: String,
    screen: Screen,
    delete_id: Option<String>,
    show_qr: bool,
    qr_data: Option<qr_code::Data>,
}

/// Путь к кэшу ПК. Должен быть в writable-локации: Program Files доступен только
/// на чтение, из-за чего open_db() падал бы на in-memory БД и терял изменения.
fn cache_path() -> PathBuf {
    std::env::var("TASKTREK_PC_CACHE_PATH")
        .map(PathBuf::from)
        .unwrap_or_else(|_| {
            std::env::var_os("LOCALAPPDATA")
                .map(|p| PathBuf::from(p).join("TaskTrek").join("tasktrek_pc_cache.db"))
                .unwrap_or_else(|| PathBuf::from("./tasktrek_pc_cache.db"))
        })
}

/// Токен сопряжения, общий для ПК и tasktrek-srv. Передаётся только через QR.
///
/// Важно: сервер создаёт файл лениво (при первом запросе с токеном), поэтому если
/// прочитать файл до старта сервера — токен окажется пустым и QR будет нерабочим.
/// Здесь мы читаем тот же файл, а при отсутствии — создаём его сами (та же логика,
/// что в tasktrek-srv::srv_token), чтобы сервер затем подхватил уже готовый токен.
fn srv_token() -> String {
    let path = std::env::var("TASKTREK_TOKEN_FILE").unwrap_or_else(|_| {
        let base = std::env::var("LOCALAPPDATA").or_else(|_| std::env::var("APPDATA"))
            .map(std::path::PathBuf::from).unwrap_or_else(|_| std::path::PathBuf::from("."));
        base.join("TaskTrek").join("token.txt").to_string_lossy().to_string()
    });
    let path = std::path::PathBuf::from(path);
    let path = if path.is_absolute() { path } else {
        std::env::current_exe().ok().and_then(|p| p.parent().map(|d| d.join(&path))).unwrap_or(path)
    };
    if let Some(t) = std::fs::read_to_string(&path).ok()
        .map(|s| s.trim().to_string()).filter(|s| s.len() >= 32)
    {
        return t;
    }
    if let Some(t) = std::env::var("TASKTREK_SRV_TOKEN").ok().filter(|s| s.len() >= 32) {
        return t;
    }
    let t = format!("{}{}", uuid::Uuid::new_v4().simple(), uuid::Uuid::new_v4().simple());
    if let Some(parent) = path.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    let _ = std::fs::write(&path, &t);
    t
}

/// Локальный IP в LAN. UDP-connect к 8.8.8.8 не шлёт пакеты, но на машине с VPN/
/// эмулятором/WSL он может выбрать виртуальный адаптер (10.x / 172.22.x) — тогда
/// QR окажется недоступен с телефона в обычном Wi-Fi. Поэтому предпочитаем 192.168.*.
fn lan_ip() -> Option<String> {
    let default = std::net::UdpSocket::bind("0.0.0.0:0")
        .ok()
        .and_then(|s| s.connect("8.8.8.8:80").ok().map(|_| s))
        .and_then(|s| s.local_addr().ok())
        .map(|a| a.ip().to_string());
    if let Some(ip) = default.as_ref().filter(|ip| ip.starts_with("192.168.")) {
        return Some(ip.clone());
    }
    // Windows: ищем первый адрес 192.168.* среди реальных адаптеров.
    if let Ok(out) = std::process::Command::new("ipconfig").output() {
        let text = String::from_utf8_lossy(&out.stdout);
        for line in text.lines() {
            let val = line.rsplit(':').next().unwrap_or("").trim();
            if val.starts_with("192.168.") && val.parse::<std::net::Ipv4Addr>().is_ok() {
                return Some(val.to_string());
            }
        }
    }
    default
}

fn boot() -> (App, Task<Message>) {
    let cache_path = cache_path();
    if let Some(parent) = cache_path.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    let detected_ip = lan_ip().unwrap_or_else(|| "127.0.0.1".into());
    let pc_url = std::env::var("TASKTREK_PC_URL").unwrap_or_else(|_| {
        // По умолчанию — найденный в LAN сервер телефона (name=tasktrek-phone).
        // Фолбэк на адрес ПК нужен только чтобы поле не было пустым (демо-режим).
        discover::discover_phone(1200).unwrap_or_else(|| format!("http://{detected_ip}:8080"))
    });
    // QR ведёт на хост-сервер ПК (tasktrek-srv), чтобы телефон подключился сразу после сканирования.
    let qr_url = std::env::var("TASKTREK_QR_URL")
        .unwrap_or_else(|_| format!("http://{detected_ip}:8080"));
    let qr_data = qr_code::Data::new(format!("tasktrek://sync?url={}&token={}", qr_url, srv_token())).ok();
    let db = backend::open(&cache_path);
    let app = App {
        tasks: backend::load_tasks(&db),
        projects: backend::load_projects(&db),
        attachments: backend::load_attachments(&db),
        cache_path,
        pc_url,
        qr_url,
        new_title: String::new(),
        new_priority: "medium".into(),
        new_project_id: None,
        query: String::new(),
        new_project: String::new(),
        status: "Готов к синхронизации".into(),
        screen: Screen::Today,
        delete_id: None,
        show_qr: false,
        qr_data,
    };
    let fonts = Task::batch([
        font::load(include_bytes!("../assets/fa-solid-900.ttf").as_slice()).map(|_| Message::None),
        font::load(include_bytes!("../assets/fa-regular-400.ttf").as_slice()).map(|_| Message::None),
    ]);
    (app, fonts)
}

fn refresh(app: &mut App) {
    let mut db = backend::open(&app.cache_path);
    app.tasks = backend::load_tasks(&db);
    app.projects = backend::load_projects(&db);
    app.attachments = backend::load_attachments(&db);
}

fn update(app: &mut App, msg: Message) -> Task<Message> {
    match msg {
        Message::None | Message::Tick => {}
        Message::Screen(s) => app.screen = s,
        Message::NewTitle(v) => app.new_title = v,
        Message::NewPriority(v) => app.new_priority = v,
        Message::CyclePriority => {
            app.new_priority = match app.new_priority.as_str() {
                "low" => "medium".into(),
                "medium" => "high".into(),
                "high" => "critical".into(),
                _ => "low".into(),
            };
        }
        Message::CycleProject => {
            let ids: Vec<Option<String>> = std::iter::once(None)
                .chain(app.projects.iter().map(|(id, _, _)| Some(id.clone())))
                .collect();
            let cur = ids.iter().position(|p| p == &app.new_project_id).unwrap_or(0);
            app.new_project_id = ids[(cur + 1) % ids.len()].clone();
        }
        Message::NewProjectId(v) => app.new_project_id = v,
        Message::Query(v) => app.query = v,
        Message::NewProject(v) => app.new_project = v,
        Message::ServerUrl(v) => app.pc_url = v,
        Message::AddTask => {
            let title = app.new_title.trim().to_string();
            if !title.is_empty() {
                let mut db = backend::open(&app.cache_path);
                let prio = app.new_priority.clone();
                let pid = app.new_project_id.clone();
                backend::add_task_in(&mut db, &title, &prio, 0, pid.as_deref());
                app.new_title.clear();
                refresh(app);
                app.status = format!("В очереди: {} · задача добавлена", backend::pending(&db));
            }
        }
        Message::AddProject => {
            let name = app.new_project.trim().to_string();
            if !name.is_empty() {
                let mut db = backend::open(&app.cache_path);
                backend::add_project(&mut db, &name);
                app.new_project.clear();
                refresh(app);
                app.status = format!("Проект «{name}» добавлен");
            }
        }
        Message::Sync => {
            let path = app.cache_path.clone();
            let url = app.pc_url.clone();
            app.status = "Синхронизация…".into();
            let token = srv_token();
            return Task::perform(async move { backend::sync_once(&path, &url, &token).await }, Message::SyncDone);
        }
        Message::SyncDone(res) => {
            app.status = match res {
                Ok(n) => format!("Синхронизировано — {n} изменений"),
                Err(e) => format!("Офлайн — изменения копятся ({e})"),
            };
            refresh(app);
        }
        Message::AskDelete(id) => app.delete_id = Some(id),
        Message::CancelDelete => app.delete_id = None,
        Message::ConfirmDelete => {
            if let Some(id) = app.delete_id.take() {
                let mut db = backend::open(&app.cache_path);
                backend::delete_task(&mut db, &id);
                refresh(app);
                app.status = "Задача удалена — изменение уйдёт при синхронизации".into();
            }
        }
        Message::ToggleTask(id) => {
            let mut db = backend::open(&app.cache_path);
            backend::toggle_task(&mut db, &id);
            refresh(app);
        }
        Message::ToggleQr => app.show_qr = !app.show_qr,
        Message::AttachTask(id) => {
            return Task::perform(async move {
                let picked = rfd::AsyncFileDialog::new().pick_file().await.ok_or("файл не выбран")?;
                let path = picked.path().to_string_lossy().to_string();
                let name = picked.file_name();
                Ok::<_, String>((id, name, path, "file".to_string()))
            }, Message::AttachDone);
        }
        Message::AttachDone(Ok((id,name,path,kind))) => {
            let mut db = backend::open(&app.cache_path);
            backend::add_attachment(&mut db, &id, &name, &path, &kind);
            refresh(app);
            app.status = format!("Файл «{name}» закреплён");
        }
        Message::AttachDone(Err(e)) => app.status = format!("Ошибка выбора файла: {e}"),
    }
    Task::none()
}

fn folder_badge(color: Color, glyph: char) -> E<'static> {
    container(ic(glyph, 10.0, Color::WHITE))
        .width(22.0)
        .height(22.0)
        .center_x(22.0)
        .center_y(22.0)
        .style(move |_| container::Style {
            background: Some(color.into()),
            border: rounded(6.0),
            ..Default::default()
        })
        .into()
}

fn section_label(label: &str, show_plus: bool) -> E<'static> {
    let mut r = row![
        t(label, 9.0, MUTED),
        Space::new().width(Length::Fill),
    ]
    .spacing(6)
    .align_y(Vertical::Center);
    if show_plus {
        r = r.push(button(ic(I_PLUS, 9.0, MUTED)).on_press(Message::Screen(Screen::Projects)).padding(2).style(btn_ghost));
    }
    container(r)
        .padding(iced::Padding { top: 12.0, right: 12.0, bottom: 4.0, left: 12.0 })
        .into()
}

fn nav_button(label: &str, glyph: char, active: bool, msg: Message) -> E<'static> {
    button(
        row![ic(glyph, 12.0, if active { ACCENT } else { DIM }), t(label, 12.0, if active { ACCENT } else { TEXT })]
            .spacing(12)
            .align_y(Vertical::Center),
    )
    .on_press(msg)
    .padding([8.0, 12.0])
    .width(Length::Fill)
    .style(btn_nav(active))
    .into()
}

fn category_row(label: &str, glyph: char, color: Color, total: usize, done: usize, msg: Message) -> E<'static> {
    let val = if total == 0 { 0.0 } else { done as f32 / total as f32 };
    let count = format!("{} / {}", done, total);
    button(
        column![
            row![
                folder_badge(color, glyph),
                t(label, 12.0, TEXT),
                Space::new().width(Length::Fill),
                text(count).size(10.0).color(MUTED),
            ]
            .spacing(10)
            .align_y(Vertical::Center),
            Space::new().height(7.0),
            progress_bar(0.0..=1.0, val).length(Length::Fill).girth(3.0).style(progress_style(color)),
        ]
        .spacing(0),
    )
    .on_press(msg)
    .padding([8.0, 12.0])
    .width(Length::Fill)
    .style(btn_nav(false))
    .into()
}

fn chip(label: &str, bg: Color, fg: Color) -> E<'static> {
    container(t(label, 10.0, fg))
        .padding([3.0, 8.0])
        .style(move |_| container::Style {
            background: Some(bg.into()),
            border: rounded(6.0),
            ..Default::default()
        })
        .into()
}

fn task_card(task: &backend::TaskRow, atts: &[backend::AttachmentRow]) -> E<'static> {
    let title_color = if task.done { DIM } else { TEXT };
    let (pcol, plabel) = match task.priority.as_str() {
        "high" => (RED, "Высокий"),
        "low" => (BLUE, "Низкий"),
        "medium" => (AMBER, "Средний"),
        _ => (MUTED, "Обычный"),
    };

    let mut meta = row![].spacing(6);
    if task.due > 0 {
        let date = chrono::NaiveDateTime::from_timestamp_millis(task.due)
            .map(|d| d.format("%d.%m.%Y").to_string())
            .unwrap_or_default();
        let dc = if task.overdue { RED } else { BLUE };
        meta = meta.push(chip(&date, rgba(dc, 0.16), dc));
    }
    meta = meta.push(chip(plabel, rgba(pcol, 0.16), pcol));
    if !task.project.is_empty() {
        meta = meta.push(chip(&task.project, rgba(PURPLE, 0.14), PURPLE));
    }
    for a in atts.iter().filter(|a| a.task_id == task.id) {
        let label: String = a.name.chars().take(18).collect();
        meta = meta.push(chip(&label, rgba(BLUE, 0.14), BLUE));
    }

    let body = column![
        row![
            button(if task.done { ic(I_CHECK_SQ, 13.0, ACCENT) } else { ic_r(I_CIRCLE, 13.0, MUTED) })
                .on_press(Message::ToggleTask(task.id.clone()))
                .padding(0)
                .style(btn_ghost),
            Space::new().width(8.0),
            t(&task.title, 13.0, title_color),
        ]
        .align_y(Vertical::Center),
        Space::new().height(10.0),
        meta,
        Space::new().height(10.0),
        progress_bar(0.0..=1.0, if task.done { 1.0 } else { 0.35 })
            .length(Length::Fill)
            .girth(3.0)
            .style(progress_style(if task.done { ACCENT } else { pcol })),
    ];

    container(
        row![
            body,
            Space::new().width(10.0),
            button(ic(I_ATTACH, 11.0, DIM))
                .on_press(Message::AttachTask(task.id.clone()))
                .padding(6)
                .style(btn_ghost),
            button(ic(I_TRASH, 11.0, DIM))
                .on_press(Message::AskDelete(task.id.clone()))
                .padding(6)
                .style(btn_ghost),
        ]
        .align_y(Vertical::Top),
    )
    .padding(14.0)
    .style(card_style)
    .into()
}

fn board(title: &str, color: Color, tasks: &[backend::TaskRow], atts: &[backend::AttachmentRow]) -> E<'static> {
    let mut col = column![
        row![
            ic(I_CIRCLE, 9.0, color),
            t(title, 12.0, color),
            Space::new().width(Length::Fill),
            text(tasks.len().to_string()).size(11.0).color(DIM),
        ]
        .spacing(8)
        .align_y(Vertical::Center),
        Space::new().height(10.0),
    ]
    .spacing(0);
    for task in tasks {
        col = col.push(task_card(task, atts));
        col = col.push(Space::new().height(8.0));
    }
    if tasks.is_empty() {
        col = col.push(
            container(t("Пусто", 11.0, MUTED))
                .padding(18.0)
                .width(Length::Fill)
                .center_x(Length::Fill)
                .style(|_| container::Style {
                    background: Some(rgba(CARD, 0.5).into()),
                    border: Border { color: BORDER, width: 1.0, radius: 12.0.into() },
                    ..Default::default()
                }),
        );
    }
    col.into()
}

fn project_card(name: &str, count: i64, color: Color, glyph: char) -> E<'static> {
    let cnt = format!("{} задач", count);
    container(
        column![
            folder_badge(color, glyph),
            Space::new().height(14.0),
            t(name, 14.0, TEXT),
            Space::new().height(4.0),
            t(&cnt, 11.0, MUTED),
        ]
        .spacing(0),
    )
    .padding(16.0)
    .width(Length::Fill)
    .style(card_style)
    .into()
}

fn view(app: &App) -> E<'_> {
    let total = app.tasks.len();
    let done = app.tasks.iter().filter(|t| t.done).count();
    let due_total = app.tasks.iter().filter(|t| t.due > 0).count();
    let due_done = app.tasks.iter().filter(|t| t.due > 0 && t.done).count();
    let pending = backend::pending(&backend::open(&app.cache_path));

    let topbar = container(
        row![
            t("TaskTrek", 18.0, TEXT),
            container(t("ПК", 9.0, DIM))
                .padding([2.0, 6.0])
                .style(|_| container::Style {
                    background: Some(ELEV.into()),
                    border: rounded(5.0),
                    ..Default::default()
                }),
            Space::new().width(Length::Fill),
            button(row![ic(I_SYNC, 12.0, INK), t("Синхронизировать", 12.0, INK)].spacing(8))
                .on_press(Message::Sync)
                .padding([9.0, 14.0])
                .style(btn_primary),
            button(ic(I_QR, 14.0, DIM))
                .on_press(Message::ToggleQr)
                .padding(9.0)
                .style(btn_icon),
            t(&app.status, 11.0, DIM),
        ]
        .spacing(14.0)
        .align_y(Vertical::Center),
    )
    .width(Length::Fill)
    .padding([12.0, 18.0])
    .style(panel_style);

    let mut nav = column![section_label("НАВИГАЦИЯ", false)]
        .spacing(3.0);
    nav = nav.push(nav_button("Сегодня", I_CALENDAR, app.screen == Screen::Today, Message::Screen(Screen::Today)));
    nav = nav.push(nav_button("Все задачи", I_LIST, app.screen == Screen::All, Message::Screen(Screen::All)));
    nav = nav.push(nav_button("Поиск", I_SEARCH, app.screen == Screen::Search, Message::Screen(Screen::Search)));
    nav = nav.push(nav_button("Проекты", I_FOLDER, app.screen == Screen::Projects, Message::Screen(Screen::Projects)));

    nav = nav.push(Space::new().height(8.0));
    nav = nav.push(section_label("ПАПКИ", true));
    for (i, (_, name, count)) in app.projects.iter().enumerate() {
        let color = [ORANGE, BLUE, PURPLE, AMBER][i % 4];
        let cnt = count.to_string();
        nav = nav.push(
            button(
                row![
                    folder_badge(color, I_FOLDER),
                    t(name, 12.0, TEXT),
                    Space::new().width(Length::Fill),
                    t(&cnt, 10.0, MUTED),
                ]
                .spacing(10.0)
                .align_y(Vertical::Center),
            )
            .on_press(Message::Screen(Screen::Projects))
            .padding([6.0, 12.0])
            .width(Length::Fill)
            .style(btn_nav(false)),
        );
    }

    nav = nav.push(Space::new().height(8.0));
    nav = nav.push(section_label("СМАРТ-КАТЕГОРИИ", false));
    nav = nav.push(category_row("Все задачи", I_LIST, BLUE, total, done, Message::Screen(Screen::All)));
    nav = nav.push(category_row("Сегодня", I_CALENDAR, ACCENT, due_total, due_done, Message::Screen(Screen::Today)));

    let server = column![
        t("СЕРВЕР ТЕЛЕФОНА", 9.0, MUTED),
        text_input("http://192.168.0.103:8080", &app.pc_url)
            .on_input(Message::ServerUrl)
            .style(input_style)
            .padding(9.0)
            .size(11.0),
        row![
            t("В очереди", 10.0, DIM),
            Space::new().width(Length::Fill),
            t(&pending.to_string(), 10.0, ACCENT),
        ],
    ]
    .spacing(7.0);

    let sidebar = container(
        column![nav, Space::new().height(Length::Fill), server].spacing(4.0),
    )
    .width(236.0)
    .height(Length::Fill)
    .padding([16.0, 12.0])
    .style(panel_style);

    let query = app.query.trim().to_lowercase();
    let visible: Vec<backend::TaskRow> = app
        .tasks
        .iter()
        .filter(|t| query.is_empty() || t.title.to_lowercase().contains(&query))
        .cloned()
        .collect();

    let add_row = row![
        text_input("Новая задача…", &app.new_title)
            .on_input(Message::NewTitle)
            .on_submit(Message::AddTask)
            .style(input_style)
            .padding(11.0)
            .size(13.0),
        button(t(&format!("★ {}", app.new_priority), 11.0, AMBER))
            .on_press(Message::CyclePriority)
            .padding([11.0, 10.0])
            .style(btn_ghost),
        button(t(&{
            let name = app.new_project_id.as_ref()
                .and_then(|id| app.projects.iter().find(|(i, _, _)| i == id).map(|(_, n, _)| n.clone()))
                .unwrap_or_else(|| "Без проекта".into());
            format!("📁 {name}")
        }, 11.0, BLUE))
            .on_press(Message::CycleProject)
            .padding([11.0, 10.0])
            .style(btn_ghost),
        button(row![ic(I_PLUS, 12.0, INK), t("Добавить", 12.0, INK)].spacing(8.0))
            .on_press(Message::AddTask)
            .padding([11.0, 16.0])
            .style(btn_primary),
    ]
    .spacing(10.0);

    let toolbar = row![
        text_input("Поиск задач…", &app.query)
            .on_input(Message::Query)
            .style(input_style)
            .padding(9.0)
            .size(12.0)
            .width(260.0),
        button(ic(I_SORT, 12.0, DIM)).on_press(Message::None).padding(9.0).style(btn_icon),
        button(ic(I_FILTER, 12.0, DIM)).on_press(Message::None).padding(9.0).style(btn_icon),
        button(ic(I_GRID, 12.0, DIM)).on_press(Message::None).padding(9.0).style(btn_icon),
        Space::new().width(Length::Fill),
    ]
    .spacing(8.0)
    .align_y(Vertical::Center);

    let all_subtitle = format!("{} задач в кэше", app.tasks.len());
    let (title, subtitle): (&str, &str) = match app.screen {
        Screen::Today => ("Сегодня", "Задачи на сегодня и просроченные"),
        Screen::All => ("Все задачи", &all_subtitle),
        Screen::Search => ("Поиск", "Найди задачу по названию"),
        Screen::Projects => ("Проекты", "Папки и проекты TaskTrek"),
    };

    let main: E<'_> = match app.screen {
        Screen::Today | Screen::All => {
            let active: Vec<backend::TaskRow> = visible.iter().filter(|t| !t.done).cloned().collect();
            let completed: Vec<backend::TaskRow> = visible.iter().filter(|t| t.done).cloned().collect();
            column![
                column![t(title, 28.0, TEXT), t(subtitle, 12.0, DIM)].spacing(4.0),
                Space::new().height(18.0),
                toolbar,
                Space::new().height(12.0),
                add_row,
                Space::new().height(20.0),
                scrollable(
                    row![
                        container(board("НЕ НАЧАТО", PURPLE, &active, &app.attachments)).width(Length::FillPortion(1)),
                        Space::new().width(14.0),
                        container(board("ВЫПОЛНЕНО", ACCENT, &completed, &app.attachments)).width(Length::FillPortion(1)),
                    ]
                    .spacing(0)
                ),
            ]
            .spacing(0)
            .into()
        }
        Screen::Search => column![
            column![t(title, 28.0, TEXT), t(subtitle, 12.0, DIM)].spacing(4.0),
            Space::new().height(18.0),
            toolbar,
            Space::new().height(16.0),
            scrollable({
                let mut c = column![].spacing(8.0);
                for task in &visible {
                    c = c.push(task_card(task, &app.attachments));
                }
                c
            }),
        ]
        .spacing(0)
        .into(),
        Screen::Projects => {
            let new_project = row![
                text_input("Название нового проекта", &app.new_project)
                    .on_input(Message::NewProject)
                    .on_submit(Message::AddProject)
                    .style(input_style)
                    .padding(11.0)
                    .size(13.0),
                button(row![ic(I_PLUS, 12.0, INK), t("Создать", 12.0, INK)].spacing(8.0))
                    .on_press(Message::AddProject)
                    .padding([11.0, 16.0])
                    .style(btn_primary),
            ]
            .spacing(10.0);
            let mut grid = column![].spacing(12.0);
            for pair in app.projects.chunks(2) {
                let mut r = row![].spacing(12.0);
                for (i, (_, name, count)) in pair.iter().enumerate() {
                    let color = [(ORANGE, I_USER), (BLUE, I_BRIEFCASE), (PURPLE, I_HOME), (AMBER, I_TAG)][i % 4];
                    r = r.push(
                        container(project_card(name, *count, color.0, color.1))
                            .width(Length::FillPortion(1))
                            .style(|_| container::Style::default()),
                    );
                }
                grid = grid.push(r);
            }
            column![
                column![t(title, 28.0, TEXT), t(subtitle, 12.0, DIM)].spacing(4.0),
                Space::new().height(18.0),
                toolbar,
                Space::new().height(12.0),
                new_project,
                Space::new().height(20.0),
                scrollable(grid),
            ]
            .spacing(0)
            .into()
        }
    };

    let mut content = column![
        topbar,
        row![sidebar, container(main).width(Length::Fill).height(Length::Fill).padding(24.0)].spacing(0),
    ]
    .spacing(0);

    if let Some(id) = &app.delete_id {
        let title = app.tasks.iter().find(|t| &t.id == id).map(|x| x.title.clone()).unwrap_or_default();
        let label = format!("Удалить «{title}»?");
        content = content.push(
            container(
                row![
                    ic(I_TRASH, 14.0, RED),
                    t(&label, 13.0, TEXT),
                    Space::new().width(Length::Fill),
                    button(t("Отмена", 12.0, DIM)).on_press(Message::CancelDelete).padding([7.0, 12.0]).style(btn_ghost),
                    button(t("Удалить", 12.0, RED)).on_press(Message::ConfirmDelete).padding([7.0, 12.0]).style(btn_danger),
                ]
                .spacing(12.0)
                .align_y(Vertical::Center),
            )
            .padding([12.0, 16.0])
            .style(card_style),
        );
    }

    if app.show_qr {
        if let Some(data) = &app.qr_data {
            let url = app.qr_url.clone();
            content = content.push(
                container(
                    row![
                        container(qr_code(data).cell_size(3.0)).padding(12.0).style(|_| container::Style {
                            background: Some(Color::WHITE.into()),
                            border: rounded(10.0),
                            ..Default::default()
                        }),
                        column![
                            t("Синхронизация по QR", 16.0, TEXT),
                            t("Наведи камеру телефона на код — приложение получит адрес сервера и токен.", 12.0, DIM),
                            Space::new().height(6.0),
                            t(&url, 11.0, ACCENT),
                            button(t("Закрыть", 12.0, DIM)).on_press(Message::ToggleQr).padding([6.0, 10.0]).style(btn_ghost),
                        ]
                        .spacing(8.0),
                    ]
                    .spacing(20.0)
                    .align_y(Vertical::Center),
                )
                .padding(16.0)
                .style(card_style),
            );
        }
    }

    container(content)
        .width(Length::Fill)
        .height(Length::Fill)
        .style(|_| container::Style {
            background: Some(BG.into()),
            ..Default::default()
        })
        .into()
}

fn theme(_: &App) -> Theme {
    Theme::custom("TaskTrek", iced::theme::Palette {
        background: BG,
        text: TEXT,
        primary: ACCENT,
        success: ACCENT,
        warning: AMBER,
        danger: RED,
    })
}

/// Тихий запуск сервера сопряжения в фоне: без консоли и без отдельного окна.
/// Клиент остаётся единственным видимым окном; сервер живёт в фоне для синхронизации.
fn spawn_server_background() {
    #[cfg(target_os = "windows")]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        let srv = std::env::current_exe()
            .ok()
            .and_then(|p| p.parent().map(|d| d.join("tasktrek-srv.exe")));
        if let Some(srv) = srv.filter(|p| p.exists()) {
            let _ = std::process::Command::new(srv)
                .creation_flags(CREATE_NO_WINDOW)
                .spawn();
        }
    }
}

fn main() -> iced::Result {
    tracing_subscriber::fmt::init();
    spawn_server_background();
    application(boot, update, view)
        .title(|_: &App| "TaskTrek · ПК".into())
        .theme(theme)
        .subscription(|_| time::every(std::time::Duration::from_secs(300)).map(|_| Message::Tick))
        .window(iced::window::Settings {
            size: iced::Size::new(1060.0, 600.0),
            position: iced::window::Position::Specific(iced::Point::new(24.0, 24.0)),
            icon: iced::window::icon::from_file_data(include_bytes!("../assets/icon.ico"), None).ok(),
            ..Default::default()
        })
        .run()
}

