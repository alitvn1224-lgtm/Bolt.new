package app.rahgozar.android

import org.json.JSONArray
import org.json.JSONObject

/**
 * sing-box 1.14+ DNS configuration.
 *
 * The local resolver is used only to bootstrap domain-based proxy endpoints,
 * avoiding a DNS-over-proxy circular dependency. Ordinary DNS requests use
 * authenticated DoH through the active proxy outbound.
 */
internal object SingBoxDnsConfig {
    fun build(): JSONObject {
        val bootstrap = JSONObject()
            .put("type", "local")
            .put("tag", "dns-bootstrap")

        val encrypted = JSONObject()
            .put("type", "https")
            .put("tag", "dns-remote")
            .put("server", "1.1.1.1")
            .put("server_port", 443)
            .put("path", "/dns-query")
            .put(
                "tls",
                JSONObject()
                    .put("enabled", true)
                    .put("server_name", "cloudflare-dns.com")
            )
            .put("detour", "proxy")

        return JSONObject()
            .put("servers", JSONArray().put(bootstrap).put(encrypted))
            .put("final", "dns-remote")
            .put("timeout", "5s")
            .put("cache_capacity", 4096)
    }
}
