# TaskTrek — реестр версий (единый источник; обновлять здесь при любом бампе)

| Компонент | Версия | Где бампить |
|---|---|---|
| Workspace (core/pc наследуют) | 0.2.0 | `Cargo.toml` `[workspace.package] version` |
| `tasktrek-core` (контракт sync, эталон для Kotlin) | 0.2.0 | `crates/tasktrek-core/Cargo.toml` (свой `[package] version`) |
| `tasktrek-pc` (ПК Windows) | 0.2.0 | наследует workspace |
| телефон APK → Kotlin (Compose/Room/Ktor) | 0.2.0 / code 2 | `android-app/app/build.gradle.kts` (`versionName`/`versionCode`) |
| ПК exe (иконка/окно) | 0.2.0 | наследует workspace (`eframe run_native ... "TaskTrek"`) |
| `sql/ddl.sql` (схема-истина) | v2 (одна схема: core sqlite + Room будущий) | `sql/ddl.sql` (колонка: ничего; DDL версия в `Meta schema_version=1`) |
| ТЗ | v6.0 (телефон → Kotlin, NDK убран) | ТЗ_приложение_задачи_v2.md (заголовок + §4.1/§5.1/§11) |
| DESIGN.md | 1.0 | `DESIGN.md` (дизайн-токены обе стороны) |

## Правила
- phone = Kotlin (NDK не нужен); core остаётся Rust-контрактом (serde = те же JSON-имена ТЗ §6).
- ПК = Rust. Протокол JSON общий — смена языка телефона не трогает ПК.
- Версии workspace/pc/core/app держать **одинаковыми** (0.2.0 сейчас); двигать вместе в этом файле.
- `cargo fmt` применён; `cargo check --workspace --tests` + `cargo test -p tasktrek-core` — зелёные после любого изменения версий (цель: `Finished`, 12/12).
