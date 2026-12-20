// TaskTrek телефон (Kotlin) — JSON-контракт синхронизации. Байт-в-байт порт serde-типов
// `crates/tasktrek-core/src/model.rs` (Rust — эталон, тот же wire-формат ТЗ §6). v0.2.0.
// Enum-имена оставлены по-умолчанию (kotlinx пишет имя входа; serde тоже — "Task"/"Upsert"),
// нижний регистр нужен только БД-сырым полям (String + helpers), не JSON.

package com.tasktrek.phone.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// ---- enum (имена как Rust pub enum {...} — совпадают 1:1 по умолчанию сериализации)

@Serializable enum class Action { Upsert, Delete }
@Serializable enum class EntityKind { Task, Subtask, Project, Tag, Reminder, FocusTask }
@Serializable enum class SyncDirection { ToPhone, ToCloud }

// ---- одно изменение единицы push/pull (полное состояние — payload как JSON-строка)

@Serializable
data class SyncChange(
    val entity: EntityKind,
    @SerialName("entity_id") val entityId: String,
    val action: Action,
    val version: Long,
    val payload: String,
    @SerialName("client_uuid") val clientUuid: String,
    val ts: Long,
)

@Serializable
data class SyncRequest(
    val changes: List<SyncChange>,
    @SerialName("client_ts") val clientTs: Long,
)

@Serializable
data class SyncResponse(
    val acknowledged: List<String>,
    val changes: List<SyncChange>,
    @SerialName("server_ts") val serverTs: Long,
)

// ---- server wire DTO (push: body → server types; JSON-имена те же)

@Serializable
data class PushChange(
    val entity: String,                 // raw "task"/"subtask"/... (lowercase как Rust SyncChange.entity wire для банка БД; enum-не поле)
    @SerialName("entity_id") val entityId: String,
    val action: String,                 // "upsert"/"delete"
    val version: Long,
    // И объект (Rust шлёт serde_json::Value), и строка (старый формат) — оба валидны.
    val payload: kotlinx.serialization.json.JsonElement? = null,
    @SerialName("client_uuid") val clientUuid: String = "",
    val ts: Long = 0,
) {
    /** serialize payload to a compact JSON string for SQLite (both wire formats). */
    fun payloadString(): String? = when (payload) {
        null -> null
        is kotlinx.serialization.json.JsonPrimitive -> (payload as kotlinx.serialization.json.JsonPrimitive).content
        else -> payload.toString()
    }
}

@Serializable
data class PushRequest(
    val changes: List<PushChange>,
    @SerialName("client_ts") val clientTs: Long,
)

@Serializable
data class PushResult(
    val acknowledged: List<String>,
    val changes: List<SyncChange>,
    @SerialName("server_ts") val serverTs: Long,
)

// ---- verify (то же, что core VerifyTable/VerifyResponse)

@Serializable
data class VerifyTable(val count: Long, @SerialName("max_ts") val maxTs: Long)

@Serializable
data class VerifyResponse(val tables: Map<String, VerifyTable>)

// ---- единственная точка JSON-политики (как serde_json на Rust: unknown-ключ не ломает pull,
//      defaults льём, без pretty — тело push/pull минимальное)

val PhoneJson: Json = Json {
    isLenient = false
    ignoreUnknownKeys = true
    encodeDefaults = false
    prettyPrint = false
}

// ---- БД-сырьё enum-полей (как Rust as_str) — в JSON не сериализуется

fun entityKindStr(kind: EntityKind): String = when (kind) {
    EntityKind.Task -> "task"; EntityKind.Subtask -> "subtask"; EntityKind.Project -> "project"
    EntityKind.Tag -> "tag"; EntityKind.Reminder -> "reminder"; EntityKind.FocusTask -> "focus_task"
}

fun actionStr(a: Action): String = when (a) { Action.Upsert -> "upsert"; Action.Delete -> "delete" }

fun directionStr(d: SyncDirection): String = when (d) {
    SyncDirection.ToPhone -> "to_phone"; SyncDirection.ToCloud -> "to_cloud"
}