package com.autovisit.pro.engine

import com.autovisit.pro.data.ProxyEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64

data class ProxyCheckResult(
    val proxy: ProxyEntity,
    val alive: Boolean,
    val latencyMs: Long,
    val detail: String
)

object ProxyHealthChecker {

    suspend fun checkProxy(proxy: ProxyEntity, timeoutMs: Int = 5000): ProxyCheckResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            try {
                Socket().use { socket ->
                    socket.soTimeout = timeoutMs
                    socket.connect(InetSocketAddress(proxy.host, proxy.port), timeoutMs)

                    if (proxy.scheme.equals("http", true) || proxy.scheme.equals("https", true)) {
                        val out = PrintWriter(socket.getOutputStream(), true)
                        val authHeader = if (!proxy.username.isNullOrBlank() && !proxy.password.isNullOrBlank()) {
                            val token = Base64.getEncoder()
                                .encodeToString("${proxy.username}:${proxy.password}".toByteArray())
                            "Proxy-Authorization: Basic $token\r\n"
                        } else ""

                        out.print(
                            "CONNECT example.com:443 HTTP/1.1\r\n" +
                                "Host: example.com:443\r\n" +
                                authHeader +
                                "\r\n"
                        )
                        out.flush()

                        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                        val statusLine = reader.readLine() ?: ""
                        val latency = System.currentTimeMillis() - start

                        val ok = statusLine.contains("200")
                        return@withContext ProxyCheckResult(
                            proxy = proxy,
                            alive = ok,
                            latencyMs = latency,
                            detail = statusLine.ifBlank { "No HTTP response" }
                        )
                    }

                    val latency = System.currentTimeMillis() - start
                    ProxyCheckResult(
                        proxy = proxy,
                        alive = true,
                        latencyMs = latency,
                        detail = "TCP open (${proxy.scheme})"
                    )
                }
            } catch (e: Exception) {
                val latency = System.currentTimeMillis() - start
                ProxyCheckResult(
                    proxy = proxy,
                    alive = false,
                    latencyMs = latency,
                    detail = e.message ?: "Connection failed"
                )
            }
        }

    suspend fun filterAliveProxies(proxies: List<ProxyEntity>): Pair<List<ProxyEntity>, String> {
        if (proxies.isEmpty()) return emptyList<ProxyEntity>() to "No proxies to test"
        val results = proxies.map { checkProxy(it) }
        val alive = results.filter { it.alive }.map { it.proxy }
        val summary = "Alive: ${alive.size}/${proxies.size}"
        return alive to summary
    }
}
