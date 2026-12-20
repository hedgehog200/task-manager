# TaskTrek телефон — Kotlin/Compose/Room/Ktor. **NDK не нужен** (чистый байткод, нативных lib нет).

Сборка APK: открой `android-app/` в Android Studio (SDK берётся из `%LOCALAPPDATA%\Android\Sdk`, JBR Studio) →
`Build → Build APK(s)`, или `scripts\build-apk.ps1` (он же, если появился `gradlew`).

## Устройство (архитектура из ТЗ v5/v6)
- телефон: **БД-истина** (Room, DDL = `../../sql/ddl.sql`), сервер `:8080` (Ktor, те же 7 маршрутов ТЗ §6),
  клиент-роль B наружу (Ktor client). ПК (Rust, `tasktrek-pc`) говорит тем же JSON HTTP — смена языка телефона не трогает ПК.
- AZS: вставка Task + `SyncQueue` одной Room-транзакцией; `client_uuid` идемпотентно; конфликт `version` → AuditLog; верификация count/max.
- JSON-контракт — ровно `crates/tasktrek-core/src/model.rs` (serde-типы) → Kotlin data classes; e2e `sync_e2e.rs` остаётся эталоном.
- Дизайн токенов DESIGN.md — общий `ui/` позже (тёмный фон #0F1115, один акцент #2FD18F, волосы-границы, r10, моно-даты).

## Этапы переезда (по порядку, следом за этим документом)
1. ~~`protocol/SyncModels.kt`~~ — готово: serde-типы → data classes + json-имена 1:1; `PhoneJson` (wire-политика). Room-сущности готовы `db/TasktrekDatabase.kt` (DDL = sql/ddl.sql, одна схема).
2. ~~Каркас сервера~~ — написано (не собрано без Gradle): `server/PhoneTruthDb.kt` (sqlite-слой, построчный порт core/sync.rs: enqueue в одной tx, applyPush idempotent+конфликт→AuditLog+pull в ответе, pollOutbox/ack/verifyCounts/pullSince), `server/KtorSyncServer.kt` (Netty :8080, те же 7 маршрутов, X-Device-Token, PhoneJson). Сборка/правка API — этап 4 (Gradle), логическое «закрыто кодом».
3. Compose UI: Сегодня/Все/Поиск/Проекты; «+» → одна Room-транзакция (AZS); чип подключения (SDK: LAN, mDNS-фолбэк env); тосты.
4. `assembleDebug` → реальный `app/build/outputs/apk/debug/app-debug.apk` (без NDK) → `adb install -r`.
5. e2e: прогнать 4 сценария Rust `sync_e2e.rs` против Kotlin-сервера (`adb reverse` / localhost) — тот же JSON-контракт (PhoneJson ↔ serde).
6. Вынести Rust-крейт телефона — сделано (остаются `tasktrek-core` контракт + `tasktrek-pc`).

## Заметки
- NDK/cargo-apk удалены из пути сборки (и физически 2.7 ГБ): Rust phone crate остаётся эталоном/host-сервером, apk из Kotlin.
- `local.properties` — только sdk.dir (без ndk.dir).
- `android/AndroidManifest.xml` (старый, Rust/NativeActivity) нафиг не нужен новому приложению — путь `android-app/app/src/main/AndroidManifest.xml`.
