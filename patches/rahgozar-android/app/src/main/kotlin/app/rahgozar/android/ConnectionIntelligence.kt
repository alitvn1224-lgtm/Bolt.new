package app.rahgozar.android

import java.net.HttpURLConnection
import java.net.URL
import java.util.LinkedHashMap
import kotlin.math.max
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
    fun recordSuccess(uri: String, nowMs: Long = System.currentTimeMillis()) {
        val key = endpointKey(uri) ?: return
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
    fun recordFailure(uri: String, nowMs: Long = System.currentTimeMillis()) {
        val key = endpointKey(uri) ?: return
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
    fun snapshot(): Map<String, ServerHealth> = entries.toMap()

    @Synchronized
    fun restore(snapshot: Map<String, ServerHealth>) {
        entries.clear()
        snapshot.entries
            .sortedBy { maxOf(it.value.lastSuccessAtMs, it.value.lastFailureAtMs) }
            .takeLast(capacity)
            .forEach { (key, value) -> entries[key] = value }
    }

    @Synchronized
    fun clear() = entries.clear()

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
    ): List<String> {
        data class Scored(val uri: String, val hostKey: String, val score: Double, val index: Int)

        val unique = candidates.distinct()
        val scored = unique.mapIndexed { index, uri ->
            val key = ServerHealthLedger.endpointKey(uri)
            val state = key?.let { health[it] } ?: ServerHealth()
            val latency = tcpLatencyMs[uri]
            var score = 50.0

            // RTT has a capped influence; protocol-level success matters more.
            if (latency != null) score += 18.0 - min(3_000L, max(0L, latency)) / 200.0

            if (state.lastSuccessAtMs > 0L) {
                val age = max(0L, nowMs - state.lastSuccessAtMs)
                val freshness = (1.0 - age.toDouble() / (6.0 * 60 * 60 * 1000)).coerceIn(0.0, 1.0)
                score += 24.0 * freshness
            }

            if (state.consecutiveFailures > 0) {
                val failureAge = max(0L, nowMs - state.lastFailureAtMs)
                val decay = (1.0 - failureAge.toDouble() / (30.0 * 60 * 1000)).coerceIn(0.15, 1.0)
                score -= min(44.0, state.consecutiveFailures * 11.0) * decay
            }

            if (state.cooldownUntilMs > nowMs) score -= 90.0
            if (uri == selectedUri) score += 12.0

            // Stable sub-point tie-break prevents needless reshuffling.
            val tieBreak = ((uri.hashCode().toLong() and 0x7fffffffL) % 997L) / 9970.0
            Scored(uri, key ?: "unknown:$index", score + tieBreak, index)
        }.toMutableList()

        // Prefer endpoint diversity when scores are close; one blocked host
        // should not consume the entire first batch of connection attempts.
        val result = ArrayList<String>(scored.size)
        var previousHost: String? = null
        while (scored.isNotEmpty()) {
            val bestScore = scored.maxOf { it.score }
            val best = if (previousHost == null) {
                scored.maxByOrNull { it.score }
            } else {
                scored.filter { it.hostKey != previousHost && it.score >= bestScore - 12.0 }
                    .maxByOrNull { it.score } ?: scored.maxByOrNull { it.score }
            } ?: break
            result.add(best.uri)
            previousHost = best.hostKey
            scored.remove(best)
        }
        return result
    }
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
 * Independent HTTPS canaries reduce false negatives caused by a single blocked
 * test domain. A 200 response is accepted only for Cloudflare's trace endpoint
 * and only when its body contains the expected trace fields.
 */
internal object TunnelHealthProbe {
    private data class Canary(val url: String, val expectedCode: Int, val bodyMarker: String? = null)

    private val canaries = listOf(
        Canary("https://www.gstatic.com/generate_204", 204),
        Canary("https://cp.cloudflare.com/generate_204", 204),
        Canary("https://www.cloudflare.com/cdn-cgi/trace", 200, "ip=")
    )

    fun verify(timeoutMs: Int = 2_200): Boolean {
        for (canary in canaries) {
            var connection: HttpURLConnection? = null
            try {
                connection = URL(canary.url).openConnection() as HttpURLConnection
                connection.connectTimeout = timeoutMs
                connection.readTimeout = timeoutMs
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.setRequestProperty("Cache-Control", "no-cache")
                connection.setRequestProperty("User-Agent", "Rahgozar-Health/1")
                connection.connect()
                if (connection.responseCode != canary.expectedCode) continue
                if (canary.bodyMarker == null) return true
                val body = connection.inputStream.bufferedReader().use { it.readText().take(4096) }
                if (body.contains(canary.bodyMarker)) return true
            } catch (_: Exception) {
                // Try an independent canary before declaring the tunnel unhealthy.
            } finally {
                connection?.disconnect()
            }
        }
        return false
    }
}
