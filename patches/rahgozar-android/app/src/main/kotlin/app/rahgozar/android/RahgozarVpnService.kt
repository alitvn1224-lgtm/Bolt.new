package app.rahgozar.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class RahgozarVpnService : VpnService() {
    @Volatile private var engine: SingBoxEngine? = null
    @Volatile private var fallbacks: List<String> = emptyList()
    @Volatile private var monitorRunning = false
    private val monitorGeneration = AtomicLong(0L)
    @Volatile private var activeUri: String? = null
    @Volatile private var lastDiagnosis = NetworkDiagnosis(emptySet(), emptyList(), 0.0, false)
    @Volatile private var monitor: Thread? = null
    private val networkChanged = AtomicBoolean(false)
    // libbox/CommandServer lifecycle is native and must never start/stop concurrently.
    private val engineLock = Any()
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        ServerHealthStore.initialize(this)
        connectivityManager = getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkChanged.set(true)
                engine?.refreshDefaultInterface()
            }

            override fun onLost(network: Network) {
                networkChanged.set(true)
                engine?.refreshDefaultInterface()
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                networkChanged.set(true)
                engine?.refreshDefaultInterface()
            }
        }
        runCatching { connectivityManager?.registerDefaultNetworkCallback(callback) }
            .onSuccess { networkCallback = callback }
            .onFailure { Log.w(TAG, "Network callback registration failed", it) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTunnel()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SET_FALLBACKS -> {
                val incoming = intent.getStringArrayListExtra(EXTRA_FALLBACKS) ?: emptyList()
                fallbacks = AdaptiveConnectionPlanner.rank(
                    incoming,
                    emptyMap(),
                    ServerHealthRegistry.ledger.snapshot(currentNetworkContextKey())
                )
                lastStatus = "اتصال فعال است؛ ${fallbacks.size} سرور جایگزین آماده"
                startMonitor()
                return START_STICKY
            }
        }
        val uri = intent?.getStringExtra(EXTRA_SERVER_URI).orEmpty()
        if (uri.isBlank()) {
            lastStatus = "لینک سرور VLESS وارد نشده است"
            stopSelf()
            return START_NOT_STICKY
        }
        // A new connection attempt supersedes the previous link monitor.
        // Stop it before replacing the native engine to prevent stale fallback
        // decisions from racing with the new user-selected server.
        stopMonitorOnly()
        try {
            synchronized(engineLock) {
                startForeground(NOTIFICATION_ID, buildNotification("در حال اتصال…"))
                stopEngineOnly()
                val instance = SingBoxEngine(this)
                engine = instance
                activeUri = uri
                instance.start(this, uri)
            }
            startMonitor()
            lastStatus = "موتور sing-box اجرا شد؛ در حال بررسی تونل"
            getSystemService(NotificationManager::class.java).notify(
                NOTIFICATION_ID, buildNotification("موتور sing-box فعال است")
            )
        } catch (e: Exception) {
            Log.e(TAG, "VPN start failed", e)
            stopEngineOnly()
            lastStatus = "خطای اتصال: ${e.message ?: "خطای ناشناخته"}"
            stopForegroundCompat()
            stopSelf()
        }
        return START_STICKY
    }

    private fun autoReconnectEnabled(): Boolean =
        getSharedPreferences("rahgozar_settings", MODE_PRIVATE).getBoolean("auto_reconnect", false)

    private fun currentNetworkContextKey(): String {
        val manager = connectivityManager ?: return "unknown"
        val candidates = manager.allNetworks.mapNotNull { manager.getNetworkCapabilities(it) }
            .filterNot { it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
        val capabilities = candidates.firstOrNull {
            it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } ?: candidates.firstOrNull()
        return NetworkContextKey.fromCapabilities(capabilities)
    }

    private fun startMonitor() {
        if (monitorRunning) return
        val generation = monitorGeneration.incrementAndGet()
        monitorRunning = true
        monitor = thread(name = "rahgozar-link-monitor") {
            var failures = 0
            // Verify a new tunnel shortly after native startup, then back off
            // to the normal 30-second health-check interval.
            var intervalMs = 2_000L
            var lastNetworkContext = currentNetworkContextKey()
            while (monitorRunning && generation == monitorGeneration.get()) {
                val deadline = System.currentTimeMillis() + intervalMs
                while (monitorRunning && generation == monitorGeneration.get() &&
                    !networkChanged.get() && System.currentTimeMillis() < deadline
                ) {
                    try { Thread.sleep(500L) } catch (_: InterruptedException) {
                        if (!monitorRunning || generation != monitorGeneration.get()) break
                    }
                }
                if (!monitorRunning || generation != monitorGeneration.get()) break
                networkChanged.set(false)
                val currentContext = currentNetworkContextKey()
                if (currentContext != lastNetworkContext) {
                    lastNetworkContext = currentContext
                    engine?.refreshDefaultInterface()
                    fallbacks = AdaptiveConnectionPlanner.rank(
                        fallbacks,
                        emptyMap(),
                        ServerHealthRegistry.ledger.snapshot(currentContext)
                    )
                    lastStatus = "تغییر نوع شبکه شناسایی شد؛ مسیرهای جایگزین دوباره رتبه‌بندی شدند"
                }
                val tunnelHealthy = probeTunnel()
                if (!monitorRunning || generation != monitorGeneration.get()) break
                if (tunnelHealthy) {
                    failures = 0
                    intervalMs = 30_000L
                    lastStatus = "اتصال فعال است؛ $lastDiagnosisSummary"
                } else {
                    failures++
                    intervalMs = RetryBackoff.delayMs(
                        attempt = failures,
                        baseDelayMs = 12_000L,
                        maxDelayMs = 60_000L,
                        jitterRatio = 0.15,
                        jitterUnit = ((failures * 37) % 100) / 100.0
                    )
                    lastStatus = "$lastDiagnosisSummary؛ بررسی مجدد ($failures/2)"
                    if (failures >= 2) {
                        failures = 0
                        if (!autoReconnectEnabled()) {
                            lastStatus = "اتصال قطع شد؛ اتصال مجدد خودکار غیرفعال است"
                            stopTunnelFromMonitor(
                                generation,
                                "اتصال قطع شد؛ اتصال مجدد خودکار غیرفعال است"
                            )
                            break
                        }
                        if (!switchToFallback(generation)) {
                            if (!monitorRunning || generation != monitorGeneration.get()) break
                            val failureMessage = "اتصال قطع شد؛ $lastDiagnosisSummary و سرور جایگزین سالمی باقی نمانده است"
                            stopTunnelFromMonitor(generation, failureMessage)
                            break
                        }
                    }
                }
            }
        }
    }

    private fun switchToFallback(generation: Long): Boolean {
        val failedUri = activeUri
        // Diagnose the access network outside the VPN tunnel. This separates
        // filtering on the carrier/Wi-Fi path from a proxy-only failure.
        val underlayDiagnosis = diagnoseUnderlyingNetwork()
        if (!monitorRunning || generation != monitorGeneration.get()) return false
        if (underlayDiagnosis != null &&
            underlayDiagnosis.measurementCoverage >= 0.4 &&
            underlayDiagnosis.failures.isNotEmpty()
        ) {
            lastDiagnosis = underlayDiagnosis
            lastDiagnosisSnapshot = underlayDiagnosis
            lastDiagnosisSummary = "تشخیص مسیر مستقیم شبکه: " + when {
                NetworkFailureStage.DNS_POISONING in underlayDiagnosis.failures -> "احتمال دستکاری پاسخ DNS"
                NetworkFailureStage.DNS_RESOLUTION in underlayDiagnosis.failures -> "اختلال DNS"
                NetworkFailureStage.TLS_HANDSHAKE in underlayDiagnosis.failures -> "اختلال TLS/SNI"
                NetworkFailureStage.TCP_REACHABILITY in underlayDiagnosis.failures -> "اختلال TCP"
                NetworkFailureStage.HTTP_BLOCK_PAGE in underlayDiagnosis.failures -> "تزریق صفحه مسدودسازی HTTP"
                else -> "اختلال در مسیر دسترسی"
            }
        }
        fallbacks = InterferenceAwareRoutePlanner.rank(fallbacks, lastDiagnosis, failedUri)
        activeUri?.let {
            ServerHealthRegistry.ledger.recordFailure(it, networkContext = currentNetworkContextKey())
            ServerHealthStore.persist(this)
        }
        while (monitorRunning && generation == monitorGeneration.get() && fallbacks.isNotEmpty()) {
            val next = fallbacks.first()
            fallbacks = fallbacks.drop(1)
            lastStatus = "تلاش برای اتصال به سرور جایگزین…"
            updateNotification("در حال تغییر سرور")
            try {
                val started = synchronized(engineLock) {
                    if (!monitorRunning || generation != monitorGeneration.get()) false else {
                        stopEngineOnly()
                        val replacement = SingBoxEngine(this)
                        engine = replacement
                        activeUri = next
                        replacement.start(this, next)
                        true
                    }
                }
                if (!started) return false
                Thread.sleep(RetryBackoff.delayMs(
                    attempt = 0,
                    baseDelayMs = 2_000L,
                    maxDelayMs = 2_000L,
                    jitterRatio = 0.10,
                    jitterUnit = ((next.hashCode().toLong() and 0x7fffffffL) % 1000L) / 1000.0
                ))
                val healthy = probeTunnel()
                if (!monitorRunning || generation != monitorGeneration.get()) return false
                if (healthy) {
                    ServerHealthRegistry.ledger.recordSuccess(next, networkContext = currentNetworkContextKey())
                    ServerHealthStore.persist(this)
                    lastStatus = "به سرور جایگزین متصل شد"
                    updateNotification("اتصال برقرار است")
                    return true
                }
                ServerHealthRegistry.ledger.recordFailure(next, networkContext = currentNetworkContextKey())
                ServerHealthStore.persist(this)
            } catch (e: Exception) {
                if (!monitorRunning || generation != monitorGeneration.get()) return false
                ServerHealthRegistry.ledger.recordFailure(next, networkContext = currentNetworkContextKey())
                ServerHealthStore.persist(this)
                Log.w(TAG, "Fallback failed", e)
            }
            if (!monitorRunning || generation != monitorGeneration.get()) return false
            stopEngineOnly()
        }
        return false
    }

    private fun diagnoseUnderlyingNetwork(): NetworkDiagnosis? {
        val manager = connectivityManager ?: return null
        val network = manager.allNetworks.mapNotNull { candidate ->
            val capabilities = manager.getNetworkCapabilities(candidate) ?: return@mapNotNull null
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            ) return@mapNotNull null
            candidate to capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.sortedByDescending { it.second }.firstOrNull()?.first ?: return null
        return runCatching { NetworkPathProbe.diagnose(network, 5_000) }.getOrNull()
    }

    private fun isVpnTransportActive(): Boolean = runCatching {
        val manager = connectivityManager ?: return@runCatching false
        val network = manager.activeNetwork ?: return@runCatching false
        val capabilities = manager.getNetworkCapabilities(network) ?: return@runCatching false
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }.getOrDefault(false)

    private fun probeTunnel(): Boolean {
        // A direct HTTPS success must never be mistaken for a healthy VPN.
        // Confirm Android still exposes the VPN as the active transport first.
        if (!isVpnTransportActive()) {
            lastDiagnosis = NetworkDiagnosis(emptySet(), emptyList(), 0.0, false)
            lastDiagnosisSnapshot = lastDiagnosis
            lastDiagnosisSummary = "رابط VPN اندروید فعال نیست"
            return false
        }
        val diagnosis = TunnelHealthProbe.diagnose()
        lastDiagnosis = diagnosis
        lastDiagnosisSnapshot = diagnosis
        lastDiagnosisSummary = when {
            diagnosis.healthy -> "مسیر HTTPS سالم است"
            diagnosis.failures.contains(NetworkFailureStage.DNS_POISONING) -> "پاسخ DNS مشکوک به دستکاری است"
            diagnosis.failures.contains(NetworkFailureStage.DNS_RESOLUTION) -> "اختلال در مرحله DNS"
            diagnosis.failures.contains(NetworkFailureStage.TCP_REACHABILITY) -> "اختلال در برقراری TCP"
            diagnosis.failures.contains(NetworkFailureStage.TLS_HANDSHAKE) -> "اختلال در مذاکره TLS"
            diagnosis.failures.contains(NetworkFailureStage.HTTP_RESPONSE) ||
                diagnosis.failures.contains(NetworkFailureStage.HTTP_BLOCK_PAGE) -> "اختلال در پاسخ HTTP"
            else -> "نتیجه تشخیص شبکه ناقص است"
        }
        return diagnosis.healthy
    }

    private fun updateNotification(message: String) {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
        }
    }

    private fun buildNotification(message: String): Notification {
        val channelId = "rahgozar_vpn"
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(channelId, "Rahgozar VPN", NotificationManager.IMPORTANCE_LOW))
        return if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId)
            .setContentTitle("رهگذر VPN").setContentText(message)
            .setSmallIcon(android.R.drawable.stat_sys_warning).build()
        else @Suppress("DEPRECATION") Notification.Builder(this)
            .setContentTitle("رهگذر VPN").setContentText(message)
            .setSmallIcon(android.R.drawable.stat_sys_warning).build()
    }

    private fun stopEngineOnly() = synchronized(engineLock) {
        runCatching { engine?.stop() }
            .onFailure { Log.w(TAG, "Could not stop sing-box engine cleanly", it) }
        engine = null
        activeUri = null
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
        else @Suppress("DEPRECATION") stopForeground(true)
    }

    private fun stopMonitorOnly() {
        monitorGeneration.incrementAndGet()
        monitorRunning = false
        monitor?.interrupt()
        monitor = null
    }

    /**
     * A health-monitor thread may finish just as the user starts a new
     * connection. Recheck its generation while holding the same lock used by
     * engine startup, so a stale monitor can never stop the replacement.
     * Keep the service instance alive; the next user connect can reuse it.
     */
    private fun stopTunnelFromMonitor(generation: Long, status: String) {
        synchronized(engineLock) {
            if (!monitorRunning || generation != monitorGeneration.get()) return
            monitorGeneration.incrementAndGet()
            monitorRunning = false
            monitor = null
            runCatching { engine?.stop() }
                .onFailure { Log.w(TAG, "Could not stop failed tunnel cleanly", it) }
            engine = null
            activeUri = null
            fallbacks = emptyList()
            lastStatus = status
            stopForegroundCompat()
        }
    }

    private fun stopTunnel(status: String = "متوقف") {
        stopMonitorOnly()
        stopEngineOnly()
        fallbacks = emptyList()
        lastStatus = status
        stopForegroundCompat()
    }

    override fun onRevoke() { stopTunnel(); super.onRevoke() }
    override fun onDestroy() {
        stopTunnel()
        networkCallback?.let { callback ->
            runCatching { connectivityManager?.unregisterNetworkCallback(callback) }
        }
        networkCallback = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RahgozarVpn"
        private const val NOTIFICATION_ID = 7001
        const val ACTION_START = "app.rahgozar.START"
        const val ACTION_STOP = "app.rahgozar.STOP"
        const val ACTION_SET_FALLBACKS = "app.rahgozar.SET_FALLBACKS"
        const val EXTRA_SERVER_URI = "server_uri"
        const val EXTRA_FALLBACKS = "fallbacks"
        @Volatile var lastStatus = "بیکار"
        @Volatile var lastDiagnosisSummary = "هنوز بررسی نشده"
        @Volatile internal var lastDiagnosisSnapshot = NetworkDiagnosis(emptySet(), emptyList(), 0.0, false)
    }
}
