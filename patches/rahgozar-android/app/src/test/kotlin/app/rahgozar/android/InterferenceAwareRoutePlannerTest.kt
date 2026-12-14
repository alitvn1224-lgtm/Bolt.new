package app.rahgozar.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InterferenceAwareRoutePlannerTest {
    private fun diagnosis(stage: NetworkFailureStage) =
        NetworkDiagnosis(setOf(stage), emptyList(), 1.0, false)

    @Test
    fun dnsFailurePrefersLiteralIpEndpointToDnsDependentHostname() {
        val hostname = "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&sni=edge.example"
        val literal = "vless://11111111-1111-1111-1111-111111111111@203.0.113.8:443?security=tls&sni=edge.example"
        val ranked = InterferenceAwareRoutePlanner.rank(
            listOf(hostname, literal), diagnosis(NetworkFailureStage.DNS_RESOLUTION)
        )
        assertEquals(literal, ranked.first())
    }

    @Test
    fun tlsFailurePrefersRealityAndDifferentHandshakeProfile() {
        val ordinary = "vless://11111111-1111-1111-1111-111111111111@a.example:443?security=tls&sni=a.example"
        val reality = "vless://11111111-1111-1111-1111-111111111111@b.example:443?security=reality&sni=b.example&pbk=publickey&sid=1234"
        val ranked = InterferenceAwareRoutePlanner.rank(
            listOf(ordinary, reality), diagnosis(NetworkFailureStage.TLS_HANDSHAKE), ordinary
        )
        assertEquals(reality, ranked.first())
    }

    @Test
    fun udpFailurePrefersTcpProfilesInsteadOfRepeatingUdpFamily() {
        val udp = "hysteria2://secret@udp.example:443"
        val tcp = "trojan://secret@tcp.example:443"
        val ranked = InterferenceAwareRoutePlanner.rank(
            listOf(udp, tcp), diagnosis(NetworkFailureStage.UDP_TRANSPORT)
        )
        assertEquals(tcp, ranked.first())
    }

    @Test
    fun httpBlockSignaturePrefersProfilesWithAlternativeTransportOrReality() {
        val plain = "vless://11111111-1111-1111-1111-111111111111@plain.example:443?security=tls"
        val websocket = "vless://11111111-1111-1111-1111-111111111111@ws.example:443?security=tls&type=ws&host=front.example&path=%2Fedge"
        val ranked = InterferenceAwareRoutePlanner.rank(
            listOf(plain, websocket), diagnosis(NetworkFailureStage.HTTP_BLOCK_PAGE)
        )
        assertEquals(websocket, ranked.first())
    }

    @Test
    fun unknownEvidencePreservesUserSuppliedOrder() {
        val first = "vless://11111111-1111-1111-1111-111111111111@first.example:443"
        val second = "trojan://secret@second.example:443"
        val ranked = InterferenceAwareRoutePlanner.rank(
            listOf(first, second),
            NetworkDiagnosis(emptySet(), emptyList(), 0.0, false)
        )
        assertTrue(ranked == listOf(first, second))
    }
    @Test
    fun httpLayerInterferenceCanPreferAnyTlsWhenAProvisionedProfileExists() {
        val ordinary = "trojan://secret@plain.example:443"
        val anytls = "anytls://secret@padded.example:443?sni=cdn.example"
        val ranked = InterferenceAwareRoutePlanner.rank(
            listOf(ordinary, anytls), diagnosis(NetworkFailureStage.HTTP_BLOCK_PAGE)
        )
        assertEquals(anytls, ranked.first())
    }
    @Test
    fun tlsAndHttpInterferenceCanPreferNaiveWhenAProvisionedProfileExists() {
        val ordinary = "trojan://secret@plain.example:443"
        val naive = "naive+https://user:pass@browser-like.example:443"
        val tlsRanked = InterferenceAwareRoutePlanner.rank(
            listOf(ordinary, naive), diagnosis(NetworkFailureStage.TLS_HANDSHAKE), ordinary
        )
        assertEquals(naive, tlsRanked.first())
        val httpRanked = InterferenceAwareRoutePlanner.rank(
            listOf(ordinary, naive), diagnosis(NetworkFailureStage.HTTP_BLOCK_PAGE)
        )
        assertEquals(naive, httpRanked.first())
    }
    @Test
    fun udpFailurePenalizesNaiveQuicButKeepsNaiveHttpsPreferred() {
        val naiveQuic = "naive+quic://secret@quic.example:443"
        val naiveHttps = "naive+https://user:pass@https.example:443"
        val trojan = "trojan://secret@tcp.example:443"

        val ranked = InterferenceAwareRoutePlanner.rank(
            listOf(naiveQuic, naiveHttps, trojan),
            diagnosis(NetworkFailureStage.UDP_TRANSPORT)
        )
        assertEquals(naiveHttps, ranked.first())
        assertTrue(ranked.indexOf(naiveQuic) > ranked.indexOf(naiveHttps))
    }

}
