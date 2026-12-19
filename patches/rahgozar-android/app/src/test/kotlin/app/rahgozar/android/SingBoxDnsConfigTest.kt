package app.rahgozar.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SingBoxDnsConfigTest {
    @Test
    fun usesAndroidLocalBootstrapAndProxyDetouredApplicationDns() {
        val config = SingBoxDnsConfig.settings()
        assertEquals(2, config.servers.size)

        val bootstrap = config.servers[0]
        assertEquals("local", bootstrap.type)
        assertEquals("dns-bootstrap", bootstrap.tag)
        assertNull(bootstrap.server)
        assertNull(bootstrap.serverPort)
        assertNull(bootstrap.path)
        assertNull(bootstrap.tlsServerName)
        assertNull(bootstrap.detour)

        val encrypted = config.servers[1]
        assertEquals("https", encrypted.type)
        assertEquals("dns-remote", encrypted.tag)
        assertEquals("1.1.1.1", encrypted.server)
        assertEquals(443, encrypted.serverPort)
        assertEquals("/dns-query", encrypted.path)
        assertEquals("cloudflare-dns.com", encrypted.tlsServerName)
        assertEquals("proxy", encrypted.detour)

        assertEquals("dns-remote", config.final)
        assertEquals("5s", config.timeout)
        assertEquals(4096, config.cacheCapacity)
    }
}
