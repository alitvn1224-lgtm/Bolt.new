package app.rahgozar.android

import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Pure parsing helpers for supported proxy subscription feeds.
 * Kept independent of Android APIs so parsing can be covered by JVM tests.
 */
internal object ServerScanSupport {
    fun parseCandidates(body: String): List<String> {
        val raw = body.trim()
        val decoded = if (containsSupportedScheme(raw)) {
            raw
        } else {
            runCatching {
                String(Base64.getMimeDecoder().decode(raw), StandardCharsets.UTF_8)
            }.getOrDefault(raw)
        }
        return decoded.lineSequence()
            .map { it.trim() }
            .filter { ProxyProfileParser.isSupportedScheme(it) }
            .filterNot { it.contains("type=xhttp", ignoreCase = true) }
            .filter { candidate -> runCatching { ProxyProfileParser.parse(candidate) }.isSuccess }
            .distinct()
            .take(500)
            .toList()
    }

    fun host(uri: String): String =
        runCatching { ProxyProfileParser.parse(uri).server }.getOrDefault("—")

    fun port(uri: String): Int =
        runCatching { ProxyProfileParser.parse(uri).port }.getOrDefault(-1)

    private fun containsSupportedScheme(value: String): Boolean =
        value.lineSequence().any { ProxyProfileParser.isSupportedScheme(it.trim()) }
}
