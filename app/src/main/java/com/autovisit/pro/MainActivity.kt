package com.autovisit.pro

import android.content.Intent
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.autovisit.pro.data.AppDatabase
import com.autovisit.pro.data.UserAgentEntity
import com.autovisit.pro.engine.AutomationJs
import com.autovisit.pro.engine.ProxyHealthChecker
import com.autovisit.pro.engine.ProxyParser
import com.autovisit.pro.engine.RotationEngine
import com.autovisit.pro.service.AutomationService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var webViewRef: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = AppDatabase.get(this)

        setContent {
            val uas by db.dao().observeUas().collectAsState(initial = emptyList())
            val proxies by db.dao().observeProxies().collectAsState(initial = emptyList())

            var urlInput by remember { mutableStateOf("https://example.com") }
            var uaBulkInput by remember {
                mutableStateOf(
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36\n" +
                        "Mozilla/5.0 (Linux; Android 13; SM-S918B) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36"
                )
            }
            var proxyBulkInput by remember { mutableStateOf("") }
            var schemeInput by remember { mutableStateOf("http") }
            var waitMinSec by remember { mutableStateOf("4") }
            var waitMaxSec by remember { mutableStateOf("9") }
            var running by remember { mutableStateOf(false) }
            var status by remember { mutableStateOf("Ready") }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("AutoVisit Pro", style = MaterialTheme.typography.headlineSmall)
                Text("Status: $status | UAs: ${uas.size} | Proxies: ${proxies.size}")

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Target URL") },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = uaBulkInput,
                    onValueChange = { uaBulkInput = it },
                    label = { Text("Bulk User-Agents (1 per line)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(onClick = {
                    val items = uaBulkInput.lines()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .map { UserAgentEntity(uaString = it) }
                    lifecycleScope.launch {
                        db.dao().insertUas(items)
                        status = "Saved ${items.size} UAs"
                    }
                }) {
                    Text("Save UAs to Room DB")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("http", "https", "socks5").forEach { s ->
                        FilterChip(
                            selected = schemeInput == s,
                            onClick = { schemeInput = s },
                            label = { Text(s.uppercase()) }
                        )
                    }
                }

                OutlinedTextField(
                    value = proxyBulkInput,
                    onValueChange = { proxyBulkInput = it },
                    label = { Text("Proxies (host:port:user:pass)") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val parsed = ProxyParser.parseLines(proxyBulkInput, schemeInput)
                        lifecycleScope.launch {
                            db.dao().insertProxies(parsed)
                            status = "Saved ${parsed.size} proxies"
                        }
                    }) {
                        Text("Save Proxies")
                    }

                    OutlinedButton(onClick = {
                        lifecycleScope.launch {
                            status = "Checking proxies..."
                            val list = db.dao().getEnabledProxies()
                            val (alive, summary) = ProxyHealthChecker.filterAliveProxies(list)
                            status = "$summary (checked)"
                            if (alive.isEmpty() && list.isNotEmpty()) {
                                status = "0/${list.size} alive"
                            }
                        }
                    }) {
                        Text("Health Check")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = waitMinSec,
                        onValueChange = { waitMinSec = it },
                        label = { Text("Min Wait (s)") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = waitMaxSec,
                        onValueChange = { waitMaxSec = it },
                        label = { Text("Max Wait (s)") },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !running,
                        onClick = {
                            running = true
                            startService(
                                Intent(this@MainActivity, AutomationService::class.java)
                                    .putExtra("status", "Visiting $urlInput")
                            )
                            lifecycleScope.launch {
                                val minS = waitMinSec.toIntOrNull()?.coerceAtLeast(1) ?: 4
                                val maxS = waitMaxSec.toIntOrNull()?.coerceAtLeast(minS) ?: 9
                                while (running) {
                                    val ua = RotationEngine.pickNextUa(db.dao().getEnabledUas())
                                    val proxy = RotationEngine.pickNextProxy(db.dao().getEnabledProxies())
                                    val now = System.currentTimeMillis()
                                    ua?.let { db.dao().markUaUsed(it.id, now) }
                                    proxy?.let { db.dao().markProxyUsed(it.id, now) }

                                    val proxyLabel = proxy?.let { "${it.scheme}://${it.host}:${it.port}" } ?: "DIRECT"
                                    status = "UA rotated | Proxy: $proxyLabel"

                                    webViewRef?.post {
                                        webViewRef?.settings?.userAgentString =
                                            ua?.uaString ?: webViewRef?.settings?.userAgentString
                                        webViewRef?.loadUrl(urlInput)
                                    }

                                    val waitMs = (minS..maxS).random() * 1000L
                                    delay(waitMs / 2)
                                    webViewRef?.post {
                                        webViewRef?.evaluateJavascript(AutomationJs.safeScrollAndClickScript, null)
                                    }
                                    delay(waitMs / 2)
                                }
                            }
                        }
                    ) {
                        Text("Start")
                    }

                    OutlinedButton(
                        enabled = running,
                        onClick = {
                            running = false
                            stopService(Intent(this@MainActivity, AutomationService::class.java))
                            status = "Stopped"
                        }
                    ) {
                        Text("Stop")
                    }
                }

                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = WebViewClient()
                            webViewRef = this
                        }
                    }
                )
            }
        }
    }
}
