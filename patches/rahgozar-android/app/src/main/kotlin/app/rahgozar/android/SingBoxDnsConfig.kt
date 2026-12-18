package app.rahgozar.android

import org.json.JSONArray
import org.json.JSONObject

internal data class SingBoxDnsServer(
    val type: String,
    val tag: String,
    val server: String? = null,
    val serverPort: Int? = null,
    val path: String? = null,
    val tlsServerName: String? = null,
    val detour: String? = null
)

internal data class SingBoxDnsSettings(
    val servers: List<SingBoxDnsServer>,
    val final: String,
    val timeout: String,
    val cacheCapacity: Int
)

/**
 * sing-box 1.14+ DNS configuration.
 * Local DNS is only for proxy-endpoint bootstrap; ordinary DNS uses DoH via
 * the proxy to avoid exposing application DNS requests to the access network.
 */
internal object SingBoxDnsConfig {
    fun settings() = SingBoxDnsSettings(
        servers = listOf(
            SingBoxDnsServer(type = "local", tag = "dns-bootstrap"),
            SingBoxDnsServer(
                type = "https",
                tag = "dns-remote",
                server = "1.1.1.1",
                serverPort = 443,
                path = "/dns-query",
                tlsServerName = "cloudflare-dns.com",
                detour = "proxy"
            )
        ),
        final = "dns-remote",
        timeout = "5s",
        cacheCapacity = 4096
    )

    fun build(): JSONObject {
        val config = settings()
        val servers = JSONArray()
        config.servers.forEach { server ->
            servers.put(JSONObject().apply {
                put("type", server.type)
                put("tag", server.tag)
                server.server?.let { put("server", it) }
                server.serverPort?.let { put("server_port", it) }
                server.path?.let { put("path", it) }
                server.tlsServerName?.let {
                    put("tls", JSONObject().put("enabled", true).put("server_name", it))
                }
                server.detour?.let { put("detour", it) }
            })
        }
        return JSONObject()
            .put("servers", servers)
            .put("final", config.final)
            .put("timeout", config.timeout)
            .put("cache_capacity", config.cacheCapacity)
    }
}
