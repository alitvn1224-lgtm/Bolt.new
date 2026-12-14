package app.rahgozar.android

/**
 * Converts a measured interference stage into profile compatibility preferences.
 *
 * This is not a port scanner or a random protocol shuffle: it ranks only
 * user-supplied profiles and changes preference according to the failure
 * signature observed on the current access path.
 */
internal object InterferenceAwareRoutePlanner {
    fun rank(
        candidates: List<String>,
        diagnosis: NetworkDiagnosis,
        failedUri: String? = null
    ): List<String> {
        val failedProfile = failedUri?.let { runCatching { ProxyProfileParser.parse(it) }.getOrNull() }
        return candidates.distinct().withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<String>> { (_, uri) ->
                    compatibilityScore(uri, diagnosis, failedProfile)
                }.thenBy { it.index }
            )
            .map { it.value }
    }

    internal fun compatibilityScore(
        uri: String,
        diagnosis: NetworkDiagnosis,
        failedProfile: ProxyProfile? = null
    ): Int {
        val profile = runCatching { ProxyProfileParser.parse(uri) }.getOrNull() ?: return 0
        var score = 0
        val failures = diagnosis.failures

        if (NetworkFailureStage.DNS_RESOLUTION in failures || NetworkFailureStage.DNS_POISONING in failures) {
            // A literal endpoint IP avoids the bootstrap DNS dependency.
            if (isIpLiteral(profile.server)) score += 60
        }

        if (NetworkFailureStage.TCP_REACHABILITY in failures) {
            // Avoid repeating the exact failed endpoint; port 443 is only a
            // small tie-breaker, never evidence that a profile will work.
            if (failedProfile?.server == profile.server && failedProfile.port == profile.port) score -= 80
            if (profile.port == 443) score += 4
        }

        if (NetworkFailureStage.TLS_HANDSHAKE in failures) {
            // Prefer a separately provisioned Reality profile and a different
            // SNI. Do not treat uTLS fingerprint labels as strong evidence:
            // sing-box itself warns that uTLS imitation can be fingerprinted.
            if (!profile.realityPublicKey.isNullOrBlank()) score += 45
            if (profile.type == "naive") score += 18
            if (failedProfile != null &&
                !profile.serverName.equals(failedProfile.serverName, ignoreCase = true)
            ) score += 12
        }

        if (NetworkFailureStage.HTTP_BLOCK_PAGE in failures) {
            if (!profile.realityPublicKey.isNullOrBlank()) score += 30
            if (profile.type == "naive") score += 35
            if (profile.type == "anytls") score += 20
            if (profile.transportType in setOf("ws", "grpc", "httpupgrade", "http")) score += 12
        } else if (NetworkFailureStage.HTTP_RESPONSE in failures) {
            if (profile.transportType in setOf("ws", "grpc", "httpupgrade", "http")) score += 8
        }

        if (NetworkFailureStage.UDP_TRANSPORT in failures) {
            val usesUdpTransport = profile.type in setOf("hysteria2", "tuic") ||
                (profile.type == "naive" && profile.naiveQuic)
            if (usesUdpTransport) score -= 55
            else score += 35
        }

        return score
    }

    private fun isIpLiteral(host: String): Boolean {
        if (host.contains(':')) return host.matches(Regex("[0-9a-fA-F:%.]+"))
        val parts = host.split('.')
        return parts.size == 4 && parts.all { part ->
            part.toIntOrNull()?.let { it in 0..255 && (part == "0" || !part.startsWith("0")) } == true
        }
    }
}
