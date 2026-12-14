package app.rahgozar.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NetworkContextLearningTest {
    @Test
    fun transportClassificationIsCoarseAndDeterministic() {
        assertEquals("wifi", NetworkContextKey.fromTransport(wifi = true, cellular = false, ethernet = false))
        assertEquals("cellular", NetworkContextKey.fromTransport(wifi = false, cellular = true, ethernet = false))
        assertEquals("ethernet", NetworkContextKey.fromTransport(wifi = false, cellular = false, ethernet = true))
        assertEquals("unknown", NetworkContextKey.fromTransport(wifi = false, cellular = false, ethernet = false))
    }

    @Test
    fun endpointFailureOnCellularDoesNotPoisonWifiRanking() {
        val uri = "vless://id@edge.example:443"
        val ledger = ServerHealthLedger()
        ledger.recordFailure(uri, nowMs = 10_000L, networkContext = "cellular")

        assertEquals(1, ledger.snapshot("cellular")[ServerHealthLedger.endpointKey(uri)]?.consecutiveFailures)
        assertEquals(null, ledger.snapshot("wifi")[ServerHealthLedger.endpointKey(uri)])
    }

    @Test
    fun successfulWifiHistoryDoesNotEraseCellularFailureHistory() {
        val uri = "trojan://pw@edge.example:443"
        val ledger = ServerHealthLedger()
        ledger.recordFailure(uri, nowMs = 10_000L, networkContext = "cellular")
        ledger.recordSuccess(uri, nowMs = 20_000L, networkContext = "wifi")

        assertEquals(1, ledger.snapshot("cellular")[ServerHealthLedger.endpointKey(uri)]?.consecutiveFailures)
        assertEquals(1, ledger.snapshot("wifi")[ServerHealthLedger.endpointKey(uri)]?.successes)
        assertNotEquals(
            ledger.snapshot("cellular")[ServerHealthLedger.endpointKey(uri)],
            ledger.snapshot("wifi")[ServerHealthLedger.endpointKey(uri)]
        )
    }

    @Test
    fun legacyGlobalHistoryRemainsAvailableAsFallback() {
        val uri = "vless://id@legacy.example:443"
        val ledger = ServerHealthLedger()
        ledger.recordSuccess(uri, nowMs = 5_000L)

        assertEquals(1, ledger.snapshot("wifi")[ServerHealthLedger.endpointKey(uri)]?.successes)
        assertEquals(1, ledger.snapshot("cellular")[ServerHealthLedger.endpointKey(uri)]?.successes)
    }
}
