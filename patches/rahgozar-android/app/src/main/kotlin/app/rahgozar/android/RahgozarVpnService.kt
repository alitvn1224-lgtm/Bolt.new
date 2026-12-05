package app.rahgozar.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.util.Log

class RahgozarVpnService : VpnService() {
    private var engine: SingBoxEngine? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopTunnel(); stopSelf(); return START_NOT_STICKY }
        val uri = intent?.getStringExtra(EXTRA_SERVER_URI).orEmpty()
        if (uri.isBlank()) { lastStatus = "لینک سرور VLESS وارد نشده است"; stopSelf(); return START_NOT_STICKY }
        try {
            startForeground(NOTIFICATION_ID, buildNotification("در حال اتصال…"))
            val instance = SingBoxEngine(this)
            engine = instance
            instance.start(this, uri)
            lastStatus = "موتور sing-box اجرا شد؛ وضعیت اتصال سرور در حال بررسی است"
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification("موتور sing-box فعال است"))
        } catch (e: Exception) {
            lastStatus = "خطای اتصال: ${e.message}"
            Log.e(TAG, lastStatus, e)
            stopTunnel(); stopSelf()
        }
        return START_NOT_STICKY
    }
    private fun buildNotification(message: String): Notification {
        val channelId = "rahgozar_vpn"
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(channelId, "Rahgozar VPN", NotificationManager.IMPORTANCE_LOW))
        return if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId)
            .setContentTitle("رهگذر VPN").setContentText(message).setSmallIcon(android.R.drawable.stat_sys_warning).build()
        else @Suppress("DEPRECATION") Notification.Builder(this)
            .setContentTitle("رهگذر VPN").setContentText(message).setSmallIcon(android.R.drawable.stat_sys_warning).build()
    }
    private fun stopTunnel() {
        runCatching { engine?.stop() }; engine = null; lastStatus = "متوقف"
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
    }
    override fun onRevoke() { stopTunnel(); super.onRevoke() }
    override fun onDestroy() { stopTunnel(); super.onDestroy() }
    companion object {
        private const val TAG = "RahgozarVpn"
        private const val NOTIFICATION_ID = 7001
        const val ACTION_START = "app.rahgozar.START"
        const val ACTION_STOP = "app.rahgozar.STOP"
        const val EXTRA_SERVER_URI = "server_uri"
        @Volatile var lastStatus = "بیکار"
    }
}
