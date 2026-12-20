// TaskTrek телефон (Kotlin) — сервер роли A: `:8080`, LAN-only, те же 7 маршрутов ТЗ §6.1,
// JSON = `com.tasktrek.phone.protocol.PhoneJson` (wire 1:1 serde core). Истина = framework
// SQLiteDatabase того же файла, что открывает Room (одна истина, один процесс). v0.2.0.

package com.tasktrek.phone.server

import android.database.sqlite.SQLiteDatabase
import com.tasktrek.phone.protocol.PhoneJson
import com.tasktrek.phone.protocol.PushRequest
import com.tasktrek.phone.protocol.PushResult
import com.tasktrek.phone.protocol.SyncChange
import com.tasktrek.phone.protocol.SyncResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.serialization.kotlinx.json.json
import java.io.Closeable

private const val USER = "guest"
private const val DEV_TOKEN_HEADER = "X-Device-Token"

/** Запуск сервера :8080 (роль A, LAN-only). Третий аргумент — токен устройства (def "dev-token-v1"). */
fun startPhoneSyncServer(truthDb: SQLiteDatabase, port: Int = 8080, tokenProvider: () -> String): Closeable {
    val db = truthDb
    val server = embeddedServer(Netty, port = port, host = "0.0.0.0") {
        install(ContentNegotiation) { json(PhoneJson) }
        routing {
            route("api") {
                get("health") { call.respondJson("""{"status":"ok","ts":${nowMs()},"role":"server"}""") }
                get("discover") { call.respondJson("""{"name":"tasktrek-phone","port":8080,"version":"0.2.0","device":"android","roles":["server","client"]}""") }
                post("sync/push") {
                    if (!auth(call.request.headers[DEV_TOKEN_HEADER], tokenProvider())) { call.respond(HttpStatusCode.Forbidden); return@post }
                    val body = call.receive<PushRequest>()
                    val r = try {
                        db.applyPush(USER, body)
                    } catch (e: Exception) {
                        android.util.Log.e("TaskTrekSync", "applyPush failed: ${e::class.simpleName}: ${e.message}")
                        call.respondJson("""{"error":"${e.message ?: "push failed"}"}""", HttpStatusCode.InternalServerError)
                        return@post
                    }
                    call.respond(SyncResponse(r.acknowledged, r.changes, r.serverTs))
                }
                get("sync/pull") {
                    if (!auth(call.request.headers[DEV_TOKEN_HEADER], tokenProvider())) { call.respond(HttpStatusCode.Forbidden); return@get }
                    val since = call.request.queryParameters["since"]?.toLongOrNull() ?: 0L
                    val changes = try {
                        pullSince(db, USER, since)
                    } catch (e: Exception) {
                        android.util.Log.e("TaskTrekSync", "pullSince failed: ${e::class.simpleName}: ${e.message}")
                        call.respondJson("""{"error":"${e.message ?: "pull failed"}"}""", HttpStatusCode.InternalServerError)
                        return@get
                    }
                    call.respond(SyncResponse(emptyList(), changes, nowMs()))
                }
                get("sync/verify") {
                    if (!auth(call.request.headers[DEV_TOKEN_HEADER], tokenProvider())) { call.respond(HttpStatusCode.Forbidden); return@get }
                    call.respondJson(db.verifyCounts(USER).entries.joinToString(prefix = "{\"tables\":{", postfix = "}}") { (t, v) -> "\"$t\":{\"count\":${v.count},\"max_ts\":${v.maxTs}}\"" })
                }
                get("tasks") {
                    if (!auth(call.request.headers[DEV_TOKEN_HEADER], tokenProvider())) { call.respond(HttpStatusCode.Forbidden); return@get }
                    call.respondJson(rowsTable(db, "Task").toItemsJson())
                }
                get("tasks/today") {
                    if (!auth(call.request.headers[DEV_TOKEN_HEADER], tokenProvider())) { call.respond(HttpStatusCode.Forbidden); return@get }
                    call.respondJson("""{"date":${nowMs()},"items":${rowsTable(db, "Task").toItemsArray()}}""")
                }
                get("projects") {
                    if (!auth(call.request.headers[DEV_TOKEN_HEADER], tokenProvider())) { call.respond(HttpStatusCode.Forbidden); return@get }
                    call.respondJson(rowsTable(db, "Project").toItemsJson())
                }
            }
        }
    }
    // При быстром перезапуске предыдущий сервер может ещё держать :8080 —
    // не роняем приложение, просто работаем без собственного сервера (он уже жив).
    try {
        server.start(wait = false)
        return object : Closeable { override fun close() { server.stop(0, 500) } }
    } catch (e: Exception) {
        android.util.Log.w("TaskTrekServer", "не удалось поднять :8080: ${e::class.simpleName}: ${e.message}")
        return object : Closeable { override fun close() {} }
    }
}

private fun auth(token: String?, expected: String) = token != null && token == expected

private fun nowMs(): Long = System.currentTimeMillis()

/** JSON-ответ без kotlinx-сериализации Map<String, Any> (падёт на смешанных типах). */
private suspend fun io.ktor.server.application.ApplicationCall.respondJson(
    json: String,
    status: HttpStatusCode = HttpStatusCode.OK,
) = respondText(json, ContentType.Application.Json, status)

private fun List<Map<String, String>>.toItemsArray(): String =
    joinToString(prefix = "[", postfix = "]") { row ->
        row.entries.joinToString(prefix = "{", postfix = "}") { (k, v) ->
            "\"$k\":\"${v.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        }
    }

private fun List<Map<String, String>>.toItemsJson(): String = "{\"items\":${toItemsArray()}}"

private fun rowsTable(db: SQLiteDatabase, table: String): List<Map<String, String>> {
    val rows = ArrayList<Map<String, String>>()
    db.rawQuery("SELECT id, title, status FROM \"$table\" WHERE user_id='guest' AND deleted_at IS NULL ORDER BY priority DESC, updated_at ASC LIMIT 100", null).use { c: android.database.Cursor ->
        while (c.moveToNext()) rows.add(mapOf("id" to c.getString(0), "title" to c.getString(1), "status" to c.getString(2)))
    }
    return rows
}