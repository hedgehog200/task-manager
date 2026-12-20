// TaskTrek телефон (Kotlin/Compose) — тёмный интерфейс в стиле ПК-версии (iced),
//truth :8080 + AZS-очередь + QR-сканер камерой для подключения к серверу. v0.2.0.
package com.tasktrek.phone

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tasktrek.phone.protocol.SyncResponse
import com.tasktrek.phone.server.applyPullChangesInto
import com.tasktrek.phone.server.dueRemindersMail
import com.tasktrek.phone.server.enableTrekWal
import com.tasktrek.phone.server.PcDiscovery
import com.tasktrek.phone.server.PcSession
import com.tasktrek.phone.server.markReminderSentDb
import com.tasktrek.phone.server.migrateTrek1
import com.tasktrek.phone.server.startPhoneSyncServer
import com.tasktrek.phone.service.ReminderScheduler
import com.tasktrek.phone.ui.DateTimePickerDialog
import com.tasktrek.phone.ui.QrScanner
import com.tasktrek.phone.ui.parseSyncQr
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.serialization.kotlinx.json.json
import java.io.Closeable
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.json.JSONObject

// ---------------------------------------------------------------------------
// Палитра — те же токены, что и в ПК-версии (DESIGN.md v2).
// ---------------------------------------------------------------------------
private val TrekBg = Color(0xFF0F1115)
private val TrekPanel = Color(0xFF16191F)
private val TrekCard = Color(0xFF191D23)
private val TrekElev = Color(0xFF1E222A)
private val TrekBorder = Color(0xFF2B3039)
private val TrekText = Color(0xFFECEEF2)
private val TrekDim = Color(0xFF9AA2AF)
private val TrekMuted = Color(0xFF6B7380)
private val TrekAccent = Color(0xFF2FD18F)
private val TrekRed = Color(0xFFE86A5A)
private val TrekAmber = Color(0xFFE8B84B)
private val TrekBlue = Color(0xFF4C9AFF)
private val TrekPurple = Color(0xFFA98BFF)
private val TrekOrange = Color(0xFFF5A623)

private val TrekColors = darkColorScheme(
    primary = TrekAccent, onPrimary = Color.Black,
    background = TrekBg, surface = TrekPanel, surfaceVariant = TrekElev,
    onBackground = TrekText, onSurface = TrekText, onSurfaceVariant = TrekDim,
    outline = TrekBorder,
)

private val FolderColors = listOf(TrekOrange, TrekBlue, TrekPurple, TrekAmber)

// ---------------------------------------------------------------------------
// Состояние приложения.
// ---------------------------------------------------------------------------
data class TaskCompact(
    val id: String, val title: String, val status: String,
    val priority: String, val due: Long, val project: String,
)
data class ProjectCompact(val id: String, val name: String, val count: Int, val color: String)
data class AttachmentCompact(val id: String, val taskId: String, val name: String, val kind: String, val path: String)

object AppState {
    var truth: SQLiteDatabase? = null
    var scope: CoroutineScope? = null
    var pcUrl: String = "http://192.168.1.5:8080"
    var token: String = "dev-token-v1"
    var sessionId: String = ""
    var hook: Closeable? = null
    var tasks by mutableStateOf(listOf<TaskCompact>())
    var projects by mutableStateOf(listOf<ProjectCompact>())
    var attachments by mutableStateOf(listOf<AttachmentCompact>())
    var syncStatus by mutableStateOf("Сервер :8080 запускается")
    var needQrSetup by mutableStateOf(false)
    var reminderScheduler: com.tasktrek.phone.service.ReminderScheduler? = null

    fun connectFromQr(raw: String): Boolean {
        val parsed = parseSyncQr(raw) ?: return false
        pcUrl = parsed.first
        token = parsed.second
        SecureStore.save(url = pcUrl, token = token)
        syncStatus = "Подключено к $pcUrl — сессия уточняется…"
        scope?.launch {
            restartPhoneServer()
            val info = PcDiscovery.fetch(pcUrl)
            if (info != null) applySession(info) else {
                syncStatus = "Подключено к $pcUrl"
                syncFromPC(this)
            }
        }
        return true
    }

    /** Токен читается динамически: при QR-сопряжении сервер не перезапускается (иначе BindException). */
    fun restartPhoneServer() { /* токен берётся через tokenProvider — перезапуск не нужен */ }

    fun applySession(info: PcSession) {
        pcUrl = info.url
        sessionId = info.session
        SecureStore.save(url = pcUrl, token = token, session = sessionId)
        val short = if (sessionId.length > 8) sessionId.take(8) else sessionId
        syncStatus = if (short.isBlank()) "Сессия с ПК активна · $pcUrl"
        else "Сессия $short · ПК $pcUrl"
        scope?.let { syncFromPC(it) }
    }

    /** Автопоиск ПК: сначала сохранённый адрес, потом LAN. */
    fun startDiscovery(context: Context) {
        val s = scope ?: return
        s.launch {
            syncStatus = "Поиск ПК в сети…"
            val info = runCatching { PcDiscovery.fetch(pcUrl) ?: PcDiscovery.find(context, pcUrl) }.getOrNull()
            if (info != null) applySession(info)
            else syncStatus = "ПК не найден — отсканируй QR на ПК"
        }
    }

    // AZS: основная строка + SyncQueue — в одной транзакции.
    fun addTask(title: String, projectId: String? = null, priority: String = "medium") {
        val db = truth ?: return
        val s = scope ?: return
        s.launch {
            val id = UUID.randomUUID().toString()
            val ts = System.currentTimeMillis()
            val prio = if (priority in setOf("low", "medium", "high", "critical")) priority else "medium"
            val payload = JSONObject().put("id", id).put("user_id", "guest").put("title", title)
                .put("status", "todo").put("priority", prio)
                .put("project_id", projectId ?: JSONObject.NULL)
                .put("created_at", ts).put("updated_at", ts).put("version", 1).toString()
            db.transaction {
                db.execSQL("INSERT OR REPLACE INTO \"Task\" (id,user_id,title,status,priority,project_id,created_at,updated_at,version) VALUES (?1,'guest',?2,'todo',?3,?4,?5,?5,1)", arrayOf(id, title, prio, projectId, ts))
                db.execSQL("INSERT INTO \"SyncQueue\" (user_id,entity,action,entity_id,client_uuid,payload_json,version,ts,retry_count,next_retry_at,status,direction) VALUES ('guest','task','upsert',?1,?2,?3,1,?4,0,?4,'pending','to_phone')", arrayOf(id, UUID.randomUUID().toString(), payload, ts))
            }
            refreshTasks()
        }
    }

    fun addProject(name: String) {
        val db = truth ?: return
        val s = scope ?: return
        s.launch {
            val id = UUID.randomUUID().toString()
            val ts = System.currentTimeMillis()
            val payload = JSONObject().put("id", id).put("user_id", "guest").put("name", name)
                .put("color", "#2FD18F").put("created_at", ts).put("updated_at", ts).put("version", 1).toString()
            db.transaction {
                db.execSQL("INSERT OR IGNORE INTO \"Project\" (id,user_id,name,color,icon,\"order\",created_at,updated_at,version) VALUES (?1,'guest',?2,'#2FD18F','folder',0,?3,?3,1)", arrayOf(id, name, ts))
                db.execSQL("INSERT INTO \"SyncQueue\" (user_id,entity,action,entity_id,client_uuid,payload_json,version,ts,retry_count,next_retry_at,status,direction) VALUES ('guest','project','upsert',?1,?2,?3,1,?4,0,?4,'pending','to_phone')", arrayOf(id, UUID.randomUUID().toString(), payload, ts))
            }
            refreshTasks()
        }
    }

    fun updateProject(id: String, name: String, color: String) {
        val db = truth ?: return
        val s = scope ?: return
        s.launch {
            val ver = db.rawQuery("SELECT version FROM \"Project\" WHERE id=?1", arrayOf(id)).use { c ->
                if (c.moveToFirst()) c.getLong(0) else 1L
            }
            val ts = System.currentTimeMillis()
            val payload = JSONObject().put("id", id).put("user_id", "guest").put("name", name)
                .put("color", color).put("updated_at", ts).put("version", ver + 1).toString()
            db.transaction {
                db.execSQL("UPDATE \"Project\" SET name=?1, color=?2, updated_at=?3, version=version+1 WHERE id=?4", arrayOf(name, color, ts, id))
                db.execSQL("INSERT INTO \"SyncQueue\" (user_id,entity,action,entity_id,client_uuid,payload_json,version,ts,retry_count,next_retry_at,status,direction) VALUES ('guest','project','upsert',?1,?2,?3,?4,?5,0,?5,'pending','to_phone')", arrayOf(id, UUID.randomUUID().toString(), payload, ver + 1, ts))
            }
            refreshTasks()
            syncStatus = "Проект «$name» обновлён"
        }
    }

    fun deleteProject(id: String) {
        val db = truth ?: return
        val s = scope ?: return
        s.launch {
            val ts = System.currentTimeMillis()
            db.transaction {
                db.execSQL("UPDATE \"Project\" SET deleted_at=?1, updated_at=?1 WHERE id=?2", arrayOf(ts, id))
                db.execSQL("INSERT INTO \"SyncQueue\" (user_id,entity,action,entity_id,client_uuid,payload_json,version,ts,retry_count,next_retry_at,status,direction) VALUES ('guest','project','delete',?1,?2,'{}',1,?3,0,?3,'pending','to_phone')", arrayOf(id, UUID.randomUUID().toString(), ts))
            }
            refreshTasks()
            syncStatus = "Проект удалён"
        }
    }

    fun toggleTask(id: String) {
        val db = truth ?: return
        val s = scope ?: return
        s.launch {
            val cur = db.rawQuery("SELECT status, version FROM \"Task\" WHERE id=?1", arrayOf(id)).use { c ->
                if (c.moveToFirst()) c.getString(0) to c.getLong(1) else "todo" to 1L
            }
            val next = if (cur.first == "done") "todo" else "done"
            val ts = System.currentTimeMillis()
            val title = db.rawQuery("SELECT title FROM \"Task\" WHERE id=?1", arrayOf(id)).use { c ->
                if (c.moveToFirst()) c.getString(0) else ""
            }
            val payload = JSONObject().put("id", id).put("user_id", "guest").put("title", title)
                .put("status", next).put("priority", "medium").put("version", cur.second + 1).toString()
            db.transaction {
                db.execSQL("UPDATE \"Task\" SET status=?1, version=version+1, updated_at=?2 WHERE id=?3", arrayOf(next, ts, id))
                db.execSQL("INSERT INTO \"SyncQueue\" (user_id,entity,action,entity_id,client_uuid,payload_json,version,ts,retry_count,next_retry_at,status,direction) VALUES ('guest','task','upsert',?1,?2,?3,?4,?5,0,?5,'pending','to_phone')", arrayOf(id, UUID.randomUUID().toString(), payload, cur.second + 1, ts))
            }
            refreshTasks()
        }
    }

    fun deleteTask(id: String) {
        val db = truth ?: return
        val s = scope ?: return
        s.launch {
            val ts = System.currentTimeMillis()
            db.transaction {
                db.execSQL("UPDATE \"Task\" SET deleted_at=?1, updated_at=?1 WHERE id=?2", arrayOf(ts, id))
                db.execSQL("INSERT INTO \"SyncQueue\" (user_id,entity,action,entity_id,client_uuid,payload_json,version,ts,retry_count,next_retry_at,status,direction) VALUES ('guest','task','delete',?1,?2,'{}',1,?3,0,?3,'pending','to_phone')", arrayOf(id, UUID.randomUUID().toString(), ts))
            }
            refreshTasks()
        }
    }

    fun syncFromPC(scopeParam: CoroutineScope) {
        scopeParam.launch {
            runCatching { pullOnce() }
                .onSuccess { n -> syncStatus = "Синхронизировано — $n изменений ($pcUrl)" }
                .onFailure { e -> syncStatus = "Офлайн — изменения копятся (${e.message})" }
            refreshTasks()
        }
    }

    private suspend fun pullOnce(): Int {
        val db = truth ?: return 0
        val client = HttpClient(CIO) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
        val since = try {
            db.rawQuery("SELECT value FROM \"Meta\" WHERE key='last_sync_ts'", null).use { c ->
                if (c.moveToFirst()) c.getString(0).toLongOrNull() ?: 0L else 0L
            }
        } catch (_: Exception) { 0L }
        // ПК-сервер шлёт x-device-token; телефон может отвечать 403 — пробуем оба регистра.
        val resp = client.get("$pcUrl/api/sync/pull?since=$since") {
            header("X-Device-Token", token)
        }
        if (resp.status.value !in 200..299) throw IllegalStateException("pull HTTP ${resp.status}")
        val res: SyncResponse = resp.body()
        applyPullChangesInto(db, res.changes)
        db.execSQL("INSERT OR REPLACE INTO \"Meta\" (key, value) VALUES ('last_sync_ts', ?1)", arrayOf(System.currentTimeMillis().toString()))
        val n = res.changes.size
        client.close()
        return n
    }

    /** Напоминание по времени: пишем Reminder + SyncQueue в одной транзакции. */
    fun addReminder(taskId: String, minutes: Long) {
        val db = truth ?: return
        val s = scope ?: return
        s.launch {
            val id = UUID.randomUUID().toString()
            val ts = System.currentTimeMillis()
            val remindAt = ts + minutes * 60_000L
            val payload = JSONObject().put("id", id).put("task_id", taskId).put("user_id", "guest")
                .put("remind_at", remindAt).put("channel", "local").put("version", 1).toString()
            db.transaction {
                db.execSQL("INSERT OR REPLACE INTO \"Reminder\" (id,task_id,user_id,remind_at,channel,is_sent,snooze_count,created_at,updated_at,version) VALUES (?1,?2,'guest',?3,'local',0,0,?4,?4,1)", arrayOf(id, taskId, remindAt, ts))
                db.execSQL("INSERT INTO \"SyncQueue\" (user_id,entity,action,entity_id,client_uuid,payload_json,version,ts,retry_count,next_retry_at,status,direction) VALUES ('guest','reminder','upsert',?1,?2,?3,1,?4,0,?4,'pending','to_phone')", arrayOf(id, UUID.randomUUID().toString(), payload, ts))
            }
            syncStatus = "Напоминание добавлено · через $minutes мин"
            reminderScheduler?.let { s ->
                s.scheduleNextReminder("guest")
            }
        }
    }

    fun startReminderLoop(context: Context): Job {
        val s = scope ?: return Job()
        return s.launch {
            while (isActive) {
                val t = truth ?: break
                val due = dueRemindersMail(t, "guest", System.currentTimeMillis())
                for ((rid, title, _) in due) {
                    showReminderNotification(context, title)
                    markReminderSentDb(t, rid)
                }
                delay(5000)
            }
        }
    }

    /** Закрепление файла/фото: копируем в приватную папку приложения и пишем метаданные в БД+очередь. */
    fun addAttachment(context: Context, taskId: String, uri: Uri, kind: String) {
        val db = truth ?: return
        val s = scope ?: return
        s.launch {
            val cr = context.contentResolver
            val name = cr.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) c.getString(i) else "file"
            }?.takeIf { it.isNotBlank() } ?: "file"
            val id = UUID.randomUUID().toString()
            val ext = name.substringAfterLast('.', "")
            val dir = java.io.File(context.filesDir, "attachments").apply { mkdirs() }
            val local = java.io.File(dir, if (ext.isBlank()) id else "$id.$ext")
            try {
                cr.openInputStream(uri)?.use { input -> local.outputStream().use { out -> input.copyTo(out) } }
                    ?: return@launch
            } catch (_: Exception) { return@launch }
            val ts = System.currentTimeMillis()
            val payload = JSONObject().put("id", id).put("task_id", taskId).put("user_id", "guest")
                .put("kind", kind).put("name", name).put("path", local.absolutePath)
                .put("created_at", ts).put("version", 1).toString()
            db.transaction {
                db.execSQL("INSERT INTO \"Attachment\" (id,task_id,user_id,kind,name,path,created_at,updated_at,version) VALUES (?1,?2,'guest',?3,?4,?5,?6,?6,1)",
                    arrayOf(id, taskId, kind, name, local.absolutePath, ts))
                db.execSQL("INSERT INTO \"SyncQueue\" (user_id,entity,action,entity_id,client_uuid,payload_json,version,ts,retry_count,next_retry_at,status,direction) VALUES ('guest','attachment','upsert',?1,?2,?3,1,?4,0,?4,'pending','to_phone')",
                    arrayOf(id, UUID.randomUUID().toString(), payload, ts))
            }
            syncStatus = "Файл «$name» закреплён"
            refreshTasks()
        }
    }

    fun removeAttachment(id: String) {
        val db = truth ?: return
        val s = scope ?: return
        s.launch {
            val ts = System.currentTimeMillis()
            db.transaction {
                db.execSQL("UPDATE \"Attachment\" SET deleted_at=?1, updated_at=?1 WHERE id=?2", arrayOf(ts, ts, id))
                db.execSQL("INSERT INTO \"SyncQueue\" (user_id,entity,action,entity_id,client_uuid,payload_json,version,ts,retry_count,next_retry_at,status,direction) VALUES ('guest','attachment','delete',?1,?2,'{}',1,?3,0,?3,'pending','to_phone')",
                    arrayOf(id, UUID.randomUUID().toString(), ts))
            }
            refreshTasks()
        }
    }

    fun openAttachment(context: Context, att: AttachmentCompact) {
        try {
            val file = java.io.File(att.path)
            if (!file.exists()) { syncStatus = "Файл отсутствует на устройстве"; return }
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file)
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                .setDataAndType(uri, context.contentResolver.getType(uri) ?: "*/*")
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(intent)
        } catch (e: Exception) { syncStatus = "Не удалось открыть: ${e.message}" }
    }

    fun refreshTasks() {
        val s = scope ?: return
        s.launch {
            val db = truth ?: return@launch
            val rows = mutableListOf<TaskCompact>()
            db.rawQuery(
                "SELECT t.id, t.title, t.status, t.priority, t.due_date, (SELECT p.name FROM \"Project\" p WHERE p.id=t.project_id) " +
                    "FROM \"Task\" t WHERE t.user_id='guest' AND t.deleted_at IS NULL AND trim(t.title) <> '' " +
                    "ORDER BY t.priority DESC, t.due_date ASC", null,
            ).use { c ->
                while (c.moveToNext()) rows.add(
                    TaskCompact(c.getString(0), c.getString(1), c.getString(2), c.getString(3) ?: "medium",
                        if (c.isNull(4)) 0L else c.getLong(4), if (c.isNull(5)) "" else c.getString(5)),
                )
            }
            tasks = rows
            val pr = mutableListOf<ProjectCompact>()
            db.rawQuery(
                "SELECT p.id, p.name, (SELECT count(*) FROM \"Task\" t WHERE t.project_id=p.id AND t.deleted_at IS NULL), p.color " +
                    "FROM \"Project\" p WHERE p.user_id='guest' AND p.deleted_at IS NULL ORDER BY p.\"order\"", null,
            ).use { c ->
                while (c.moveToNext()) pr.add(
                    ProjectCompact(c.getString(0), c.getString(1), c.getInt(2),
                        if (c.isNull(3)) "#F5A623" else c.getString(3)),
                )
            }
            projects = pr
            val atts = mutableListOf<AttachmentCompact>()
            db.rawQuery("SELECT id, task_id, name, kind, path FROM \"Attachment\" WHERE user_id='guest' AND deleted_at IS NULL ORDER BY created_at DESC", null).use { c ->
                while (c.moveToNext()) atts.add(
                    AttachmentCompact(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4)))
            }
            attachments = atts
        }
    }
}

private const val REMINDER_CHANNEL = "tasktrek_reminders"

internal fun showReminderNotificationCompat(context: Context, text: String) = showReminderNotification(context, text)

private fun showReminderNotification(context: Context, text: String) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        manager.createNotificationChannel(
            NotificationChannel(REMINDER_CHANNEL, "Напоминания TaskTrek", NotificationManager.IMPORTANCE_HIGH),
        )
    }
    val notification = Notification.Builder(context, REMINDER_CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("TaskTrek · напоминание")
        .setContentText(text)
        .setAutoCancel(true)
        .build()
    manager.notify((System.currentTimeMillis() % 100_000).toInt(), notification)
}

private fun SQLiteDatabase.transaction(block: () -> Unit) {
    beginTransaction()
    try {
        block()
        setTransactionSuccessful()
    } catch (e: Exception) {
        // Исключение в корутине иначе убивает всё приложение — показываем причину в статусе.
        AppState.syncStatus = "Ошибка БД: ${e.message ?: e::class.simpleName}"
    } finally {
        endTransaction()
    }
}

// ---------------------------------------------------------------------------
// Activity.
// ---------------------------------------------------------------------------
class MainActivity : ComponentActivity() {
    private val appScope = CoroutineScope(Dispatchers.IO + SupervisorJob())


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SecureStore.init(this)
        val savedUrl = SecureStore.url()?.takeIf { it.isNotBlank() }
        AppState.pcUrl = savedUrl ?: AppState.pcUrl
        AppState.token = SecureStore.token()?.takeIf { it.isNotBlank() } ?: AppState.token
        AppState.sessionId = SecureStore.session() ?: ""
        // Автопоиск заменяет принудительный QR-сканер при первом запуске.
        AppState.needQrSetup = false

        val truthPath = getDatabasePath("tasktrek_phone_truth.db").absolutePath
        val truth = SQLiteDatabase.openDatabase(truthPath, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY)
        truth.migrateTrek1()
        truth.enableTrekWal()
        AppState.truth = truth
        AppState.scope = appScope
        AppState.hook = startPhoneSyncServer(truth, 8080) { AppState.token }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1002)
        }
        // Инициализируем планировщик точного будильника для ближайшего напоминания
        val scheduler = ReminderScheduler(this)
        AppState.reminderScheduler = scheduler
        appScope.launch {
            scheduler.scheduleNextReminder("guest")
            // Периодическая проверка: подстраховка для OEM-прошивок, которые
            // не honor точный AlarmManager или убивают приложение в Doze.
            while (isActive) {
                kotlinx.coroutines.delay(30_000L)
                scheduler.scheduleNextReminder("guest")
            }
        }
        AppState.refreshTasks()
        setContent { TasktrekApp() }
        appScope.launch {
            while (isActive) {
                AppState.startDiscovery(this@MainActivity)
                delay(60_000)
            }
        }
        intent?.data?.let { handleDeepLink(it) }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.data?.let { handleDeepLink(it) }
    }

    private fun handleDeepLink(uri: Uri) {
        val raw = if (uri.scheme == "tasktrek") uri.toString() else uri.toString()
        AppState.connectFromQr(raw)
    }

    override fun onDestroy() {
        AppState.hook?.close()
        appScope.cancel()
        super.onDestroy()
    }
}

// ---------------------------------------------------------------------------
// UI.
// ---------------------------------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasktrekApp() {
    var tab by remember { mutableIntStateOf(0) }
    var selectedProject by remember { mutableStateOf<ProjectCompact?>(null) }
    var showScanner by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var newTitle by remember { mutableStateOf("") }
    var newPriority by remember { mutableStateOf("medium") }
    var newProjectId by remember { mutableStateOf<String?>(null) }
    var newProject by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { scanError = null; showScanner = true }
        else scanError = "Разрешите камеру, чтобы сканировать QR"
    }

    LaunchedEffect(Unit) {
        if (AppState.needQrSetup) {
            AppState.needQrSetup = false
            permission.launch(Manifest.permission.CAMERA)
        }
    }

    MaterialTheme(colorScheme = TrekColors) {
        Scaffold(
            topBar = {
                Column(Modifier.background(TrekPanel)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("TaskTrek", color = TrekText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.background(TrekElev, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                            Text("телефон", color = TrekDim, fontSize = 9.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { permission.launch(Manifest.permission.CAMERA) }) {
                            Icon(Icons.Default.QrCode, "Сканировать QR", tint = TrekDim)
                        }
                        IconButton(onClick = { AppState.startDiscovery(context) }) {
                            Icon(Icons.Default.Sync, "Найти ПК и синхронизировать", tint = TrekAccent)
                        }
                    }
                    Text(
                        AppState.syncStatus.take(60), color = TrekDim, fontSize = 10.sp,
                        modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
                    )
                }
            },
            bottomBar = {
                if (selectedProject == null) NavigationBar(containerColor = TrekPanel, contentColor = TrekDim) {
                    val items = listOf(
                        Triple("Сегодня", Icons.Default.Home, 0),
                        Triple("Все", Icons.Default.List, 1),
                        Triple("Поиск", Icons.Default.Search, 2),
                        Triple("Проекты", Icons.Default.Folder, 3),
                    )
                    items.forEach { (label, icon, idx) ->
                        NavigationBarItem(
                            selected = tab == idx,
                            onClick = { tab = idx as Int },
                            icon = { Icon(icon, label as String, modifier = Modifier.size(20.dp)) },
                            label = { Text(label as String, fontSize = 10.sp) },
                            colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                                selectedIconColor = TrekAccent, selectedTextColor = TrekAccent,
                                unselectedIconColor = TrekMuted, unselectedTextColor = TrekMuted,
                                indicatorColor = TrekElev,
                            ),
                        )
                    }
                }
            },
        ) { pad ->
            Box(Modifier.fillMaxSize().background(TrekBg).padding(pad)) {
                val project = selectedProject
                if (project != null) {
                    ProjectDetailScreen(
                        project = project,
                        onBack = { selectedProject = null },
                        onSave = { n, c -> AppState.updateProject(project.id, n, c); selectedProject = null },
                        onDelete = { AppState.deleteProject(project.id); selectedProject = null },
                    )
                } else when (tab) {
                    0 -> BoardScreen("Сегодня", "Задачи на сегодня и просроченные", newTitle,
                        { newTitle = it }, { if (it.isNotBlank()) { AppState.addTask(it.trim(), newProjectId, newPriority); newTitle = "" } }, query, { query = it },
                        newPriority, { p -> newPriority = p }, newProjectId, { p -> newProjectId = p }, AppState.projects)
                    1 -> BoardScreen("Все задачи", "${AppState.tasks.size} задач в кэше", newTitle,
                        { newTitle = it }, { if (it.isNotBlank()) { AppState.addTask(it.trim(), newProjectId, newPriority); newTitle = "" } }, query, { query = it },
                        newPriority, { p -> newPriority = p }, newProjectId, { p -> newProjectId = p }, AppState.projects)
                    2 -> SearchScreen(query, { query = it })
                    3 -> ProjectsScreen(newProject, { newProject = it },
                        { if (it.isNotBlank()) { AppState.addProject(it.trim()); newProject = "" } },
                        { selectedProject = it })
                }
                scanError?.let { msg ->
                    Text(msg, color = TrekRed, fontSize = 11.sp, modifier = Modifier.padding(12.dp).align(Alignment.BottomCenter))
                }
                if (showScanner) {
                    ScannerScreen(
                        onClose = { showScanner = false },
                        onResult = { raw ->
                            if (AppState.connectFromQr(raw)) {
                                showScanner = false
                                scanError = null
                            } else {
                                scanError = "QR не распознан: нужен tasktrek://sync?url=…"
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ScannerScreen(onClose: () -> Unit, onResult: (String) -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        QrScanner(onResult = onResult)
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.QrCode, "QR", tint = TrekAccent)
                Spacer(Modifier.width(8.dp))
                Text("Подключение к ПК", color = TrekText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text("Закрыть", color = TrekText, fontSize = 12.sp,
                    modifier = Modifier.clickable { onClose() }.background(TrekCard, RoundedCornerShape(8.dp)).padding(10.dp))
            }
        }
        Box(
            Modifier.size(240.dp).align(Alignment.Center)
                .border(2.dp, TrekAccent, RoundedCornerShape(16.dp)),
        )
        Text(
            "Наведи камеру на QR-код в TaskTrek на ПК",
            color = TrekText, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp)
                .background(TrekPanel, RoundedCornerShape(8.dp)).padding(12.dp),
        )
    }
}

@Composable
private fun BoardScreen(
    title: String, subtitle: String, newTitle: String, onTitle: (String) -> Unit,
    onAdd: (String) -> Unit, query: String, onQuery: (String) -> Unit,
    priority: String, onPriority: (String) -> Unit,
    projectId: String?, onProject: (String?) -> Unit,
    projects: List<ProjectCompact>,
) {
    val q = query.trim()
    val rows = AppState.tasks.filter { q.isBlank() || it.title.contains(q, ignoreCase = true) }
    val active = rows.filter { it.status != "done" }
    val done = rows.filter { it.status == "done" }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Spacer(Modifier.height(12.dp))
            Text(title, color = TrekText, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = TrekDim, fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))
            TrekTextField("Новая задача…", newTitle, onTitle, onAdd)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val prios = listOf("low", "medium", "high", "critical")
                val labels = mapOf("low" to "Низкий", "medium" to "Средний", "high" to "Высокий", "critical" to "Критичный")
                Button(onClick = { onPriority(prios[(prios.indexOf(priority) + 1) % prios.size]) },
                    colors = ButtonDefaults.buttonColors(containerColor = TrekElev),
                    shape = RoundedCornerShape(10.dp)) {
                    Text("★ ${labels[priority] ?: priority}", color = TrekText, fontSize = 12.sp)
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    val ids = listOf<String?>(null) + projects.map { it.id }
                    val cur = ids.indexOf(projectId)
                    onProject(ids[(cur + 1) % ids.size])
                }, colors = ButtonDefaults.buttonColors(containerColor = TrekElev),
                    shape = RoundedCornerShape(10.dp)) {
                    val pname = projects.find { it.id == projectId }?.name ?: "Без проекта"
                    Text("📁 $pname", color = TrekText, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(20.dp))
            SectionHeader("НЕ НАЧАТО", TrekPurple, active.size)
            Spacer(Modifier.height(8.dp))
        }
        items(active, key = { it.id }) { TaskCard(it) }
        item {
            Spacer(Modifier.height(20.dp))
            SectionHeader("ВЫПОЛНЕНО", TrekAccent, done.size)
            Spacer(Modifier.height(8.dp))
        }
        items(done, key = { it.id }) { TaskCard(it) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SearchScreen(query: String, onQuery: (String) -> Unit) {
    val rows = AppState.tasks.filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Spacer(Modifier.height(12.dp))
            Text("Поиск", color = TrekText, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Text("Найди задачу по названию", color = TrekDim, fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))
            TrekTextField("Название, проект…", query, onQuery)
            Spacer(Modifier.height(16.dp))
        }
        items(rows, key = { it.id }) { TaskCard(it) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ProjectsScreen(
    name: String, onName: (String) -> Unit, onAdd: (String) -> Unit,
    onOpen: (ProjectCompact) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
            Column {
                Text("Проекты", color = TrekText, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                Text("Папки и проекты TaskTrek", color = TrekDim, fontSize = 12.sp)
                Spacer(Modifier.height(16.dp))
                TrekTextField("Название нового проекта", name, onName, onAdd)
                Spacer(Modifier.height(20.dp))
            }
        }
        items(AppState.projects, key = { it.id }) { p ->
            val color = runCatching { Color(android.graphics.Color.parseColor(p.color)) }
                .getOrDefault(FolderColors[AppState.projects.indexOf(p).coerceAtLeast(0) % FolderColors.size])
            Column(
                Modifier.border(1.dp, TrekBorder, RoundedCornerShape(12.dp))
                    .background(TrekCard, RoundedCornerShape(12.dp)).padding(14.dp)
                    .clickable { onOpen(p) },
            ) {
                FolderBadge(color)
                Spacer(Modifier.height(14.dp))
                Text(p.name, color = TrekText, fontSize = 14.sp)
                Text("${p.count} задач", color = TrekDim, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun ProjectDetailScreen(
    project: ProjectCompact,
    onBack: () -> Unit,
    onSave: (String, String) -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember(project.id) { mutableStateOf(project.name) }
    var colorHex by remember(project.id) { mutableStateOf(project.color) }
    var taskTitle by remember { mutableStateOf("") }
    val tasks = AppState.tasks.filter { it.project == project.name }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.ArrowBack, "Назад", tint = TrekAccent,
                    modifier = Modifier.size(20.dp).clickable { onBack() },
                )
                Spacer(Modifier.width(6.dp))
                Text("Назад", color = TrekAccent, fontSize = 12.sp, modifier = Modifier.clickable { onBack() })
            }
            Spacer(Modifier.height(12.dp))
            Text("Проект", color = TrekText, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Text("Название, цвет и задачи проекта", color = TrekDim, fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))
            TrekTextField("Название проекта", name, { name = it })
            Spacer(Modifier.height(12.dp))
            Text("Цвет", color = TrekDim, fontSize = 11.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val hexes = listOf("#F5A623", "#4C9AFF", "#A98BFF", "#E8B84B")
                hexes.forEachIndexed { i, hex ->
                    val c = FolderColors[i]
                    Box(
                        Modifier.size(30.dp)
                            .background(c, androidx.compose.foundation.shape.CircleShape)
                            .then(
                                if (colorHex.equals(hex, ignoreCase = true)) Modifier.border(2.dp, TrekText, androidx.compose.foundation.shape.CircleShape)
                                else Modifier,
                            )
                            .clickable { colorHex = hex },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { if (name.isNotBlank()) onSave(name.trim(), colorHex) },
                    colors = ButtonDefaults.buttonColors(containerColor = TrekAccent, contentColor = Color.Black),
                    shape = RoundedCornerShape(10.dp),
                ) { Text("Сохранить", fontSize = 12.sp) }
                Button(
                    onClick = onDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = TrekRed.copy(alpha = 0.16f), contentColor = TrekRed),
                    shape = RoundedCornerShape(10.dp),
                ) { Text("Удалить", fontSize = 12.sp) }
            }
            Spacer(Modifier.height(24.dp))
            SectionHeader("ЗАДАЧИ ПРОЕКТА", TrekAccent, tasks.size)
            Spacer(Modifier.height(8.dp))
            TrekTextField("Задача в этом проекте…", taskTitle, { taskTitle = it }, { title ->
                if (title.isNotBlank()) { AppState.addTask(title.trim(), project.id); taskTitle = "" }
            })
            Spacer(Modifier.height(12.dp))
        }
        items(tasks, key = { it.id }) { TaskCard(it) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun TrekTextField(
    hint: String, value: String, onValue: (String) -> Unit, onSubmit: ((String) -> Unit)? = null,
) {
    TextField(
        value = value,
        onValueChange = onValue,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        singleLine = true,
        placeholder = { Text(hint, color = TrekMuted, fontSize = 13.sp) },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = TrekPanel, unfocusedContainerColor = TrekPanel,
            focusedTextColor = TrekText, unfocusedTextColor = TrekText,
            focusedIndicatorColor = TrekAccent, unfocusedIndicatorColor = TrekBorder,
            cursorColor = TrekAccent,
        ),
        trailingIcon = onSubmit?.let {
            @Composable { IconButton(onClick = { it(value) }) { Icon(Icons.Default.Add, "Добавить", tint = TrekAccent) } }
        },
    )
}

@Composable
private fun SectionHeader(title: String, color: Color, count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(color, RoundedCornerShape(4.dp)))
        Spacer(Modifier.width(8.dp))
        Text(title, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Text("$count", color = TrekDim, fontSize = 11.sp)
    }
}

@Composable
private fun FolderBadge(color: Color) {
    Box(
        Modifier.size(24.dp).background(color, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Default.Folder, "Папка", tint = Color.White, modifier = Modifier.size(13.dp)) }
}

@Composable
private fun TaskCard(row: TaskCompact) {
    val pColor = when (row.priority) {
        "high" -> TrekRed
        "low" -> TrekBlue
        else -> TrekAmber
    }
    val pLabel = when (row.priority) {
        "high" -> "Высокий"
        "low" -> "Низкий"
        else -> "Средний"
    }
    val done = row.status == "done"
    var reminderMenu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) AppState.addAttachment(context, row.id, uri, "file")
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) AppState.addAttachment(context, row.id, uri, "photo")
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .border(1.dp, TrekBorder, RoundedCornerShape(12.dp))
            .background(TrekCard, RoundedCornerShape(12.dp)).padding(13.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { AppState.toggleTask(row.id) }, modifier = Modifier.size(24.dp)) {
                Icon(
                    if (done) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    "Статус", tint = if (done) TrekAccent else TrekMuted, modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(row.title, color = if (done) TrekDim else TrekText, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Box {
                IconButton(onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Default.Image, "Фото", tint = TrekDim, modifier = Modifier.size(15.dp))
                }
            }
            Box {
                IconButton(onClick = { filePicker.launch("*/*") }, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Default.AttachFile, "Файл", tint = TrekDim, modifier = Modifier.size(15.dp))
                }
            }
            var showReminderDialog by remember { mutableStateOf(false) }
            if (showReminderDialog) {
                DateTimePickerDialog(
                    onDismissRequest = { showReminderDialog = false },
                    onDateTimeSelected = { timestamp ->
                        val minutes = ((timestamp - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1)
                        AppState.addReminder(row.id, minutes)
                        showReminderDialog = false
                    }
                )
            }
            IconButton(onClick = { showReminderDialog = true }, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Default.Notifications, "Напоминание", tint = TrekDim, modifier = Modifier.size(15.dp))
            }
            IconButton(onClick = { AppState.deleteTask(row.id) }, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Default.Delete, "Удалить", tint = TrekDim, modifier = Modifier.size(15.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (row.due > 0) {
                val text = java.time.Instant.ofEpochMilli(row.due)
                    .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))
                Chip(text, TrekBlue.copy(alpha = 0.15f), TrekBlue)
            }
            Chip(pLabel, pColor.copy(alpha = 0.15f), pColor)
            if (row.project.isNotBlank()) Chip(row.project, TrekPurple.copy(alpha = 0.14f), TrekPurple)
            AppState.attachments.filter { it.taskId == row.id }.forEach { a ->
                Row(
                    Modifier.background(TrekBlue.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                        .clickable { AppState.openAttachment(context, a) }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.AttachFile, "Файл", tint = TrekBlue, modifier = Modifier.size(11.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(a.name.take(18), color = TrekBlue, fontSize = 10.sp)
                    Spacer(Modifier.width(3.dp))
                    Icon(Icons.Default.Close, "Открепить", tint = TrekBlue,
                        modifier = Modifier.size(11.dp).clickable { AppState.removeAttachment(a.id) })
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = if (done) 1f else 0.35f,
            modifier = Modifier.fillMaxWidth().height(3.dp),
            color = if (done) TrekAccent else pColor,
            trackColor = pColor.copy(alpha = 0.15f),
        )
    }
}

@Composable
private fun Chip(text: String, bg: Color, fg: Color) {
    Box(Modifier.background(bg, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(text, color = fg, fontSize = 10.sp)
    }
}
