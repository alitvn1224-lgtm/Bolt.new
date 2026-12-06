package app.rahgozar.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionIntelligenceTest {
    private val fast = "vless://11111111-1111-1111-1111-111111111111@fast.example:443?security=tls"
    private val slow = "vless://22222222-2222-2222-2222-222222222222@slow.example:443?security=tls"
    private val unknown = "vless://33333333-3333-3333-3333-333333333333@unknown.example:443?security=tls"

    @Test
    fun prefersRecentVerifiedSuccessOverSmallRttDifference() {
        val health = mapOf(
            "slow.example:443" to ServerHealth(successes = 3, lastSuccessAtMs = 90_000L)
        )
        val ranked = AdaptiveConnectionPlanner.rank(
            listOf(fast, slow),
            mapOf(fast to 80L, slow to 250L),
            health,
            nowMs = 100_000L
        )
        assertEquals(slow, ranked.first())
    }

    @Test
    fun tcpFailureDoesNotDiscardUnmeasuredCandidates() {
        val ranked = AdaptiveConnectionPlanner.rank(
            listOf(fast, unknown),
            mapOf(fast to 100L),
            emptyMap()
        )
        assertEquals(2, ranked.size)
        assertTrue(ranked.contains(unknown))
    }

    @Test
    fun spreadsAttemptsAcrossDifferentEndpointsWhenScoresAreClose() {
        val sameHostA = "vless://aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa@same.example:443?security=tls"
        val sameHostB = "vless://bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb@same.example:443?security=tls"
        val otherHost = "vless://cccccccc-cccc-cccc-cccc-cccccccccccc@other.example:443?security=tls"
        val ranked = AdaptiveConnectionPlanner.rank(
            listOf(sameHostA, sameHostB, otherHost),
            emptyMap(),
            emptyMap()
        )
        assertFalse(
            ServerHealthLedger.endpointKey(ranked[0]) ==
                ServerHealthLedger.endpointKey(ranked[1])
        )
    }

    @Test
    fun ledgerOpensCircuitAfterRepeatedFailuresAndClosesOnSuccess() {
        val ledger = ServerHealthLedger()
        ledger.recordFailure(fast, 1_000L)
        assertEquals(0L, ledger.snapshot()["fast.example:443"]!!.cooldownUntilMs)
        ledger.recordFailure(fast, 2_000L)
        assertTrue(ledger.snapshot()["fast.example:443"]!!.cooldownUntilMs > 2_000L)
        ledger.recordSuccess(fast, 3_000L)
        val state = ledger.snapshot()["fast.example:443"]!!
        assertEquals(0, state.consecutiveFailures)
        assertEquals(0L, state.cooldownUntilMs)
    }

    @Test
    fun ledgerRestoreKeepsNewestEntriesWithinCapacity() {
        val ledger = ServerHealthLedger(capacity = 2)
        ledger.restore(
            mapOf(
                "old.example:443" to ServerHealth(lastSuccessAtMs = 1L),
                "middle.example:443" to ServerHealth(lastSuccessAtMs = 2L),
                "new.example:443" to ServerHealth(lastSuccessAtMs = 3L)
            )
        )
        val snapshot = ledger.snapshot()
        assertEquals(2, snapshot.size)
        assertFalse(snapshot.containsKey("old.example:443"))
        assertTrue(snapshot.containsKey("new.example:443"))
    }

    @Test
    fun retryBackoffIsBoundedAndSupportsDeterministicJitter() {
        assertEquals(500L, RetryBackoff.delayMs(0, jitterRatio = 0.0))
        assertEquals(2_000L, RetryBackoff.delayMs(2, jitterRatio = 0.0))
        assertEquals(5_000L, RetryBackoff.delayMs(10, maxDelayMs = 5_000L, jitterRatio = 0.0))
        assertTrue(RetryBackoff.delayMs(2, jitterRatio = 0.2, jitterUnit = 1.0) > 2_000L)
    }
}
