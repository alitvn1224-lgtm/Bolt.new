package app.rahgozar.android

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ProxyProfileParserTest {
    @Test
    fun parsesVlessRealityWithIpv6AndTransport() {
        val uri = "vless://11111111-1111-1111-1111-111111111111@[2001:db8::1]:443?security=reality&pbk=publicKey&sid=abcd&fp=chrome&type=ws&path=%2Fedge&host=cdn.example"
        val profile = ProxyProfileParser.parse(uri + "#Server name with spaces")
        assertEquals("vless", profile.type)
        assertEquals("2001:db8::1", profile.server)
        assertEquals(443, profile.port)
        assertEquals("publicKey", profile.realityPublicKey)
        assertEquals("ws", profile.transportType)
        assertEquals("/edge", profile.transportPath)
    }

    @Test
    fun acceptsRealityWithoutOptionalShortId() {
        val profile = ProxyProfileParser.parse(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=reality&pbk=publicKey&fp=chrome"
        )
        assertEquals("publicKey", profile.realityPublicKey)
        assertEquals(null, profile.realityShortId)
    }

    @Test
    fun parsesTrojanGrpcTls() {
        val profile = ProxyProfileParser.parse("trojan://secret%3Avalue@gateway.example:443?sni=front.example&type=grpc&serviceName=tunnel")
        assertEquals("trojan", profile.type)
        assertEquals("secret:value", profile.password)
        assertEquals("front.example", profile.serverName)
        assertEquals("tunnel", profile.grpcServiceName)
        assertTrue(profile.tlsEnabled)
    }

    @Test
    fun parsesHysteria2ObfuscationAndTuicCredentials() {
        val hy2 = ProxyProfileParser.parse("hysteria2://hy-secret@edge.example:443?sni=cdn.example&obfs=salamander&obfs-password=pepper")
        assertEquals("hysteria2", hy2.type)
        assertEquals("pepper", hy2.obfsPassword)
        assertTrue(hy2.tlsEnabled)

        val tuic = ProxyProfileParser.parse("tuic://11111111-1111-1111-1111-111111111111:secret@edge2.example:443?congestion_control=bbr&udp_relay_mode=quic")
        assertEquals("tuic", tuic.type)
        assertEquals("secret", tuic.password)
        assertEquals("bbr", tuic.congestionControl)
        assertEquals("quic", tuic.udpRelayMode)
    }

    @Test
    fun parsesPublishedHysteria2Ipv6SubscriptionProfile() {
        val profile = ProxyProfileParser.parse(
            "hysteria2://dongtaiwang.com@[2001:bc8:32d7:17b::10]:22000?insecure=1&sni=www.microsoft.com"
        )
        assertEquals("hysteria2", profile.type)
        assertEquals("2001:bc8:32d7:17b::10", profile.server)
        assertEquals(22000, profile.port)
        assertEquals("dongtaiwang.com", profile.password)
        assertEquals("www.microsoft.com", profile.serverName)
        assertTrue(profile.allowInsecure)
    }

    @Test
    fun parsesSip002ShadowsocksCredentials() {
        val credentials = Base64.getEncoder().encodeToString("chacha20-ietf-poly1305:password".toByteArray())
        val profile = ProxyProfileParser.parse("ss://$credentials@ss.example:8388")
        assertEquals("shadowsocks", profile.type)
        assertEquals("ss.example", profile.server)
        assertEquals(8388, profile.port)
        assertEquals("chacha20-ietf-poly1305", profile.method)
        assertEquals("password", profile.password)
    }

    @Test
    fun rejectsUnsupportedXhttpTransportBeforeConnectionAttempt() {
        val uri = "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&type=xhttp"
        assertThrows(IllegalArgumentException::class.java) {
            ProxyProfileParser.parse(uri)
        }
    }

    @Test
    fun normalizesVmessRawNetworkToDefaultTcpTransport() {
        val json = """{"add":"edge.example","port":1270,"id":"11111111-1111-1111-1111-111111111111","net":"raw","tls":"tls"}"""
        val encoded = Base64.getEncoder().encodeToString(json.toByteArray())
        val profile = ProxyProfileParser.parse("vmess://$encoded")
        assertEquals("vmess", profile.type)
        assertEquals(null, profile.transportType)
        assertTrue(profile.tlsEnabled)
    }

    @Test
    fun rejectsVmessPortsOutsideTcpPortRange() {
        val json = """{"add":"edge.example","port":70000,"id":"11111111-1111-1111-1111-111111111111","net":"tcp"}"""
        val encoded = Base64.getEncoder().encodeToString(json.toByteArray())
        assertThrows(IllegalArgumentException::class.java) {
            ProxyProfileParser.parse("vmess://$encoded")
        }
    }

    @Test
    fun scannerAcceptsMultipleSchemesAndDeduplicates() {
        val vless = "vless://11111111-1111-1111-1111-111111111111@a.example:443?security=tls"
        val trojan = "trojan://secret@b.example:443?sni=b.example"
        val body = "# list\n$vless\n$trojan\n$vless"
        val candidates = ServerScanSupport.parseCandidates(body)
        assertEquals(2, candidates.size)
        assertTrue(candidates[0].startsWith("vless://"))
        assertTrue(candidates[1].startsWith("trojan://"))
    }
    @Test
    fun parsesAnyTlsAsNativeTlsOutboundProfile() {
        val profile = ProxyProfileParser.parse(
            "anytls://secret-password@edge.example:443?sni=cdn.example&fp=chrome"
        )
        assertEquals("anytls", profile.type)
        assertEquals("edge.example", profile.server)
        assertEquals(443, profile.port)
        assertEquals("secret-password", profile.password)
        assertTrue(profile.tlsEnabled)
        assertEquals("cdn.example", profile.serverName)
        assertEquals("chrome", profile.fingerprint)
    }
    @Test
    fun parsesNaiveHttpsCredentialsHeadersAndDefaultPort() {
        val profile = ProxyProfileParser.parse(
            "naive+https://alice:secret@edge.example/?extra-headers=X-User%3Aalice%0D%0AX-Mode%3Afast#DE"
        )
        assertEquals("naive", profile.type)
        assertEquals("edge.example", profile.server)
        assertEquals(443, profile.port)
        assertEquals("alice", profile.username)
        assertEquals("secret", profile.password)
        assertEquals("alice", profile.extraHeaders["X-User"])
        assertEquals("fast", profile.extraHeaders["X-Mode"])
        assertTrue(profile.tlsEnabled)
        assertEquals("edge.example", profile.serverName)
    }

    @Test
    fun parsesNaiveQuicAndPasswordOnlyUserInfo() {
        val profile = ProxyProfileParser.parse("naive+quic://secret@quic.example:8443")
        assertEquals("naive", profile.type)
        assertEquals(8443, profile.port)
        assertEquals("", profile.username)
        assertEquals("secret", profile.password)
        assertTrue(profile.naiveQuic)
    }

    @Test
    fun rejectsMalformedNaiveExtraHeaders() {
        assertThrows(IllegalArgumentException::class.java) {
            ProxyProfileParser.parse("naive+https://u:p@edge.example:443?extra-headers=not-a-header")
        }
    }

    @Test
    fun normalizesHtmlEscapedRealityFeedEntriesPublishedAsShadowsocks() {
        val candidate = "ss://11111111-1111-4111-8111-111111111111@edge.example:443/?type=tcp&amp;security=reality&amp;pbk=publicKey&amp;sid=abcd"
        val normalized = ServerScanSupport.normalizeCandidate(candidate)
        assertTrue(normalized.startsWith("vless://"))
        val profile = ProxyProfileParser.parse(normalized)
        assertEquals("vless", profile.type)
        assertEquals("edge.example", profile.server)
        assertEquals("publicKey", profile.realityPublicKey)
        assertEquals("abcd", profile.realityShortId)
    }

    @Test
    fun leavesGenuineShadowsocksEntriesUnchanged() {
        val candidate = "ss://YWVzLTI1Ni1nY206cGFzc3dvcmQ=@edge.example:8388"
        assertEquals(candidate, ServerScanSupport.normalizeCandidate(candidate))
        assertEquals("shadowsocks", ProxyProfileParser.parse(candidate).type)
    }
}
