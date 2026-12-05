package app.rahgozar.android

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.rahgozar.core.DEFAULT_METHODS
import app.rahgozar.core.NetworkDiagnosis
import app.rahgozar.core.SimulatedTransport
import app.rahgozar.core.TransportManager
import app.rahgozar.core.newDefaultBrain
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var log: TextView
    private lateinit var serverInput: EditText
    private val brain = newDefaultBrain()
    private lateinit var store: BrainStore
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = BrainStore(this)
        val restored = store.restore(brain)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32,32,32,32) }
        log = TextView(this).apply { textSize = 13f }
        serverInput = EditText(this).apply {
            hint = "لینک کامل vless:// را وارد کنید"; minLines = 2
            setText(getPreferences(MODE_PRIVATE).getString("server_uri", ""))
        }
        fun button(title: String, action: () -> Unit) = Button(this).apply { text = title; setOnClickListener { action() } }
        root.addView(TextView(this).apply { text = "سرور VLESS / Reality" })
        root.addView(serverInput)
        root.addView(button("اتصال VPN واقعی") { requestAndConnect() })
        root.addView(button("قطع VPN") { startService(Intent(this, RahgozarVpnService::class.java).setAction(RahgozarVpnService.ACTION_STOP)) })
        root.addView(button("وضعیت VPN") { append("VPN: ${RahgozarVpnService.lastStatus}") })
        root.addView(button("تشخیص شبکه (DNS/TCP/TLS)") { runDiagnosis() })
        root.addView(button("دمو مغز (شبیه‌سازی‌شده، ۲۰۰ چرخه)") { runBrainDemo() })
        root.addView(ScrollView(this).apply { addView(log) })
        setContentView(root)
        append("رهگذر 0.2.0 — موتور sing-box. شبکه فعلی: ${NetworkIdProvider.current(this)}. داده‌های بازیابی‌شده: $restored")
        append("برای اتصال واقعی، لینک معتبر VLESS یا VLESS + REALITY لازم است.")
    }
    private fun append(line: String) = runOnUiThread { log.append(line + "\n") }
    private fun requestAndConnect() {
        val uri = serverInput.text.toString().trim()
        if (!uri.startsWith("vless://")) { append("لینک معتبر vless:// وارد کنید."); return }
        getPreferences(MODE_PRIVATE).edit().putString("server_uri", uri).apply()
        val permission = VpnService.prepare(this)
        if (permission != null) { @Suppress("DEPRECATION") startActivityForResult(permission, REQ_VPN) }
        else connect(uri)
    }
    private fun connect(uri: String) {
        val intent = Intent(this, RahgozarVpnService::class.java).setAction(RahgozarVpnService.ACTION_START)
            .putExtra(RahgozarVpnService.EXTRA_SERVER_URI, uri)
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        append("درخواست اتصال به sing-box ارسال شد.")
    }
    private fun runDiagnosis() {
        append("در حال تشخیص…")
        thread { for (host in listOf("example.com", "www.cloudflare.com")) append(NetworkDiagnosis.run(host).summary()) }
    }
    private fun runBrainDemo() {
        val net = NetworkIdProvider.current(this)
        val fake = DEFAULT_METHODS.mapIndexed { i,m -> SimulatedTransport(m, listOf(0.1,0.3,0.4,0.8,0.5,0.2)[i]) }
        val mgr = TransportManager(brain, fake)
        thread {
            val counts = HashMap<String,Int>()
            repeat(200) { val r=mgr.runCycle(net, timeoutMs=1); counts[r.method]=(counts[r.method] ?: 0)+1 }
            store.save(brain); append("دمو شبیه‌سازی‌شده: $counts")
        }
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode == REQ_VPN) if (resultCode == RESULT_OK) connect(serverInput.text.toString().trim()) else append("مجوز VPN رد شد.")
    }
    private companion object { const val REQ_VPN = 1 }
}
