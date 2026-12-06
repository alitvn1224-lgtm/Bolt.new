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

class RahgozarVpnService : VpnService() {
    @Volatile private var engine: SingBoxEngine? = null
    @Volatile private var fallbacks: List<String> = emptyList()
    @Volatile private var monitorRunning = false
    @Volatile private var activeUri: String? = null
    @Volatile private var lastDiagnosis: NetworkDiagnosis? = null
    @Volatile private var recordFragmentAttemptedUri: String? = null
    private var monitor: Thread? = null
    private val networkChanged = AtomicBoolean(false)
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        ServerHealthStore.initialize(this)
        connectivityManager = getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkChanged.set(true)
            }

            override fun onLost(network: Network) {
                networkChanged.set(true)
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    networkChanged.set(true)
                }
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
                    ServerHealthRegistry.ledger.snapshot()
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
        try {
            startForeground(NOTIFICATION_ID, buildNotification("در حال اتصال…"))
            stopEngineOnly()
            val instance = SingBoxEngine(this)
            engine = instance
            activeUri = uri
            instance.start(this, uri)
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

    private fun startMonitor() {
        if (monitorRunning) return
        monitorRunning = true
        monitor = thread(name = "rahgozar-link-monitor") {
            var failures = 0
            var intervalMs = 30_000L
            while (monitorRunning) {
                val deadline = System.currentTimeMillis() + intervalMs
                while (monitorRunning && !networkChanged.get() && System.currentTimeMillis() < deadline) {
                    try { Thread.sleep(500L) } catch (_: InterruptedException) {
                        if (!monitorRunning) break
                    }
                }
                if (!monitorRunning) break
                networkChanged.set(false)
                if (probeTunnel()) {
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
                        if (!switchToFallback()) {
                            lastStatus = "اتصال قطع شد؛ $lastDiagnosisSummary و سرور جایگزین سالمی باقی نمانده است"
                            updateNotification("اتصال قطع شد")
                        }
                    }
                }
            }
        }
    }

    private fun switchToFallback(): Boolean {
        val failedUri = activeUri
        failedUri?.let {
            ServerHealthRegistry.ledger.recordFailure(it)
            ServerHealthStore.persist(this)
        }
        val profile = failedUri?.let { runCatching { ProxyProfileParser.parse(it) }.getOrNull() }
        val alreadyAttempted = failedUri != null && recordFragmentAttemptedUri == failedUri
        if (failedUri != null && profile != null &&
            AdaptiveTlsFallbackPolicy.shouldAttempt(profile, lastDiagnosis, alreadyAttempted)
        ) {
            recordFragmentAttemptedUri = failedUri
            lastStatus = "TLS handshake ناکام بود؛ یک‌بار روش قطعه‌بندی رکورد TLS آزمایش می‌شود"
            updateNotification("آزمایش مسیر جایگزین TLS")
            stopEngineOnly()
            try {
                val retry = SingBoxEngine(this)
                engine = retry
                activeUri = failedUri
                retry.startWithTlsRecordFragment(this, failedUri)
                Thread.sleep(1_500L)
                if (probeTunnel()) {
                    ServerHealthRegistry.ledger.recordSuccess(failedUri)
                    ServerHealthStore.persist(this)
                    lastStatus = "اتصال با روش جایگزین TLS برقرار شد"
                    updateNotification("اتصال برقرار است")
                    return true
                }
            } catch (e: Exception) {
                Log.w(TAG, "TLS record-fragment retry failed", e)
            }
            stopEngineOnly()
        }
        while (monitorRunning && fallbacks.isNotEmpty()) {
            val next = fallbacks.first()
            fallbacks = fallbacks.drop(1)
            lastStatus = "تلاش برای اتصال به سرور جایگزین…"
            updateNotification("در حال تغییر سرور")
            stopEngineOnly()
            try {
                val replacement = SingBoxEngine(this)
                engine = replacement
                activeUri = next
                replacement.start(this, next)
                Thread.sleep(RetryBackoff.delayMs(
                    attempt = 0,
                    baseDelayMs = 2_000L,
                    maxDelayMs = 2_000L,
                    jitterRatio = 0.10,
                    jitterUnit = ((next.hashCode().toLong() and 0x7fffffffL) % 1000L) / 1000.0
                ))
                if (probeTunnel()) {
                    ServerHealthRegistry.ledger.recordSuccess(next)
                    ServerHealthStore.persist(this)
                    lastStatus = "به سرور جایگزین متصل شد"
                    updateNotification("اتصال برقرار است")
                    return true
                }
                ServerHealthRegistry.ledger.recordFailure(next)
                ServerHealthStore.persist(this)
            } catch (e: Exception) {
                ServerHealthRegistry.ledger.recordFailure(next)
                ServerHealthStore.persist(this)
                Log.w(TAG, "Fallback failed", e)
            }
            stopEngineOnly()
        }
        return false
    }

    private fun probeTunnel(): Boolean {
        val diagnosis = TunnelHealthProbe.diagnose()
        lastDiagnosis = diagnosis
        lastDiagnosisSummary = when {
            diagnosis.healthy -> "مسیر HTTPS سالم است"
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

    private fun stopEngineOnly() {
        runCatching { engine?.stop() }
        engine = null
        activeUri = null
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
        else @Suppress("DEPRECATION") stopForeground(true)
    }

    private fun stopTunnel() {
        monitorRunning = false
        monitor?.interrupt()
        monitor = null
        stopEngineOnly()
        fallbacks = emptyList()
        lastStatus = "متوقف"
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
    }
}
