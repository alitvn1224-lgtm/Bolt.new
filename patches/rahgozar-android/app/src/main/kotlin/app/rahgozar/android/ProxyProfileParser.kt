package app.rahgozar.android

import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.Base64

/**
 * Normalized import model for common sing-box URI schemes.
 * Credentials remain local and are never included in diagnostic messages.
 */
internal data class ProxyProfile(
    val type: String,
    val server: String,
    val port: Int,
    val uuid: String? = null,
    val username: String? = null,
    val password: String? = null,
    val extraHeaders: Map<String, String> = emptyMap(),
    val naiveQuic: Boolean = false,
    val method: String? = null,
    val vmessSecurity: String = "auto",
    val alterId: Int = 0,
    val tlsEnabled: Boolean = false,
    val serverName: String? = null,
    val allowInsecure: Boolean = false,
    val alpn: List<String> = emptyList(),
    val fingerprint: String? = null,
    val realityPublicKey: String? = null,
    val realityShortId: String? = null,
    val flow: String? = null,
    val transportType: String? = null,
    val transportPath: String? = null,
    val transportHost: String? = null,
    val grpcServiceName: String? = null,
    val obfsType: String? = null,
    val obfsPassword: String? = null,
    val plugin: String? = null,
    val pluginOptions: String? = null,
    val congestionControl: String? = null,
    val udpRelayMode: String? = null
)

internal object ProxyProfileParser {
    private val supported = setOf(
        "vless", "trojan", "ss", "vmess", "hysteria2", "hy2", "tuic", "anytls",
        "naive+https", "naive+quic"
    )

    fun isSupportedScheme(line: String): Boolean {
        val scheme = line.substringBefore("://", "").lowercase()
        return scheme in supported
    }

    fun parse(raw: String): ProxyProfile {
        val scheme = raw.substringBefore("://", "").lowercase()
        require(scheme in supported) { "پروتکل این لینک پشتیبانی نمی‌شود" }
        return when (scheme) {
            "vmess" -> parseVmess(raw)
            "ss" -> parseShadowsocks(raw)
            else -> parseUriProfile(raw, scheme)
        }.also(::validateTransport)
    }

    private fun validateTransport(profile: ProxyProfile) {
        val transport = profile.transportType?.lowercase()?.takeIf { it.isNotBlank() && it != "tcp" }
            ?: return
        require(profile.type in setOf("vless", "trojan", "vmess")) {
            "این پروتکل از انتقال سفارشی پشتیبانی نمی‌کند"
        }
        require(transport in setOf("ws", "grpc", "httpupgrade", "http")) {
            "انتقال $transport در این نسخه پشتیبانی نمی‌شود"
        }
    }

    private fun parseUriProfile(raw: String, scheme: String): ProxyProfile {
        val uri = URI(raw.substringBefore('#'))
        val host = uri.host?.removePrefix("[")?.removeSuffix("]")?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("آدرس سرور در لینک معتبر نیست")
        val parsedPort = uri.port
        val port = if (parsedPort == -1 && scheme.startsWith("naive+")) 443 else parsedPort
        require(port in 1..65535) { "پورت سرور در لینک معتبر نیست" }
        val userInfo = decode(uri.rawUserInfo.orEmpty())
        val params = query(uri.rawQuery)
        val userParts = userInfo.split(':', limit = 2)
        val security = params["security"]?.lowercase().orEmpty()
        val isNaive = scheme.startsWith("naive+")

        val uuid = when (scheme) {
            "vless", "tuic" -> userParts.firstOrNull()
            else -> null
        }
        val username = if (isNaive && userInfo.contains(':')) userParts.firstOrNull().orEmpty() else if (isNaive) "" else null
        val password = when (scheme) {
            "trojan", "hysteria2", "hy2", "anytls" -> userInfo
            "tuic" -> userParts.getOrNull(1)
            "naive+https", "naive+quic" -> when {
                userInfo.contains(':') -> userParts.getOrElse(1) { "" }
                userInfo.isNotBlank() -> userInfo
                else -> ""
            }
            else -> null
        }
        require(
            when (scheme) {
                "vless" -> !uuid.isNullOrBlank()
                "trojan", "hysteria2", "hy2", "anytls" -> !password.isNullOrBlank()
                "tuic" -> !uuid.isNullOrBlank() && !password.isNullOrBlank()
                "naive+https", "naive+quic" -> !host.isBlank()
                else -> false
            }
        ) { "اطلاعات احراز هویت در لینک ناقص است" }

        val tlsEnabled = when {
            isNaive -> true
            scheme in setOf("trojan", "hysteria2", "hy2", "tuic", "anytls") -> true
            else -> security == "tls" || security == "reality"
        }
        val obfsPassword = params["obfs-password"] ?: params["obfs_password"]
        return ProxyProfile(
            type = when (scheme) {
                "hy2" -> "hysteria2"
                "naive+https", "naive+quic" -> "naive"
                else -> scheme
            },
            server = host,
            port = port,
            uuid = uuid,
            username = username,
            password = password,
            extraHeaders = if (isNaive) parseExtraHeaders(params["extra-headers"]) else emptyMap(),
            naiveQuic = scheme == "naive+quic",
            tlsEnabled = tlsEnabled,
            serverName = if (isNaive) host else params["sni"] ?: params["servername"] ?: params["peer"] ?: host,
            allowInsecure = !isNaive && (params["insecure"].isTruthy() || params["allowInsecure"].isTruthy()),
            alpn = if (isNaive) emptyList() else params["alpn"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
            fingerprint = if (isNaive) null else params["fp"]?.takeIf { it.isNotBlank() && it != "unsafe" },
            realityPublicKey = params["pbk"] ?: params["publicKey"],
            realityShortId = params["sid"] ?: params["shortId"],
            flow = params["flow"],
            transportType = params["type"]?.lowercase(),
            transportPath = params["path"],
            transportHost = params["host"],
            grpcServiceName = params["serviceName"] ?: params["service_name"],
            obfsType = params["obfs"]?.takeIf { it.isNotBlank() },
            obfsPassword = obfsPassword,
            congestionControl = params["congestion_control"],
            udpRelayMode = params["udp_relay_mode"]
        ).also {
            if (security == "reality") {
                // Reality short_id is optional and may legally be empty.
                require(!it.realityPublicKey.isNullOrBlank()) {
                    "پارامتر public key مربوط به Reality (pbk) در لینک نیست"
                }
            }
        }
    }

    private fun parseExtraHeaders(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(Regex("\\r?\\n")).filter { it.isNotBlank() }.associate { line ->
            val separator = line.indexOf(':')
            require(separator > 0) { "قالب هدر اضافهٔ Naive معتبر نیست" }
            val name = line.substring(0, separator).trim()
            val value = line.substring(separator + 1).trim()
            require(name.isNotBlank() && name.none { it <= ' ' || it == ':' }) {
                "نام هدر اضافهٔ Naive معتبر نیست"
            }
            require(value.none { it == '\r' || it == '\n' }) { "مقدار هدر اضافهٔ Naive معتبر نیست" }
            name to value
        }
    }

    private fun parseShadowsocks(raw: String): ProxyProfile {
        var uri = URI(raw.substringBefore('#'))
        if (uri.host.isNullOrBlank()) {
            val encoded = raw.substringAfter("://").substringBefore('#')
            val decoded = decodeBase64(encoded)
            uri = URI("ss://$decoded")
        }
        val host = uri.host?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("آدرس سرور Shadowsocks معتبر نیست")
        val port = uri.port
        require(port in 1..65535) { "پورت Shadowsocks معتبر نیست" }
        val userInfo = decode(uri.rawUserInfo.orEmpty())
        val credentials = if (userInfo.contains(':')) userInfo else decodeBase64(userInfo)
        val split = credentials.split(':', limit = 2)
        require(split.size == 2 && split[0].isNotBlank() && split[1].isNotBlank()) {
            "روش رمزنگاری یا گذرواژه Shadowsocks در لینک ناقص است"
        }
        val params = query(uri.rawQuery)
        return ProxyProfile(
            type = "shadowsocks",
            server = host,
            port = port,
            method = split[0],
            password = split[1],
            plugin = params["plugin"]?.substringBefore(';'),
            pluginOptions = params["plugin"]?.substringAfter(';', "")?.takeIf { it.isNotBlank() }
        )
    }

    private fun parseVmess(raw: String): ProxyProfile {
        val payload = raw.substringAfter("://").substringBefore('#')
        val json = JSONObject(decodeBase64(payload))
        val host = json.optString("add").takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("آدرس VMess در لینک وجود ندارد")
        val port = json.optString("port").toIntOrNull()
            ?: throw IllegalArgumentException("پورت VMess معتبر نیست")
        require(port in 1..65535) { "پورت VMess معتبر نیست" }
        val uuid = json.optString("id").takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("شناسه VMess در لینک وجود ندارد")
        // V2Ray and subscription exporters commonly spell plain TCP as "raw".
        // It is the default sing-box stream transport, not a custom transport.
        val network = json.optString("net").lowercase().takeIf {
            it.isNotBlank() && it != "tcp" && it != "raw"
        }
        val tls = json.optString("tls").equals("tls", true)
        return ProxyProfile(
            type = "vmess",
            server = host,
            port = port,
            uuid = uuid,
            vmessSecurity = json.optString("scy").takeIf { it.isNotBlank() } ?: "auto",
            alterId = json.optString("aid").toIntOrNull() ?: 0,
            tlsEnabled = tls,
            serverName = json.optString("sni").takeIf { it.isNotBlank() }
                ?: json.optString("host").takeIf { it.isNotBlank() } ?: host,
            transportType = network,
            transportPath = json.optString("path").takeIf { it.isNotBlank() },
            transportHost = json.optString("host").takeIf { it.isNotBlank() }
        )
    }

    private fun query(raw: String?): Map<String, String> =
        raw.orEmpty().split('&').mapNotNull { item ->
            if (item.isBlank()) return@mapNotNull null
            val pair = item.split('=', limit = 2)
            decode(pair[0]) to decode(pair.getOrElse(1) { "" })
        }.toMap()

    private fun decode(value: String): String =
        URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")

    private fun decodeBase64(value: String): String {
        val clean = value.trim()
        val bytes = runCatching { Base64.getUrlDecoder().decode(clean) }
            .recoverCatching { Base64.getMimeDecoder().decode(clean) }
            .getOrElse { throw IllegalArgumentException("کدگذاری Base64 لینک معتبر نیست") }
        return String(bytes, Charsets.UTF_8)
    }

    private fun String?.isTruthy(): Boolean =
        this.equals("1", true) || this.equals("true", true) || this.equals("yes", true)
}
