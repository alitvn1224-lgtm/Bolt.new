package app.rahgozar.android

import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Pure parsing helpers for public VLESS subscription feeds.
 * Kept independent of Android APIs so parsing can be covered by JVM unit tests.
 */
internal object ServerScanSupport {
    fun parseCandidates(body: String): List<String> {
        val raw = body.trim()
        val decoded = if (raw.contains("vless://", ignoreCase = true)) {
            raw
        } else {
            runCatching {
                String(Base64.getMimeDecoder().decode(raw), StandardCharsets.UTF_8)
            }.getOrDefault(raw)
        }
        return decoded.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("vless://", ignoreCase = true) }
            .filter { it.contains("@") }
            .filterNot { it.contains("type=xhttp", ignoreCase = true) }
            .distinct()
            .take(40)
            .toList()
    }

    fun host(uri: String): String {
        val endpoint = endpoint(uri) ?: return "—"
        return if (endpoint.startsWith("[")) {
            endpoint.substringAfter("[").substringBefore("]")
        } else {
            endpoint.substringBeforeLast(":", "")
        }.ifBlank { "—" }
    }

    fun port(uri: String): Int {
        val endpoint = endpoint(uri) ?: return -1
        val rawPort = if (endpoint.startsWith("[")) {
            endpoint.substringAfter("]:", "")
        } else {
            endpoint.substringAfterLast(":", "")
        }.substringBefore("/")
        return rawPort.toIntOrNull()?.takeIf { it in 1..65535 } ?: -1
    }

    private fun endpoint(uri: String): String? {
        if (!uri.startsWith("vless://", ignoreCase = true)) return null
        val withoutFragment = uri.substringAfter("://").substringBefore("#")
        val authority = withoutFragment.substringAfter("@", "")
        if (authority.isBlank()) return null
        val value = authority.substringBefore("?").substringBefore("/")
        return value.takeIf { it.isNotBlank() }
    }
}
