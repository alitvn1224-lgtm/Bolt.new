package app.rahgozar.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SingBoxDnsConfigTest {
    @Test
    fun usesSingBox114DnsServerSchemaAndEncryptedProxyDetour() {
        val config = SingBoxDnsConfig.build()
        val servers = config.getJSONArray("servers")
        assertEquals(2, servers.length())

        val bootstrap = servers.getJSONObject(0)
        assertEquals("local", bootstrap.getString("type"))
        assertEquals("dns-bootstrap", bootstrap.getString("tag"))

        val encrypted = servers.getJSONObject(1)
        assertEquals("https", encrypted.getString("type"))
        assertEquals("dns-remote", encrypted.getString("tag"))
        assertEquals("1.1.1.1", encrypted.getString("server"))
        assertEquals(443, encrypted.getInt("server_port"))
        assertEquals("/dns-query", encrypted.getString("path"))
        assertEquals("proxy", encrypted.getString("detour"))
        assertEquals(
            "cloudflare-dns.com",
            encrypted.getJSONObject("tls").getString("server_name")
        )
        assertTrue(encrypted.getJSONObject("tls").getBoolean("enabled"))

        assertEquals("dns-remote", config.getString("final"))
        assertEquals("5s", config.getString("timeout"))
        assertFalse(encrypted.has("address"))
    }
}
