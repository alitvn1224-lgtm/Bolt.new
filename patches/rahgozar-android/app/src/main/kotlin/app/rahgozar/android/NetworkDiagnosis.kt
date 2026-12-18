package app.rahgozar.android

/**
 * A stage-by-stage description of a connectivity experiment.
 *
 * Null means "not measured", not "blocked". In particular, UDP must never be
 * marked unavailable merely because a fire-and-forget datagram got no reply.
 */
internal data class NetworkProbeTrace(
    val dnsResolved: Boolean? = null,
    val dnsPoisoningSuspected: Boolean = false,
    val tcpConnected: Boolean? = null,
    val tlsHandshakeCompleted: Boolean? = null,
    val httpStatusCode: Int? = null,
    val httpBlockPageDetected: Boolean = false,
    val udpHandshakeCompleted: Boolean? = null
)

internal enum class NetworkFailureStage {
    DNS_RESOLUTION,
    DNS_POISONING,
    TCP_REACHABILITY,
    TLS_HANDSHAKE,
    HTTP_RESPONSE,
    HTTP_BLOCK_PAGE,
    UDP_TRANSPORT
}

internal enum class RecoveryHint {
    RETRY_DNS_WITH_ALTERNATE_RESOLVER,
    PREFER_LITERAL_IP_PROFILE,
    PREFER_TCP_BASED_PROFILE,
    TRY_DIFFERENT_TLS_COMPATIBLE_PROFILE,
    TRY_ALTERNATE_HTTP_TRANSPORT,
    ROTATE_ENDPOINT_OR_DOMAIN,
    KEEP_UDP_PROFILE_AS_UNVERIFIED
}

internal data class NetworkDiagnosis(
    val failures: Set<NetworkFailureStage>,
    val recoveryHints: List<RecoveryHint>,
    val measurementCoverage: Double,
    val verifiedHealthy: Boolean
) {
    val healthy: Boolean get() = verifiedHealthy && failures.isEmpty()
}

/**
 * Converts measured outcomes into conservative, explainable recovery hints.
 * It never treats an unmeasured stage as a failure and never assumes that a
 * single failed canary proves nationwide or ISP-wide blocking.
 */
internal object NetworkFailureClassifier {
    fun classify(trace: NetworkProbeTrace): NetworkDiagnosis {
        val failures = linkedSetOf<NetworkFailureStage>()
        val hints = linkedSetOf<RecoveryHint>()
        var measured = 0

        trace.dnsResolved?.let {
            measured++
            if (!it) {
                failures += NetworkFailureStage.DNS_RESOLUTION
                hints += RecoveryHint.RETRY_DNS_WITH_ALTERNATE_RESOLVER
            }
        }

        if (trace.dnsPoisoningSuspected) {
            failures += NetworkFailureStage.DNS_POISONING
            hints += RecoveryHint.PREFER_LITERAL_IP_PROFILE
        }

        trace.tcpConnected?.let {
            measured++
            if (!it) {
                failures += NetworkFailureStage.TCP_REACHABILITY
                hints += RecoveryHint.ROTATE_ENDPOINT_OR_DOMAIN
            }
        }

        trace.tlsHandshakeCompleted?.let {
            measured++
            if (!it) {
                failures += NetworkFailureStage.TLS_HANDSHAKE
                hints += RecoveryHint.TRY_DIFFERENT_TLS_COMPATIBLE_PROFILE
            }
        }

        trace.httpStatusCode?.let { status ->
            measured++
            if (status !in 200..399) {
                failures += NetworkFailureStage.HTTP_RESPONSE
                hints += RecoveryHint.TRY_ALTERNATE_HTTP_TRANSPORT
            }
        }

        if (trace.httpBlockPageDetected) {
            failures += NetworkFailureStage.HTTP_BLOCK_PAGE
            hints += RecoveryHint.ROTATE_ENDPOINT_OR_DOMAIN
        }

        trace.udpHandshakeCompleted?.let {
            measured++
            if (!it) {
                failures += NetworkFailureStage.UDP_TRANSPORT
                hints += RecoveryHint.PREFER_TCP_BASED_PROFILE
            }
        }

        if (trace.udpHandshakeCompleted == null && trace.tcpConnected == true) {
            hints += RecoveryHint.KEEP_UDP_PROFILE_AS_UNVERIFIED
        }

        val measurementCoverage = (measured.toDouble() / 5.0).coerceIn(0.0, 1.0)

        val verifiedHealthy = trace.dnsResolved == true &&
            trace.tcpConnected == true &&
            trace.tlsHandshakeCompleted == true &&
            trace.httpStatusCode?.let { it in 200..299 } == true &&
            !trace.httpBlockPageDetected

        return NetworkDiagnosis(failures, hints.toList(), measurementCoverage, verifiedHealthy)
    }
}

