// Android-приложение телефона (Kotlin + Jetpack Compose), этап: переезд телефона с Rust→Kotlin.
// Протокол JSON — tasktrek-core (Rust, остаётся эталоном): /api/health, /api/sync/push, /api/sync/pull,
// /api/tasks (в момент истины — телефон), /api/tasks/today, /api/projects, /api/sync/verify.
// БД-истина — Room, схема 1:1 из sql/ddl.sql (та же DDL, что phone/server на Rust).
// Сервер :8080 — Ktor (Netty). NDK не нужен: чистый Kotlin+Compose+Room+Ktor → apk собирается Gradle.

plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.20" apply false
    id("com.google.devtools.ksp") version "2.0.20-1.0.25" apply false
}