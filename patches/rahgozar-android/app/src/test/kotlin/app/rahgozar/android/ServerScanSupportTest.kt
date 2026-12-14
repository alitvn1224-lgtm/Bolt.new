package app.rahgozar.android

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerScanSupportTest {
    @Test
    fun parsesAndDeduplicatesRawVlessLinesAndSkipsXhttp() {
        val first = "vless://11111111-1111-1111-1111-111111111111@example.com:443?security=tls"
        val body = """
            # subscription
            $first
            $first
            vless://22222222-2222-2222-2222-222222222222@xhttp.example:443?type=xhttp
            vmess://ignored
        """.trimIndent()

        assertEquals(listOf(first), ServerScanSupport.parseCandidates(body))
    }

    @Test
    fun decodesBase64Subscription() {
        val link = "vless://11111111-1111-1111-1111-111111111111@example.com:443?security=tls"
        val encoded = Base64.getEncoder().encodeToString(link.toByteArray(Charsets.UTF_8))

        assertEquals(listOf(link), ServerScanSupport.parseCandidates(encoded))
    }

    @Test
    fun parsesIpv4HostnameAndIpv6Endpoints() {
        val ipv4 = "vless://id@edge.example.net:8443?security=tls"
        val ipv6 = "vless://id@[2001:db8::1]:443?security=reality&pbk=testPublicKey&sid=abcd"

        assertEquals("edge.example.net", ServerScanSupport.host(ipv4))
        assertEquals(8443, ServerScanSupport.port(ipv4))
        assertEquals("2001:db8::1", ServerScanSupport.host(ipv6))
        assertEquals(443, ServerScanSupport.port(ipv6))
    }

    @Test
    fun rejectsMalformedEndpoints() {
        assertEquals("—", ServerScanSupport.host("not-a-vless-link"))
        assertEquals(-1, ServerScanSupport.port("vless://id@example.net:nope"))
        assertTrue(ServerScanSupport.parseCandidates("garbage").isEmpty())
    }
    @Test
    fun keepsUpToFiveHundredCandidatesPerFeed() {
        val body = (1..520).joinToString("\n") { index ->
            "vless://11111111-1111-1111-1111-%012d@example-%d.net:443?security=tls".format(index, index)
        }
        assertEquals(500, ServerScanSupport.parseCandidates(body).size)
    }

}
