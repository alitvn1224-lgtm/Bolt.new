package app.rahgozar.android

import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import io.nekohasekai.libbox.*
import org.json.JSONObject
import java.io.File

/** sing-box/libbox adapter. libbox owns the Android TUN lifecycle. */
class SingBoxEngine(private val vpn: VpnService) : TunnelEngine, PlatformInterface, CommandServerHandler {
    private var commandServer: CommandServer? = null
    private var activeConfig: String? = null
    private var tun: ParcelFileDescriptor? = null

    override fun start(service: VpnService, serverUri: String) {
        require(serverUri.startsWith("vless://")) { "فعلاً فقط لینک VLESS پشتیبانی می‌شود" }
        check(VpnService.prepare(service) == null) { "مجوز VPN صادر نشده است" }
        stop()
        val config = buildConfig(serverUri)
        val work = File(service.filesDir, "singbox").apply { mkdirs() }
        val setup = SetupOptions().apply {
            basePath = service.filesDir.absolutePath
            workingPath = work.absolutePath
            tempPath = service.cacheDir.absolutePath
            logMaxLines = 1000
            debug = false
            appVersion = "2"
            appMarketingVersion = "0.2.0"
        }
        synchronized(LIBBOX_LOCK) {
            if (!libboxInitialized) {
                Libbox.setup(setup)
                libboxInitialized = true
            }
        }
        val server = CommandServer(this, this)
        server.start()
        commandServer = server
        activeConfig = config
        try {
            server.startOrReloadService(config, OverrideOptions())
        } catch (e: Exception) {
            runCatching { server.closeService() }
            runCatching { server.close() }
            commandServer = null
            throw e
        }
    }

    override fun stop() {
        commandServer?.let {
            runCatching { it.closeService() }
            runCatching { it.close() }
        }
        commandServer = null
        runCatching { tun?.close() }
        tun = null
        activeConfig = null
    }

    private fun buildConfig(uri: String): String {
        val raw = uri.removePrefix("vless://")
        val noFragment = raw.substringBefore('#')
        val authority = noFragment.substringBefore('?')
        val query = noFragment.substringAfter('?', "")
        val uuid = authority.substringBefore('@')
        val endpoint = authority.substringAfter('@').substringBefore('/')
        val host: String
        val port: Int
        if (endpoint.startsWith("[")) {
            host = endpoint.substringAfter('[').substringBefore(']')
            port = endpoint.substringAfter("]:").toInt()
        } else {
            host = endpoint.substringBefore(':')
            port = endpoint.substringAfter(':').toInt()
        }
        require(uuid.isNotBlank() && host.isNotBlank() && port in 1..65535) { "لینک VLESS ناقص است" }
        val params = query.split('&').mapNotNull {
            val p = it.split('=', limit = 2)
            if (p.size == 2) java.net.URLDecoder.decode(p[0], "UTF-8") to java.net.URLDecoder.decode(p[1], "UTF-8") else null
        }.toMap()
        val security = params["security"] ?: "none"
        val outbound = JSONObject().apply {
            put("type", "vless"); put("tag", "proxy"); put("server", host); put("server_port", port)
            put("uuid", uuid); put("packet_encoding", "xudp")
            params["flow"]?.takeIf { it.isNotBlank() }?.let { put("flow", it) }
            if (security == "tls" || security == "reality") put("tls", JSONObject().apply {
                put("enabled", true); put("server_name", params["sni"] ?: params["servername"] ?: host)
                if (security == "reality") put("reality", JSONObject().apply {
                    put("enabled", true); put("public_key", params["pbk"] ?: params["publicKey"] ?: "")
                    put("short_id", params["sid"] ?: params["shortId"] ?: "")
                })
                params["fp"]?.takeIf { it.isNotBlank() && it != "unsafe" }?.let { put("utls", JSONObject().put("enabled", true).put("fingerprint", it)) }
            })
            when (params["type"]) {
                "ws" -> put("transport", JSONObject().apply {
                    put("type", "ws"); put("path", params["path"] ?: "/")
                    params["host"]?.let { put("headers", JSONObject().put("Host", it)) }
                })
                "grpc" -> put("transport", JSONObject().apply { put("type", "grpc"); put("service_name", params["serviceName"] ?: "") })
                "httpupgrade" -> put("transport", JSONObject().apply {
                    put("type", "httpupgrade"); put("path", params["path"] ?: "/")
                    params["host"]?.let { put("host", it) }
                })
                "http" -> put("transport", JSONObject().apply {
                    put("type", "http")
                    put("path", params["path"] ?: "/")
                    params["host"]?.let { put("host", it) }
                })
                "xhttp" -> error("این نسخهٔ موتور sing-box از XHTTP پشتیبانی نمی‌کند")
            }
        }
        require(security != "reality" || (!params["pbk"].isNullOrBlank() && !params["sid"].isNullOrBlank())) {
            "پارامترهای Reality (pbk و sid) در لینک نیست"
        }
        return JSONObject().apply {
            put("log", JSONObject().put("level", "info"))
            put("dns", JSONObject().put("servers", org.json.JSONArray().put(
                JSONObject().put("tag", "dns-remote").put("address", "1.1.1.1").put("detour", "proxy")
            )))
            put("inbounds", org.json.JSONArray().put(JSONObject().apply {
                put("type", "tun"); put("tag", "tun-in"); put("interface_name", "rahgozar0")
                put("address", org.json.JSONArray().put("172.19.0.1/30").put("fdfe:dcba:9876::1/126"))
                put("mtu", 1400); put("auto_route", true); put("strict_route", true); put("stack", "system")
            }))
            put("outbounds", org.json.JSONArray().put(outbound)
                .put(JSONObject().put("type", "direct").put("tag", "direct"))
                .put(JSONObject().put("type", "block").put("tag", "block")))
            put("route", JSONObject().put("final", "proxy").put("auto_detect_interface", true))
        }.toString()
    }

    override fun usePlatformAutoDetectInterfaceControl() = true
    override fun autoDetectInterfaceControl(fd: Int) { if (!vpn.protect(fd)) Log.w(TAG, "protect(fd) failed") }

    override fun openTun(options: TunOptions): Int {
        val builder = vpn.Builder().setSession("Rahgozar").setMtu(options.mtu)
        val v4 = options.inet4Address
        while (v4.hasNext()) { val a = v4.next(); builder.addAddress(a.address(), a.prefix()) }
        val v6 = options.inet6Address
        while (v6.hasNext()) { val a = v6.next(); builder.addAddress(a.address(), a.prefix()) }
        if (options.autoRoute) {
            val dns = options.dnsServerAddress
            if (options.dnsMode.value != Libbox.DNSModeDisabled) while (dns.hasNext()) builder.addDnsServer(dns.next())
            if (Build.VERSION.SDK_INT >= 33) {
                val r4 = options.inet4RouteAddress
                while (r4.hasNext()) builder.addRoute(r4.next().toIpPrefix())
                val r6 = options.inet6RouteAddress
                while (r6.hasNext()) builder.addRoute(r6.next().toIpPrefix())
                val x4 = options.inet4RouteExcludeAddress
                while (x4.hasNext()) builder.excludeRoute(x4.next().toIpPrefix())
                val x6 = options.inet6RouteExcludeAddress
                while (x6.hasNext()) builder.excludeRoute(x6.next().toIpPrefix())
            } else {
                val r4 = options.inet4RouteRange
                while (r4.hasNext()) { val a = r4.next(); builder.addRoute(a.address(), a.prefix()) }
                val r6 = options.inet6RouteRange
                while (r6.hasNext()) { val a = r6.next(); builder.addRoute(a.address(), a.prefix()) }
            }
        }
        val pfd = builder.establish() ?: error("Android نتوانست رابط VPN را بسازد")
        tun = pfd
        return pfd.fd
    }

    override fun findConnectionOwner(ipProtocol: Int, sourceAddress: String, sourcePort: Int, destinationAddress: String, destinationPort: Int): ConnectionOwner =
        error("connection owner lookup unavailable")
    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {}
    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {}
    override fun getInterfaces(): NetworkInterfaceIterator = object : NetworkInterfaceIterator {
        override fun hasNext() = false
        override fun next(): io.nekohasekai.libbox.NetworkInterface = error("empty")
    }
    override fun underNetworkExtension() = false
    override fun includeAllNetworks() = false
    override fun clearDNSCache() {}
    override fun readWIFIState(): WIFIState? = null
    override fun localDNSTransport(): LocalDNSTransport? = null
    override fun startNeighborMonitor(listener: NeighborUpdateListener?) {}
    override fun closeNeighborMonitor(listener: NeighborUpdateListener?) {}
    override fun usePlatformShell() = false
    override fun checkPlatformShell() { error("shell unavailable") }
    override fun openShellSession(user: PlatformUser?, command: String?, environ: StringIterator?, term: String?, rows: Int, cols: Int): ShellSession =
        error("shell unavailable")
    override fun readSystemSSHHostKey(): String = error("SSH unavailable")
    override fun lookupSFTPServer(): String = error("SFTP unavailable")
    override fun tailscaleHostname(): String = "Rahgozar-Android"
    override fun usePlatformBridge() = false
    override fun createBridge(options: BridgeOptions?): BridgeSession = error("bridge unavailable")
    override fun lookupUser(username: String?): PlatformUser = error("user lookup unavailable")
    override fun registerMyInterface(name: String?) {}

    // libbox may emit optional platform notifications; the VPN foreground notification is managed by RahgozarVpnService.
    override fun sendNotification(notification: io.nekohasekai.libbox.Notification) {}

    override fun cancelNotification(identifier: String, typeID: Int) {
        vpn.getSystemService(android.app.NotificationManager::class.java).cancel(identifier, typeID)
    }

    override fun serviceStop() { stop() }
    override fun serviceReload() { activeConfig?.let { commandServer?.startOrReloadService(it, OverrideOptions()) } }
    override fun getSystemProxyStatus(): SystemProxyStatus? = SystemProxyStatus().apply { available = false; enabled = false }
    override fun setSystemProxyEnabled(isEnabled: Boolean) {}
    override fun triggerNativeCrash() {}
    override fun writeDebugMessage(message: String?) { Log.d(TAG, message.orEmpty()) }
    override fun connectSSHAgent(): Int = -1

    companion object {
        private const val TAG = "RahgozarSingBox"
        private val LIBBOX_LOCK = Any()
        @Volatile private var libboxInitialized = false
    }
}

private fun io.nekohasekai.libbox.RoutePrefix.toIpPrefix(): android.net.IpPrefix =
    android.net.IpPrefix(java.net.InetAddress.getByName(address()), prefix())
