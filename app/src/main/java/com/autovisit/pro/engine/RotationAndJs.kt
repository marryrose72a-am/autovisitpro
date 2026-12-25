package com.autovisit.pro.engine

import com.autovisit.pro.data.ProxyEntity
import com.autovisit.pro.data.UserAgentEntity

object ProxyParser {
    fun parseLines(rawText: String, defaultScheme: String = "http"): List<ProxyEntity> {
        return rawText.lines().mapNotNull { line ->
            val clean = line.trim()
            if (clean.isEmpty()) return@mapNotNull null

            val scheme = when {
                clean.startsWith("socks5://", true) -> "socks5"
                clean.startsWith("https://", true) -> "https"
                clean.startsWith("http://", true) -> "http"
                else -> defaultScheme
            }
            val body = clean.substringAfter("://", clean)
            val parts = body.split(":")
            if (parts.size < 2) return@mapNotNull null

            val host = parts[0].trim()
            val port = parts[1].trim().toIntOrNull() ?: return@mapNotNull null
            if (host.isEmpty() || port !in 1..65535) return@mapNotNull null

            val user = parts.getOrNull(2)?.takeIf { it.isNotBlank() }
            val pass = parts.getOrNull(3)?.takeIf { it.isNotBlank() }
            ProxyEntity(scheme = scheme, host = host, port = port, username = user, password = pass)
        }
    }
}

object RotationEngine {
    fun pickNextUa(list: List<UserAgentEntity>): UserAgentEntity? {
        if (list.isEmpty()) return null
        val sorted = list.sortedBy { it.lastUsedAt }
        val pool = sorted.take(maxOf(1, (sorted.size + 1) / 2))
        return pool.random()
    }

    fun pickNextProxy(list: List<ProxyEntity>): ProxyEntity? {
        if (list.isEmpty()) return null
        val sorted = list.sortedBy { it.lastUsedAt }
        val pool = sorted.take(maxOf(1, (sorted.size + 1) / 2))
        return pool.random()
    }
}

object AutomationJs {
    val safeScrollAndClickScript = """
        (function() {
            const docHeight = document.body ? document.body.scrollHeight : 1200;
            const targetY = Math.min(docHeight, window.scrollY + Math.floor(Math.random() * 600 + 250));
            window.scrollTo({ top: targetY, behavior: 'smooth' });

            setTimeout(() => {
                const candidates = Array.from(document.querySelectorAll('a[href], button'))
                    .filter(el => {
                        const r = el.getBoundingClientRect();
                        const style = window.getComputedStyle(el);
                        return r.width > 10 && r.height > 10 &&
                               r.top >= 0 && r.bottom <= window.innerHeight &&
                               style.visibility !== 'hidden' && style.display !== 'none';
                    });
                if (candidates.length > 0 && Math.random() < 0.45) {
                    const pick = candidates[Math.floor(Math.random() * candidates.length)];
                    pick.click();
                }
            }, 1200);
        })();
    """.trimIndent()
}
