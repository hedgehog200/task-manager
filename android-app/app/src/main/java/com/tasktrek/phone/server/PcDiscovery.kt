// Автообнаружение ПК в LAN: телефон сам ищет tasktrek-srv и получает сессию.
package com.tasktrek.phone.server

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class PcSession(
    val url: String,
    val session: String,
    val token: String,
    val name: String,
    val port: Int,
)

object PcDiscovery {
    private fun hostOf(url: String?): String? = url?.let {
        runCatching { Uri.parse(it).host }.getOrNull()?.takeIf { h -> h.isNotBlank() }
    }

    private fun gateway(context: Context): String? = try {
        val wifi = context.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val g = wifi.dhcpInfo.gateway
        if (g == 0) null
        else "${g and 0xff}.${(g shr 8) and 0xff}.${(g shr 16) and 0xff}.${(g shr 24) and 0xff}"
    } catch (_: Exception) { null }

    /** Кандидаты: сохранённый адрес, хост эмулятора, шлюз и его подсеть. */
    fun candidates(context: Context, savedUrl: String?): List<String> {
        val out = LinkedHashSet<String>()
        hostOf(savedUrl)?.let { out.add(it) }
        out.add("10.0.2.2") // host loopback в Android-эмуляторе
        val gw = gateway(context)
        if (gw != null) {
            out.add(gw)
            val parts = gw.split('.')
            if (parts.size == 4) {
                val base = parts.take(3).joinToString(".")
                (1..60).forEach { out.add("$base.$it") }
            }
        } else {
            listOf("192.168.1.1", "192.168.0.1").forEach { gwDefault ->
                out.add(gwDefault)
                val base = gwDefault.substringBeforeLast('.')
                (1..30).forEach { out.add("$base.$it") }
            }
        }
        return out.toList()
    }

    private suspend fun probe(client: HttpClient, host: String): PcSession? = try {
        val text = client.get("http://$host:8080/api/discover") {
            header("Connection", "close")
        }.bodyAsText()
        val o = JSONObject(text)
        val name = o.optString("name", "")
        if (!name.startsWith("tasktrek", ignoreCase = true)) null
        else PcSession(
            // Всегда используем хост, который реально ответил: сервер может
            // рекламировать виртуальный адаптер (VPN/эмулятор), недоступный телефону.
            url = "http://$host:${o.optInt("port", 8080)}",
            session = o.optString("session", ""),
            token = o.optString("token", ""),
            name = name,
            port = o.optInt("port", 8080),
        )
    } catch (e: Exception) {
        android.util.Log.w("TaskTrekDiscovery", "probe $host failed: ${e::class.simpleName}: ${e.message}")
        null
    }

    /** Быстрая проверка конкретного адреса (например, сохранённого из QR). */
    suspend fun fetch(url: String): PcSession? = withContext(Dispatchers.IO) {
        val client = client()
        try { probe(client, hostOf(url) ?: url) } finally { client.close() }
    }

    /** Параллельный поиск: первый ответивший tasktrek-srv побеждает. */
    suspend fun find(context: Context, savedUrl: String?): PcSession? = withContext(Dispatchers.IO) {
        val client = client()
        val limit = Semaphore(4)
        val result = CompletableDeferred<PcSession>()
        val jobs = mutableListOf<Job>()
        val searchScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            candidates(context, savedUrl).forEach { host ->
                jobs += searchScope.launch {
                    limit.withPermit {
                        runCatching { probe(client, host) }.getOrNull()?.let { result.complete(it) }
                    }
                }
            }
            withTimeout(7000) { result.await() }
            if (result.isCompleted) result.getCompleted() else null
        } catch (_: TimeoutCancellationException) {
            null
        } catch (_: Exception) {
            null
        } finally {
            jobs.forEach { it.cancel() }
            searchScope.cancel()
            runCatching { client.close() }
        }
    }

    private fun client(): HttpClient = HttpClient(CIO) {
        install(HttpTimeout) {
            connectTimeoutMillis = 1500
            requestTimeoutMillis = 2500
            socketTimeoutMillis = 2500
        }
    }
}
