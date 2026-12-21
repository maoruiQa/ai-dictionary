package dev.aidict.model

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalAddressTest {
    @Test
    fun lanAddresses() {
        listOf("10.0.2.2", "192.168.1.2", "172.16.0.1", "172.31.255.1", "169.254.1.1", "nas", "ollama.local",
            "router.lan", "[fd12::1]", "fe80::1", "box.home.arpa").forEach { assertTrue(LocalAddress.isLan(it), it) }
    }

    @Test
    fun publicAndLoopback() {
        listOf("8.8.8.8", "172.32.0.1", "github.com", "hf-mirror.com", "192.169.1.1", "2001:db8::1", "localhost", "127.0.0.1", "::1")
            .forEach { assertFalse(LocalAddress.isLan(it), it) }
        listOf("localhost", "127.0.0.1", "[::1]").forEach { assertTrue(LocalAddress.isLocalOrLoopback(it), it) }
        assertFalse(LocalAddress.isLocalOrLoopback("api.anthropic.com"))
    }

    @Test
    fun urls() {
        assertTrue(LocalAddress.isLanUrl("http://10.0.2.2:8765/packs.json"))
        assertTrue(LocalAddress.isLanUrl("http://192.168.1.2:11434/v1"))
        assertTrue(LocalAddress.isLanUrl("http://nas:8080/{url}"))
        assertFalse(LocalAddress.isLanUrl("https://ghfast.top/{url}"))
        assertFalse(LocalAddress.isLanUrl("http://127.0.0.1:8765/packs.json"))
        assertFalse(LocalAddress.isLanUrl("not a url"))
    }
}
