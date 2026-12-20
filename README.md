# TaskTrek

Менеджер задач с синхронизацией между **Windows-ПК** и **Android-телефоном** по локальной сети. Общий протокол — JSON/HTTP; телефон хранит БД-истину, ПК ведёт локальный кэш и очередь изменений.

Версия: **0.3.0** · лицензия MIT · автор TaskTrek.

---

## Архитектура

```
                QR (tasktrek://sync?url=http://<LAN-IP>:8080&token=…)
   ┌────────────┐                                        ┌──────────────┐
   │  ПК (Rust) │  ── HTTP :8080 /api/* ────────────────▶ │ Телефон      │
   │ tasktrek-pc│     JSON, X-Device-Token               │ Kotlin/Compose│
   │   + фоновый│  ◀── pull / acknowledge ─────────────── │ Room (истина)│
   │ tasktrek-srv│                                       │ Ktor :8080    │
   └────────────┘                                        └──────────────┘
          │                                                     │
          └──────── tasktrek-core (Rust,serde) ── общий контракт ─┘
                     + sql/ddl.sql (одна схема БД)
```

### Компоненты

| Путь | Что это |
|---|---|
| `crates/tasktrek-core` | Общий контракт на Rust: `model` (serde-типы `SyncChange`/`SyncRequest`/`SyncResponse`), `sync` (транзакционная работа с `SyncQueue`, push/pull/verify, идемпотентность по `client_uuid`), `migrate` (DDL), `conflict` (конфликты по `version`), `fts` (FTS5-поиск). Эталон wire-формата для Kotlin. |
| `crates/tasktrek-pc` | ПК-клиент Windows на **iced** (Elm-архитектура, нативный рендер), тёмная UI-система из `DESIGN.md`. Локальный кэш `rusqlite`, синхронизация через `reqwest`, QR-код сопряжения. При старте тихо поднимает сервер в фоне (без консоли и окна). |
| `crates/tasktrek-srv` | Фоновый HTTP-сервер роли A на `std::net` (без tokio/axum): 7 маршрутов из ТЗ, `X-Device-Token`, apply_push/pull/verify/tasks/today/projects. Слушает `0.0.0.0:8080`. |
| `android-app/` | Приложение телефона: Kotlin + Jetpack Compose + Room + Ktor (Netty). NDK **не нужен**. Камерный QR-сканер на CameraX + ML Kit. |
| `sql/ddl.sql` | Единая схема БД (истина): Task, Project, Tag, Reminder, SyncQueue, AuditLog, Meta, FTS и индексы. |
| `installers/TaskTrek.iss` | Скрипт Inno Setup для Windows-инсталлятора. |
| `DESIGN.md` | Дизайн-токены и макеты обеих сторон (тёмный фон `#0F1115`, один акцент `#2FD18F`, hairline-границы, r=10, моно-даты). |
| `ТЗ_приложение_задачи*.md` | Техническое задание (v6). |

---

## Ключевые свойства

- **AZS (атомарность)**: изменение основной таблицы и запись в `SyncQueue` — в одной транзакции, как на Rust, так и в Room.
- **Идемпотентность**: повторный `client_uuid` не применяется повторно.
- **Конфликты**: инкрементирует `version` только телефон; при расхождении пишется `AuditLog`.
- **Верификация**: `/api/sync/verify` сравнивает count/max(ts) по таблицам.
- **Сопряжение по QR**: ПК кодирует `tasktrek://sync?url=http://<LAN-IP>:8080&token=<64 hex>`, телефон сохраняет адрес и токен. Токен генерируется один раз и живёт в `%LOCALAPPDATA%\TaskTrek\token.txt`; ПК и сервер читают **один и тот же** файл.
- **Обнаружение в LAN**: при отсутствии QR телефон перебирает подсеть шлюза и `10.0.2.2` (эмулятор), ищет `/api/discover` с именем `tasktrek-*`.

> ПК и телефон должны находиться **в одной сети**. Нужен доступ по TCP 8080 (проверьте файрвол Windows). Достаточно общего Wi-Fi, интернет не требуется; для эмулятора адрес хоста — `10.0.2.2`.

---

## Сборка

### Windows — ПК-клиент и сервер

```bat
cargo build --release -p tasktrek-pc -p tasktrek-srv
```

Готовые бинарники: `target\release\tasktrek-pc.exe`, `target\release\tasktrek-srv.exe`.

Инсталлятор (нужен Inno Setup 6):

```bat
"C:\Program Files (x86)\Inno Setup 6\ISCC.exe" installers\TaskTrek.iss
```

Результат: `installers\TaskTrek-0.3.0-setup.exe`.

### Android — APK

Откройте `android-app/` в Android Studio → **Build → Build APK(s)**, либо:

```bat
cd android-app
gradlew.bat :app:assembleRelease --no-daemon
```

APK: `android-app\app\build\outputs\apk\release\app-release.apk`.

> В `android-app\gradle.properties` зафиксирован `org.gradle.java.home` на JDK 21, загруженный Android Studio (системный JDK 25 несовместим с Gradle 8.x). Если путь отличается — поправьте его под себя.

### Тесты

```bat
cargo test -p tasktrek-core
cargo test -p tasktrek-pc --bin tasktrek-pc repro_delete
```

Второй набор — регрессионные тесты удаления задачи (паника из-за неверного числа SQL-параметров и «воскрешение» демо-задач при in-memory fallback).

---

## Конфигурация (env)

| Переменная | Назначение | По умолчанию |
|---|---|---|
| `TASKTREK_PC_CACHE_PATH` | путь к кэшу ПК | `%LOCALAPPDATA%\TaskTrek\tasktrek_pc_cache.db` |
| `TASKTREK_TOKEN_FILE` | файл токена сопряжения | `%LOCALAPPDATA%\TaskTrek\token.txt` |
| `TASKTREK_SRV_TOKEN` | токен через env (fallback) | — |
| `TASKTREK_LISTEN_ADDR` | адрес сервера | `0.0.0.0:8080` |
| `TASKTREK_PC_URL` | адрес сервера в UI ПК | `http://192.168.1.5:8080` |
| `TASKTREK_QR_URL` | адрес, кодируемый в QR | `http://<LAN-IP>:8080` |

---

## Подробнее

- `DESIGN.md` — storytelling и токены интерфейса.
- `VERSIONS.md` — реестр версий компонентов.
- `android/README.md` — заметки по телефонной части и этапам переезда на Kotlin.
- `ТЗ_приложение_задачи_v2.md` — полное ТЗ (маршруты §6, схемы, сценарии).
