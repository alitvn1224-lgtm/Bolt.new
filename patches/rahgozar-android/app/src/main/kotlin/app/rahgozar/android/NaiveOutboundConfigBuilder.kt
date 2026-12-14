package app.rahgozar.android

import org.json.JSONObject

/**
 * Builds only the Naive outbound object, isolated from Android service lifecycle
 * so its exact sing-box JSON schema can be verified in JVM unit tests.
 */
internal object NaiveOutboundConfigBuilder {
    fun build(profile: ProxyProfile): JSONObject {
        require(profile.type == "naive") { "Naive profile required" }
        require(profile.server.isNotBlank()) { "Naive server is required" }
        require(profile.port in 1..65535) { "Naive server port is invalid" }
        require(profile.tlsEnabled) { "Naive requires TLS" }

        return JSONObject().apply {
            put("type", "naive")
            put("tag", "proxy")
            put("server", profile.server)
            put("server_port", profile.port)
            put("username", profile.username.orEmpty())
            put("password", profile.password.orEmpty())
            if (profile.extraHeaders.isNotEmpty()) {
                put("extra_headers", JSONObject(profile.extraHeaders))
            }
            if (profile.naiveQuic) put("quic", true)

            // Naive's outbound TLS schema accepts server_name/certificate/
            // certificate_path/ech. TLS is implicit and must not emit the
            // generic "enabled" or unsupported TLS options here.
            put("tls", JSONObject().put("server_name", profile.serverName ?: profile.server))
        }
    }
}
