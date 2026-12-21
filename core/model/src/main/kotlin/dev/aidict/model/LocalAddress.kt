package dev.aidict.model

import java.net.URI

/**
 * 判断主机是否在本机或局域网内（RFC 1918 私有地址、链路本地、IPv6 ULA、.local 等）。
 *
 * 两个用途：
 *  - 明文 http 只允许发往这些地址（自建镜像、局域网 Ollama / LM Studio、模拟器的 10.0.2.2），公网一律 https；
 *  - Android 17 起访问局域网需要 ACCESS_LOCAL_NETWORK 运行时权限（回环地址不需要）。
 */
object LocalAddress {
    private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home.arpa", ".internal", ".localdomain")

    fun isLoopback(host: String): Boolean {
        val h = normalize(host)
        return h == "localhost" || h.endsWith(".localhost") || h == "::1" || ipv4(h)?.first() == 127
    }

    /** 局域网地址（不含回环）。 */
    fun isLan(host: String): Boolean {
        val h = normalize(host)
        if (h.isEmpty() || isLoopback(h)) return false
        ipv4(h)?.let { (a, b) ->
            return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254)
        }
        if (':' in h) {
            val first = h.substringBefore(':').toIntOrNull(16) ?: return false
            return first and 0xfe00 == 0xfc00 || first and 0xffc0 == 0xfe80  // fc00::/7 ULA、fe80::/10 链路本地
        }
        if (LOCAL_SUFFIXES.any { h.endsWith(it) }) return true
        return '.' !in h  // 单标签主机名，如 "nas"、"ollama"
    }

    fun isLocalOrLoopback(host: String): Boolean = isLoopback(host) || isLan(host)

    /** URL（或带 {url} 的镜像模板）的主机是否在局域网。 */
    fun isLanUrl(url: String): Boolean = hostOf(url)?.let(::isLan) ?: false

    fun hostOf(url: String): String? =
        runCatching { URI(url.trim().replace("{url}", "x")).host }.getOrNull()?.let(::normalize)?.takeIf { it.isNotEmpty() }

    private fun normalize(host: String) = host.trim().trim('[', ']').lowercase().trimEnd('.')

    private fun ipv4(h: String): List<Int>? {
        val parts = h.split('.')
        if (parts.size != 4) return null
        val n = parts.map { p -> p.toIntOrNull()?.takeIf { p.isNotEmpty() && it in 0..255 } ?: return null }
        return n
    }
}
