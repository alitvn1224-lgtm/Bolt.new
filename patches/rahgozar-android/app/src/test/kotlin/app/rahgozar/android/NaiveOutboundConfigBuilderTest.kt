package app.rahgozar.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NaiveOutboundConfigBuilderTest {
    @Test
    fun emitsDocumentedHttpsOutboundSchema() {
        val profile = ProxyProfileParser.parse(
            "naive+https://alice:secret@edge.example:443?extra-headers=X-Mode%3Afast"
        )
        val outbound = NaiveOutboundConfigBuilder.build(profile)

        assertEquals("naive", outbound.getString("type"))
        assertEquals("proxy", outbound.getString("tag"))
        assertEquals("edge.example", outbound.getString("server"))
        assertEquals(443, outbound.getInt("server_port"))
        assertEquals("alice", outbound.getString("username"))
        assertEquals("secret", outbound.getString("password"))
        assertEquals("fast", outbound.getJSONObject("extra_headers").getString("X-Mode"))
        assertFalse(outbound.has("quic"))

        val tls = outbound.getJSONObject("tls")
        assertEquals("edge.example", tls.getString("server_name"))
        assertEquals(2, tls.length())
        assertTrue(tls.getBoolean("enabled"))
        assertFalse(tls.has("insecure"))
        assertFalse(tls.has("utls"))
        assertFalse(tls.has("alpn"))
        assertFalse(tls.has("reality"))
    }

    @Test
    fun emitsQuicOnlyWhenRequestedAndKeepsTlsSchemaRestricted() {
        val profile = ProxyProfileParser.parse("naive+quic://secret@quic.example:8443")
        val outbound = NaiveOutboundConfigBuilder.build(profile)

        assertTrue(outbound.getBoolean("quic"))
        assertEquals(8443, outbound.getInt("server_port"))
        assertEquals("secret", outbound.getString("password"))
        assertEquals("quic.example", outbound.getJSONObject("tls").getString("server_name"))
        assertEquals(2, outbound.getJSONObject("tls").length())
    }

    @Test
    fun rejectsNonNaiveProfiles() {
        val profile = ProxyProfileParser.parse(
            "trojan://secret@edge.example:443"
        )
        assertThrows(IllegalArgumentException::class.java) {
            NaiveOutboundConfigBuilder.build(profile)
        }
    }
}
