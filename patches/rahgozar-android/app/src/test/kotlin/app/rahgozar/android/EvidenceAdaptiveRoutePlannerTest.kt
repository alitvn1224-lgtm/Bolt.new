package app.rahgozar.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EvidenceAdaptiveRoutePlannerTest {
    private val now = 1_800_000_000_000L

    @Test
    fun freshVerifiedSuccessOutranksFastTcpOnlyCandidate() {
        val verified = "vless://id@verified.example:443"
        val fastButUnknown = "vless://id@fast.example:443"
        val key = ServerHealthLedger.endpointKey(verified)!!

        val ranked = EvidenceAdaptiveRoutePlanner.rank(
            candidates = listOf(fastButUnknown, verified),
            tcpLatencyMs = mapOf(fastButUnknown to 1L, verified to 900L),
            health = mapOf(key to ServerHealth(successes = 4, lastSuccessAtMs = now - 60_000L)),
            nowMs = now
        )

        assertEquals(verified, ranked.first())
    }

    @Test
    fun cooldownCandidateIsPushedBehindHealthyUnknownCandidate() {
        val cooling = "vless://id@cooling.example:443"
        val unknown = "vless://id@unknown.example:443"
        val key = ServerHealthLedger.endpointKey(cooling)!!

        val ranked = EvidenceAdaptiveRoutePlanner.rank(
            candidates = listOf(cooling, unknown),
            tcpLatencyMs = mapOf(cooling to 5L, unknown to 500L),
            health = mapOf(key to ServerHealth(
                consecutiveFailures = 4,
                lastFailureAtMs = now,
                cooldownUntilMs = now + 60_000L
            )),
            nowMs = now
        )

        assertEquals(unknown, ranked.first())
    }

    @Test
    fun unknownCandidatesRemainEligibleForExploration() {
        val first = "vless://id@one.example:443"
        val second = "trojan://pw@two.example:443"

        val ranked = EvidenceAdaptiveRoutePlanner.rank(
            candidates = listOf(first, second),
            tcpLatencyMs = emptyMap(),
            health = emptyMap(),
            nowMs = now
        )

        assertEquals(2, ranked.size)
        assertTrue(ranked.containsAll(listOf(first, second)))
    }

    @Test
    fun negativeUnmeasuredSentinelDoesNotReceiveTcpLatencyBonus() {
        val uri = "hysteria2://secret@udp.example:443"
        val withoutMeasurement = EvidenceAdaptiveRoutePlanner.score(
            uri, null, emptyMap(), null, now
        )
        val unmeasuredSentinel = EvidenceAdaptiveRoutePlanner.score(
            uri, -1L, emptyMap(), null, now
        )

        assertEquals(withoutMeasurement.value, unmeasuredSentinel.value, 0.000001)
    }

    @Test
    fun closeScoresPreferDifferentEndpointAndTransportFamily() {
        val tcp = "vless://id@one.example:443"
        val udp = "hysteria2://pw@two.example:443"
        val otherTcp = "trojan://pw@three.example:443"

        val ranked = EvidenceAdaptiveRoutePlanner.rank(
            candidates = listOf(tcp, otherTcp, udp),
            tcpLatencyMs = emptyMap(),
            health = emptyMap(),
            nowMs = now
        )

        val firstFamily = if (ranked[0].startsWith("hysteria2://")) "udp" else "tcp"
        val secondFamily = if (ranked[1].startsWith("hysteria2://")) "udp" else "tcp"
        assertTrue(firstFamily != secondFamily)
        assertEquals(3, ranked.distinct().size)
    }
}
