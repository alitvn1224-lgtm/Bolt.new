package app.rahgozar.android

import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import android.util.Log
import java.net.Inet6Address
import java.net.NetworkInterface
import java.net.InterfaceAddress
import io.nekohasekai.libbox.*
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface
import org.json.JSONObject
import java.io.File

/** sing-box/libbox adapter. libbox owns the Android TUN lifecycle. */
class SingBoxEngine(private val vpn: VpnService) : TunnelEngine, PlatformInterface, CommandServerHandler {
    private var commandServer: CommandServer? = null
    private var activeConfig: String? = null
    private var tun: ParcelFileDescriptor? = null
    @Volatile private var defaultInterfaceListener: InterfaceUpdateListener? = null

    override fun start(service: VpnService, serverUri: String) {
        val scheme = serverUri.substringBefore("://", "unknown").lowercase()
        Log.i(TAG, "Engine start requested; scheme=$scheme")
        require(ProxyProfileParser.isSupportedScheme(serverUri)) { "پروتکل این لینک پشتیبانی نمی‌شود" }
        check(VpnService.prepare(service) == null) { "مجوز VPN صادر نشده است" }
        stop()
        val config = buildConfig(serverUri)
        Log.i(TAG, "Outbound config generated; scheme=$scheme; chars=${config.length}")
        if (serverUri.contains("#ci-e2e")) {
            Log.i(TAG, "CI end-to-end sing-box config: $config")
        }
        val work = File(service.filesDir, "singbox").apply {
            check(isDirectory || mkdirs()) { "Cannot create sing-box working directory" }
        }
        // Keep libbox temporary state inside the app-private sing-box directory.
        // Android may evict cacheDir independently while a VPN session is active.
        val temp = File(work, "tmp").apply {
            check(isDirectory || mkdirs()) { "Cannot create sing-box temporary directory" }
        }
        val setup = SetupOptions().apply {
            basePath = service.filesDir.absolutePath
            workingPath = work.absolutePath
            tempPath = temp.absolutePath
            logMaxLines = 1000
            debug = serverUri.contains("#ci-e2e")
            appVersion = "5"
            appMarketingVersion = "0.4.1"
            // Apply the Android-specific runtime stack compatibility fix
            // recommended by current sing-box Android integrations.
            fixAndroidStack = true
        }
        synchronized(LIBBOX_LOCK) {
            if (!libboxInitialized) {
                Log.i(TAG, "Initializing libbox runtime")
                Libbox.setup(setup)
                libboxInitialized = true
                Log.i(TAG, "libbox runtime initialized")
            }
        }
        val server = CommandServer(this, this)
        // Publish the handle before native startup so even a partial start
        // failure can be closed by this catch block or the service cleanup.
        commandServer = server
        activeConfig = config
        try {
            Log.i(TAG, "Starting libbox command server")
            server.start()
            Log.i(TAG, "Starting libbox service with generated outbound")
            server.startOrReloadService(config, OverrideOptions())
            Log.i(TAG, "libbox startOrReloadService returned successfully")
        } catch (t: Throwable) {
            Log.e(TAG, "libbox service startup failed; scheme=$scheme; type=${t.javaClass.name}; message=${t.message ?: "<empty>"}")
            var cause: Throwable? = t.cause
            var depth = 0
            while (cause != null && depth++ < 8) {
                Log.e(TAG, "libbox startup cause[$depth]: ${cause.javaClass.name}: ${cause.message ?: "<empty>"}")
                cause = cause.cause
            }
            Log.e(TAG, "libbox startup stack:\\n${Log.getStackTraceString(t)}")
            runCatching { server.closeService() }
            runCatching { server.close() }
            commandServer = null
            activeConfig = null
            throw t
        }
    }

    override fun stop() {
        defaultInterfaceListener = null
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
        val profile = ProxyProfileParser.parse(uri)
        val outbound = JSONObject().apply {
            put("type", profile.type)
            put("tag", "proxy")
            put("server", profile.server)
            put("server_port", profile.port)
            when (profile.type) {
                "vless" -> {
                    put("uuid", profile.uuid)
                    put("packet_encoding", "xudp")
                    profile.flow?.takeIf { it.isNotBlank() }?.let { put("flow", it) }
                }
                "trojan" -> put("password", profile.password)
                "anytls" -> {
                    put("password", profile.password)
                    put("idle_session_check_interval", "30s")
                    put("idle_session_timeout", "30s")
                    put("min_idle_session", 2)
                }
                "naive" -> {
                    val naiveOutbound = NaiveOutboundConfigBuilder.build(profile)
                    val keys = naiveOutbound.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        this.put(key, naiveOutbound.get(key))
                    }
                }
                "shadowsocks" -> {
                    put("method", profile.method)
                    put("password", profile.password)
                    profile.plugin?.let { put("plugin", it) }
                    profile.pluginOptions?.let { put("plugin_opts", it) }
                }
                "vmess" -> {
                    put("uuid", profile.uuid)
                    put("security", profile.vmessSecurity)
                    put("alter_id", profile.alterId)
                }
                "hysteria2" -> {
                    put("password", profile.password)
                    if (!profile.obfsType.isNullOrBlank() && !profile.obfsPassword.isNullOrBlank()) {
                        put("obfs", JSONObject().put("type", profile.obfsType).put("password", profile.obfsPassword))
                    }
                }
                "tuic" -> {
                    put("uuid", profile.uuid)
                    put("password", profile.password)
                    put("congestion_control", profile.congestionControl ?: "cubic")
                    put("udp_relay_mode", profile.udpRelayMode ?: "native")
                }
                else -> error("پروتکل این لینک هنوز پشتیبانی نمی‌شود")
            }

            if (profile.tlsEnabled) put("tls", JSONObject().apply {
                put("enabled", true)
                put("server_name", profile.serverName ?: profile.server)
                // Naive's sing-box TLS schema intentionally accepts only a
                // restricted set of fields; do not emit uTLS/ALPN/insecure.
                if (profile.type != "naive") {
                    if (profile.allowInsecure) put("insecure", true)
                    val alpn = profile.alpn.ifEmpty {
                        if (profile.type == "hysteria2" || profile.type == "tuic") listOf("h3") else emptyList()
                    }
                    if (alpn.isNotEmpty()) put("alpn", org.json.JSONArray(alpn))
                    if (profile.type == "vless" && !profile.realityPublicKey.isNullOrBlank()) {
                        put("reality", JSONObject().apply {
                            put("enabled", true)
                            put("public_key", profile.realityPublicKey)
                            put("short_id", profile.realityShortId ?: "")
                        })
                    }
                    profile.fingerprint?.let {
                        put("utls", JSONObject().put("enabled", true).put("fingerprint", it))
                    }
                }
            })

            when (profile.transportType) {
                "ws" -> put("transport", JSONObject().apply {
                    put("type", "ws")
                    put("path", profile.transportPath ?: "/")
                    profile.transportHost?.let { put("headers", JSONObject().put("Host", it)) }
                })
                "grpc" -> put("transport", JSONObject().apply {
                    put("type", "grpc")
                    put("service_name", profile.grpcServiceName ?: "")
                })
                "httpupgrade" -> put("transport", JSONObject().apply {
                    put("type", "httpupgrade")
                    put("path", profile.transportPath ?: "/")
                    profile.transportHost?.let { put("host", it) }
                })
                "http" -> put("transport", JSONObject().apply {
                    put("type", "http")
                    put("path", profile.transportPath ?: "/")
                    profile.transportHost?.let { put("host", org.json.JSONArray().put(it)) }
                })
                "tcp", "", null -> Unit
                else -> error("انتقال ${profile.transportType} در این نسخه پشتیبانی نمی‌شود")
            }
        }
        return JSONObject().apply {
            put("log", JSONObject().put("level", "info"))
            put("dns", SingBoxDnsConfig.build())
            put("inbounds", org.json.JSONArray().put(JSONObject().apply {
                put("type", "tun"); put("tag", "tun-in"); put("interface_name", "rahgozar0")
                put("address", org.json.JSONArray().put("172.19.0.1/30").put("fdfe:dcba:9876::1/126"))
                put("mtu", 1400); put("auto_route", true); put("strict_route", true); put("stack", "system")
            }))
            put("outbounds", org.json.JSONArray().put(outbound)
                .put(JSONObject().put("type", "direct").put("tag", "direct"))
                .put(JSONObject().put("type", "block").put("tag", "block")))
            put("route", JSONObject()
                .put("final", "proxy")
                .put("auto_detect_interface", true)
                .put("default_domain_resolver", "dns-bootstrap"))
        }.toString()
    }
    override fun usePlatformAutoDetectInterfaceControl() = true
    override fun autoDetectInterfaceControl(fd: Int) {
        // If this socket is not excluded from the VPN, the proxy's own
        // connection can be routed back into its TUN and deadlock.
        check(vpn.protect(fd)) { "Android نتوانست سوکت خروجی sing-box را از تونل VPN مستثنا کند" }
    }

    override fun openTun(options: TunOptions): Int {
        Log.i(TAG, "openTun called; mtu=${options.mtu}; autoRoute=${options.autoRoute}; dnsMode=${options.dnsMode}")
        val builder = vpn.Builder().setSession("Rahgozar").setMtu(options.mtu)
        val v4 = options.inet4Address
        var hasV4Address = false
        while (v4.hasNext()) {
            val a = v4.next()
            builder.addAddress(a.address(), a.prefix())
            hasV4Address = true
        }
        val v6 = options.inet6Address
        var hasV6Address = false
        while (v6.hasNext()) {
            val a = v6.next()
            builder.addAddress(a.address(), a.prefix())
            hasV6Address = true
        }
        if (options.autoRoute) {
            val dns = options.dnsServerAddress
            if (options.dnsMode.value != Libbox.DNSModeDisabled) while (dns.hasNext()) builder.addDnsServer(dns.next())
            if (Build.VERSION.SDK_INT >= 33) {
                val r4 = options.inet4RouteAddress
                var hasV4Route = false
                while (r4.hasNext()) {
                    builder.addRoute(r4.next().toIpPrefix())
                    hasV4Route = true
                }
                if (!hasV4Route && hasV4Address) builder.addRoute("0.0.0.0", 0)

                val r6 = options.inet6RouteAddress
                var hasV6Route = false
                while (r6.hasNext()) {
                    builder.addRoute(r6.next().toIpPrefix())
                    hasV6Route = true
                }
                if (!hasV6Route && hasV6Address) builder.addRoute("::", 0)

                val x4 = options.inet4RouteExcludeAddress
                while (x4.hasNext()) builder.excludeRoute(x4.next().toIpPrefix())
                val x6 = options.inet6RouteExcludeAddress
                while (x6.hasNext()) builder.excludeRoute(x6.next().toIpPrefix())
            } else {
                val r4 = options.inet4RouteRange
                var hasV4Route = false
                while (r4.hasNext()) {
                    val a = r4.next()
                    builder.addRoute(a.address(), a.prefix())
                    hasV4Route = true
                }
                if (!hasV4Route && hasV4Address) builder.addRoute("0.0.0.0", 0)

                val r6 = options.inet6RouteRange
                var hasV6Route = false
                while (r6.hasNext()) {
                    val a = r6.next()
                    builder.addRoute(a.address(), a.prefix())
                    hasV6Route = true
                }
                if (!hasV6Route && hasV6Address) builder.addRoute("::", 0)
            }
        }
        Log.i(TAG, "Requesting Android TUN; mtu=${options.mtu}; autoRoute=${options.autoRoute}; ipv4=$hasV4Address; ipv6=$hasV6Address")
        val pfd = builder.establish() ?: error("Android نتوانست رابط VPN را بسازد")
        tun = pfd
        Log.i(TAG, "Android TUN established; fd=${pfd.fd}")
        (vpn as? RahgozarVpnService)?.let {
            RahgozarVpnService.lastStatus = "رابط VPN اندروید ساخته شد؛ در حال بررسی عبور ترافیک"
            RahgozarVpnService.lastDiagnosisSummary = "رابط TUN ساخته شد؛ بررسی دسترسی اینترنت از تونل ادامه دارد"
        }
        return pfd.fd
    }

    override fun findConnectionOwner(ipProtocol: Int, sourceAddress: String, sourcePort: Int, destinationAddress: String, destinationPort: Int): ConnectionOwner =
        error("connection owner lookup unavailable")
    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        defaultInterfaceListener = listener
        refreshDefaultInterface()
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        if (defaultInterfaceListener === listener) defaultInterfaceListener = null
    }

    /** Refresh sing-box's physical default interface without ever selecting its own TUN. */
    fun refreshDefaultInterface() {
        val listener = defaultInterfaceListener ?: return
        runCatching {
            val manager = vpn.getSystemService(android.net.ConnectivityManager::class.java)
            val candidate = manager.allNetworks.mapNotNull { network ->
                val capabilities = manager.getNetworkCapabilities(network) ?: return@mapNotNull null
                if (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) ||
                    !capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                ) return@mapNotNull null
                Triple(
                    network,
                    capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                    !capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                )
            }.sortedByDescending { it.second }.firstOrNull()
            if (candidate == null) {
                listener.updateDefaultInterface("", -1, false, false)
            } else {
                val name = manager.getLinkProperties(candidate.first)?.interfaceName
                if (name.isNullOrBlank()) {
                    listener.updateDefaultInterface("", -1, false, false)
                    return
                }
                val index = NetworkInterface.getByName(name)?.index
                if (index == null) {
                    listener.updateDefaultInterface("", -1, false, false)
                    return
                }
                listener.updateDefaultInterface(name, index, candidate.third, false)
            }
        }.onFailure { Log.w(TAG, "Could not update sing-box default interface", it) }
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val manager = vpn.getSystemService(android.net.ConnectivityManager::class.java)
        val systemInterfaces = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        }.onFailure { Log.w(TAG, "Could not enumerate Android network interfaces", it) }
            .getOrDefault(emptyList())
        val interfaces = mutableListOf<LibboxNetworkInterface>()
        for (network in manager.allNetworks) {
            val linkProperties = manager.getLinkProperties(network) ?: continue
            val capabilities = manager.getNetworkCapabilities(network) ?: continue
            // Never hand the VPN's own TUN back to sing-box as a physical
            // interface; doing so can make auto-detection select a loop route.
            if (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) ||
                !capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            ) continue
            val name = linkProperties.interfaceName ?: continue
            val systemInterface = systemInterfaces.find { it.name == name } ?: continue
            val item = LibboxNetworkInterface()
            item.name = name
            item.index = systemInterface.index
            runCatching { item.mtu = systemInterface.mtu }
                .onFailure { Log.w(TAG, "Could not read MTU for $name", it) }
            item.addresses = LibboxStringArray(
                systemInterface.interfaceAddresses.map { it.toPrefix() }.iterator()
            )
            item.dnsServer = LibboxStringArray(
                linkProperties.dnsServers.mapNotNull { it.hostAddress }.iterator()
            )
            item.type = when {
                capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                else -> Libbox.InterfaceTypeOther
            }
            var flags = 0
            if (capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                flags = OsConstants.IFF_UP or OsConstants.IFF_RUNNING
            }
            if (systemInterface.isLoopback) flags = flags or OsConstants.IFF_LOOPBACK
            if (systemInterface.isPointToPoint) flags = flags or OsConstants.IFF_POINTOPOINT
            if (runCatching { systemInterface.supportsMulticast() }.getOrDefault(false)) {
                flags = flags or OsConstants.IFF_MULTICAST
            }
            item.flags = flags
            item.metered = !capabilities.hasCapability(
                android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED
            )
            interfaces.add(item)
        }
        return LibboxNetworkInterfaceIterator(interfaces.iterator())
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

    // CommandServerHandler lifecycle callbacks are notifications from libbox.
    // Lifecycle transitions are owned by RahgozarVpnService; calling stop() or
    // startOrReloadService() here would re-enter native CommandServer lifecycle
    // operations while a start/stop is already in progress.
    override fun serviceStop() {
        Log.w(TAG, "libbox reported that its service stopped")
        (vpn as? RahgozarVpnService)?.let {
            RahgozarVpnService.lastStatus = "sing-box اعلام کرد سرویس موتور متوقف شده است"
            RahgozarVpnService.lastDiagnosisSummary = "libbox serviceStop callback received"
        }
    }
    override fun serviceReload() { Log.i(TAG, "libbox requested reload; configuration changes are Kotlin-owned") }
    override fun getSystemProxyStatus(): SystemProxyStatus? = SystemProxyStatus().apply { available = false; enabled = false }
    override fun setSystemProxyEnabled(isEnabled: Boolean) {}
    override fun triggerNativeCrash() {}
    override fun writeDebugMessage(message: String?) {
        val safeMessage = message.orEmpty().take(2000)
        Log.d(TAG, "libbox: $safeMessage")
    }
    override fun connectSSHAgent(): Int = -1

    companion object {
        private const val TAG = "RahgozarSingBox"
        private val LIBBOX_LOCK = Any()
        @Volatile private var libboxInitialized = false
    }
}

private class LibboxNetworkInterfaceIterator(
    private val iterator: Iterator<LibboxNetworkInterface>
) : NetworkInterfaceIterator {
    override fun hasNext(): Boolean = iterator.hasNext()
    override fun next(): LibboxNetworkInterface = iterator.next()
}

/**
 * libbox asks for both the total number of entries and an iterator.
 * Returning 0 here made populated interface-address and DNS arrays appear
 * empty to the native runtime, preventing reliable physical-interface
 * discovery and DNS bootstrap on Android.
 */
internal class LibboxStringArray(
    iterator: Iterator<String>
) : StringIterator {
    private val values = iterator.asSequence().toList()
    private var index = 0

    override fun len(): Int = values.size
    override fun hasNext(): Boolean = index < values.size
    override fun next(): String = values[index++]
}

private fun InterfaceAddress.toPrefix(): String = if (address is Inet6Address) {
    "${Inet6Address.getByAddress(address.address).hostAddress}/$networkPrefixLength"
} else {
    "${address.hostAddress}/$networkPrefixLength"
}

@androidx.annotation.RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun io.nekohasekai.libbox.RoutePrefix.toIpPrefix(): android.net.IpPrefix =
    android.net.IpPrefix(java.net.InetAddress.getByName(address()), prefix())
