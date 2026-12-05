package app.rahgozar.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class RahgozarVpnService : VpnService() {
    @Volatile private var engine: SingBoxEngine? = null
    @Volatile private var fallbacks: List<String> = emptyList()
    @Volatile private var monitorRunning = false
    private var monitor: Thread? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTunnel()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SET_FALLBACKS -> {
                fallbacks = intent.getStringArrayListExtra(EXTRA_FALLBACKS) ?: emptyList()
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
            while (monitorRunning) {
                try { Thread.sleep(30000) } catch (_: InterruptedException) { break }
                if (!monitorRunning) break
                if (probeTunnel()) {
                    failures = 0
                    lastStatus = "اتصال فعال است"
                } else {
                    failures++
                    lastStatus = "پاسخ سرور ضعیف است؛ بررسی مجدد ($failures/2)"
                    if (failures >= 2) {
                        failures = 0
                        if (!switchToFallback()) {
                            lastStatus = "اتصال قطع شد؛ سرور جایگزین سالمی باقی نمانده است"
                            updateNotification("اتصال قطع شد")
                        }
                    }
                }
            }
        }
    }

    private fun switchToFallback(): Boolean {
        while (monitorRunning && fallbacks.isNotEmpty()) {
            val next = fallbacks.first()
            fallbacks = fallbacks.drop(1)
            lastStatus = "تلاش برای اتصال به سرور جایگزین…"
            updateNotification("در حال تغییر سرور")
            stopEngineOnly()
            try {
                val replacement = SingBoxEngine(this)
                engine = replacement
                replacement.start(this, next)
                Thread.sleep(5000)
                if (probeTunnel()) {
                    lastStatus = "به سرور جایگزین متصل شد"
                    updateNotification("اتصال برقرار است")
                    return true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Fallback failed", e)
            }
            stopEngineOnly()
        }
        return false
    }

    private fun probeTunnel(): Boolean {
        for (address in listOf(
            "https://www.gstatic.com/generate_204",
            "https://connectivitycheck.gstatic.com/generate_204"
        )) {
            var connection: HttpURLConnection? = null
            try {
                connection = URL(address).openConnection() as HttpURLConnection
                connection.connectTimeout = 5000
                connection.readTimeout = 5000
                connection.instanceFollowRedirects = false
                connection.connect()
                if (connection.responseCode == 204) return true
            } catch (_: Exception) {
            } finally {
                connection?.disconnect()
            }
        }
        return false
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
    override fun onDestroy() { stopTunnel(); super.onDestroy() }

    companion object {
        private const val TAG = "RahgozarVpn"
        private const val NOTIFICATION_ID = 7001
        const val ACTION_START = "app.rahgozar.START"
        const val ACTION_STOP = "app.rahgozar.STOP"
        const val ACTION_SET_FALLBACKS = "app.rahgozar.SET_FALLBACKS"
        const val EXTRA_SERVER_URI = "server_uri"
        const val EXTRA_FALLBACKS = "fallbacks"
        @Volatile var lastStatus = "بیکار"
    }
}
