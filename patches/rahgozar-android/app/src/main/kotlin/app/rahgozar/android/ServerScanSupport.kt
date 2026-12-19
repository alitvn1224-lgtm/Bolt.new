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
            .map { normalizeCandidate(it.trim()) }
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

    /**
     * Some subscription harvesters HTML-escape query separators and publish
     * VLESS Reality URIs under an "ss://" label. Normalize only the unambiguous
     * Reality signature (encryption=none + pbk) so genuine Shadowsocks links
     * continue through the standard parser unchanged.
     */
    internal fun normalizeCandidate(value: String): String {
        val decoded = value
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&#38;", "&", ignoreCase = true)
        val lower = decoded.lowercase()
        return if (lower.startsWith("ss://") &&
            lower.contains("security=reality") &&
            lower.contains("encryption=none") &&
            Regex("""(?:[?&])pbk=""", RegexOption.IGNORE_CASE).containsMatchIn(decoded)
        ) {
            "vless://" + decoded.substringAfter("://")
        } else decoded
    }

    private fun containsSupportedScheme(value: String): Boolean =
        value.lineSequence().any { ProxyProfileParser.isSupportedScheme(it.trim()) }
}
