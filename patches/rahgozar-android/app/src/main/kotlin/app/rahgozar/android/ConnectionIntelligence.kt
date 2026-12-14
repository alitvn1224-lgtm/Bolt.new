package app.rahgozar.android

import java.util.LinkedHashMap
import kotlin.math.min

/**
 * Runtime health model shared by the foreground activity and VPN service.
 * Keys are endpoint-based so rotating credentials for the same host does not
 * erase a server's recent failure history.
 */
internal data class ServerHealth(
    val successes: Int = 0,
    val consecutiveFailures: Int = 0,
    val lastSuccessAtMs: Long = 0L,
    val lastFailureAtMs: Long = 0L,
    val cooldownUntilMs: Long = 0L
)

internal class ServerHealthLedger(private val capacity: Int = 256) {
    private val entries = LinkedHashMap<String, ServerHealth>(capacity, 0.75f, true)

    @Synchronized
    fun recordSuccess(
        uri: String,
        nowMs: Long = System.currentTimeMillis(),
        networkContext: String = "any"
    ) {
        val endpoint = endpointKey(uri) ?: return
        val key = scopedKey(networkContext, endpoint)
        val old = entries[key] ?: ServerHealth()
        entries[key] = old.copy(
            successes = min(20, old.successes + 1),
            consecutiveFailures = 0,
            lastSuccessAtMs = nowMs,
            cooldownUntilMs = 0L
        )
        trim()
    }

    @Synchronized
    fun recordFailure(
        uri: String,
        nowMs: Long = System.currentTimeMillis(),
        networkContext: String = "any"
    ) {
        val endpoint = endpointKey(uri) ?: return
        val key = scopedKey(networkContext, endpoint)
        val old = entries[key] ?: ServerHealth()
        val failures = min(8, old.consecutiveFailures + 1)
        val cooldown = if (failures < 2) 0L else {
            val exponent = min(4, failures - 2)
            nowMs + (15_000L shl exponent)
        }
        entries[key] = old.copy(
            consecutiveFailures = failures,
            lastFailureAtMs = nowMs,
            cooldownUntilMs = cooldown
        )
        trim()
    }

    @Synchronized
    fun snapshotAll(): Map<String, ServerHealth> = entries.toMap()

    @Synchronized
    fun snapshot(networkContext: String = "any"): Map<String, ServerHealth> {
        val context = normalizeContext(networkContext)
        val result = LinkedHashMap<String, ServerHealth>()
        // Legacy/global observations remain useful, but a network-specific
        // observation overrides them for the same endpoint.
        fun applyScope(targetScope: String) {
            entries.forEach { (storedKey, value) ->
                val separator = storedKey.indexOf('|')
                val scope = if (separator >= 0) storedKey.substring(0, separator) else "any"
                val endpoint = if (separator >= 0) storedKey.substring(separator + 1) else storedKey
                if (scope == targetScope) result[endpoint] = value
            }
        }
        applyScope("any")
        if (context != "any") applyScope(context)
        return result
    }

    @Synchronized
    fun restore(snapshot: Map<String, ServerHealth>) {
        entries.clear()
        snapshot.entries
            .sortedBy { maxOf(it.value.lastSuccessAtMs, it.value.lastFailureAtMs) }
            .takeLast(capacity)
            .forEach { (key, value) ->
                val normalized = if (key.contains('|')) key else scopedKey("any", key)
                entries[normalized] = value
            }
    }

    @Synchronized
    fun clear() = entries.clear()

    private fun scopedKey(networkContext: String, endpoint: String): String =
        "${normalizeContext(networkContext)}|$endpoint"

    private fun normalizeContext(value: String): String =
        value.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '-' }
            .take(24).ifBlank { "unknown" }

    private fun trim() {
        while (entries.size > capacity) {
            val iterator = entries.entries.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            } else break
        }
    }

    companion object {
        fun endpointKey(uri: String): String? {
            val host = ServerScanSupport.host(uri)
            val port = ServerScanSupport.port(uri)
            if (host == "—" || port !in 1..65535) return null
            return "${host.lowercase()}:$port"
        }
    }
}

internal object ServerHealthRegistry {
    val ledger = ServerHealthLedger()
}

/**
 * Multi-signal ranking. TCP reachability is intentionally only a weak signal:
 * a reachable port does not prove a proxy handshake, and a filtered TCP probe
 * must not permanently discard a server that may work through another path.
 */
internal object AdaptiveConnectionPlanner {
    fun rank(
        candidates: List<String>,
        tcpLatencyMs: Map<String, Long>,
        health: Map<String, ServerHealth>,
        selectedUri: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> = EvidenceAdaptiveRoutePlanner.rank(
        candidates = candidates,
        tcpLatencyMs = tcpLatencyMs,
        health = health,
        selectedUri = selectedUri,
        nowMs = nowMs
    )
}

/** Bounded exponential retry with caller-supplied entropy for deterministic tests. */
internal object RetryBackoff {
    fun delayMs(
        attempt: Int,
        baseDelayMs: Long = 500L,
        maxDelayMs: Long = 20_000L,
        jitterRatio: Double = 0.20,
        jitterUnit: Double = 0.5
    ): Long {
        val safeAttempt = attempt.coerceIn(0, 20)
        val exponent = 1L shl min(20, safeAttempt)
        val raw = min(maxDelayMs, baseDelayMs * exponent)
        val jitter = jitterRatio.coerceIn(0.0, 0.8)
        val unit = jitterUnit.coerceIn(0.0, 1.0)
        val factor = 1.0 + ((unit * 2.0) - 1.0) * jitter
        return (raw * factor).toLong().coerceIn(0L, maxDelayMs)
    }
}

/**
 * Stage-aware HTTPS tunnel probe. Each socket is intentionally not protected:
 * it follows the Android VPN route and therefore tests the tunnel itself.
 */
internal object TunnelHealthProbe {
    fun diagnose(timeoutMs: Int = 6_000): NetworkDiagnosis =
        NetworkPathProbe.diagnose(timeoutMs)

    fun verify(timeoutMs: Int = 6_000): Boolean = diagnose(timeoutMs).healthy
}
