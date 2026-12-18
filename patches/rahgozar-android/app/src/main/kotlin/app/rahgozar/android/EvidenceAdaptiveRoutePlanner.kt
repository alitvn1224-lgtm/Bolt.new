package app.rahgozar.android

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Evidence-first route ordering.
 *
 * A TCP connect is only a weak reachability hint. A recently verified tunnel
 * is stronger evidence, while unknown candidates retain a small exploration
 * bonus so the planner does not become permanently stuck on stale history.
 */
internal object EvidenceAdaptiveRoutePlanner {
    internal data class Score(
        val uri: String,
        val value: Double,
        val endpoint: String,
        val transportFamily: String
    )

    fun rank(
        candidates: List<String>,
        tcpLatencyMs: Map<String, Long>,
        health: Map<String, ServerHealth>,
        selectedUri: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        val scored = candidates.distinct().mapIndexed { index, uri ->
            score(uri, tcpLatencyMs[uri], health, selectedUri, nowMs, index)
        }.toMutableList()

        val ordered = ArrayList<String>(scored.size)
        var previousEndpoint: String? = null
        var previousTransport: String? = null

        while (scored.isNotEmpty()) {
            val best = scored.maxOf { it.value }
            val diversified = scored.filter { candidate ->
                candidate.value >= best - 14.0 &&
                    candidate.endpoint != previousEndpoint &&
                    candidate.transportFamily != previousTransport
            }.maxByOrNull { it.value }
                ?: scored.filter { candidate ->
                    candidate.value >= best - 8.0 && candidate.endpoint != previousEndpoint
                }.maxByOrNull { it.value }
                ?: scored.maxByOrNull { it.value }
                ?: break

            ordered += diversified.uri
            previousEndpoint = diversified.endpoint
            previousTransport = diversified.transportFamily
            scored.remove(diversified)
        }
        return ordered
    }

    internal fun score(
        uri: String,
        tcpLatencyMs: Long?,
        health: Map<String, ServerHealth>,
        selectedUri: String?,
        nowMs: Long,
        stableIndex: Int = 0
    ): Score {
        val endpoint = ServerHealthLedger.endpointKey(uri) ?: "unknown:$stableIndex"
        val state = health[endpoint]
        var value = 0.0

        if (state == null || (state.lastSuccessAtMs == 0L && state.lastFailureAtMs == 0L)) {
            // Exploration is intentional: no history is not the same as bad.
            value += 7.0
        } else {
            if (state.successes > 0 && state.lastSuccessAtMs > 0L) {
                val age = max(0L, nowMs - state.lastSuccessAtMs).toDouble()
                val freshness = exp(-age / (3.0 * 60.0 * 60.0 * 1000.0))
                value += min(24.0, state.successes * 2.4) + 22.0 * freshness
            }

            if (state.consecutiveFailures > 0 && state.lastFailureAtMs > 0L) {
                val age = max(0L, nowMs - state.lastFailureAtMs).toDouble()
                val decay = exp(-age / (25.0 * 60.0 * 1000.0))
                value -= min(40.0, state.consecutiveFailures * 10.0) * decay
            }

            if (state.cooldownUntilMs > nowMs) value -= 120.0
        }

        // TCP latency contributes at most eight points; it never proves a proxy works.
        if (tcpLatencyMs != null && tcpLatencyMs >= 0L) {
            // Negative values are reserved for unmeasured UDP profiles; they
            // must never be treated as a zero-millisecond TCP success.
            val safeLatency = tcpLatencyMs.toDouble()
            value += 8.0 / (1.0 + safeLatency / 250.0)
        }

        if (uri == selectedUri) value += 4.0

        val scheme = uri.substringBefore("://", "").lowercase()
        val family = if (scheme == "tuic" || scheme == "hysteria2" || scheme == "hy2" || scheme == "naive+quic") "udp" else "tcp"
        val tieBreak = ((uri.hashCode().toLong() and 0x7fffffffL) % 997L) / 9970.0
        return Score(uri, value + tieBreak, endpoint, family)
    }
}
