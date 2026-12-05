package app.rahgozar.android

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.util.Base64
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var log: TextView
    private lateinit var status: TextView
    private val scanning = AtomicBoolean(false)
    private val sources = listOf(
        "https://raw.githubusercontent.com/mehrtat/vless-collector/main/vless.txt",
        "https://cdn.jsdelivr.net/gh/mehrtat/vless-collector@main/vless.txt",
        "https://raw.githubusercontent.com/3000S-HTTP/sNSub/main/output/configs_vless_vmess_base64.txt",
        "https://cdn.jsdelivr.net/gh/3000S-HTTP/sNSub@main/output/configs_vless_vmess_base64.txt"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        root.addView(TextView(this).apply { text = "رهگذر"; textSize = 26f })
        root.addView(TextView(this).apply {
            text = "یافتن و آزمایش خودکار سرورهای عمومی VLESS"
            textSize = 15f
        })
        status = TextView(this).apply { textSize = 16f; text = "آماده"; setPadding(0, 20, 0, 20) }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "پیدا کردن سرور و اتصال خودکار"
            setOnClickListener { requestPermissionAndScan() }
        })
        root.addView(Button(this).apply {
            text = "قطع VPN"
            setOnClickListener {
                startService(Intent(this@MainActivity, RahgozarVpnService::class.java).setAction(RahgozarVpnService.ACTION_STOP))
                setStatus("VPN قطع شد")
            }
        })
        log = TextView(this).apply { textSize = 12f }
        root.addView(ScrollView(this).apply { addView(log) },
            LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        append("رهگذر آماده است. فهرست‌های عمومی دریافت و سرورها با تونل واقعی sing-box آزمایش می‌شوند.")
        append("سرورهای عمومی ناشناس‌اند؛ برای بانک و حساب‌های حساس استفاده نکن.")
        root.post { requestPermissionAndScan() }
    }

    private fun setStatus(value: String) = runOnUiThread { status.text = value }
    private fun append(value: String) = runOnUiThread { log.append(value + "\n") }

    private fun requestPermissionAndScan() {
        if (!scanning.compareAndSet(false, true)) {
            append("جست‌وجو در حال انجام است.")
            return
        }
        val permission = VpnService.prepare(this)
        if (permission != null) {
            scanning.set(false)
            @Suppress("DEPRECATION")
            startActivityForResult(permission, REQ_VPN)
        } else startScan()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) {
                if (scanning.compareAndSet(false, true)) startScan()
            } else {
                scanning.set(false)
                setStatus("مجوز VPN داده نشد")
            }
        }
    }

    private fun startScan() {
        setStatus("در حال دریافت فهرست سرورها…")
        thread(name = "rahgozar-auto-scan") {
            try {
                val candidates = fetchCandidates()
                append("تعداد سرورهای یکتای دریافت‌شده: ${candidates.size}")
                if (candidates.isEmpty()) {
                    setStatus("فهرست سرورها دریافت نشد؛ اتصال اینترنت را بررسی و دوباره تلاش کن.")
                    return@thread
                }
                for ((index, uri) in candidates.withIndex()) {
                    setStatus("آزمایش سرور ${index + 1} از ${candidates.size}…")
                    append("آزمایش سرور ${index + 1}")
                    stopVpn()
                    startVpn(uri)
                    Thread.sleep(4500)
                    if (RahgozarVpnService.lastStatus.startsWith("خطای اتصال")) {
                        append("موتور نتوانست این سرور را راه‌اندازی کند.")
                        continue
                    }
                    if (probeTunnel()) {
                        setStatus("اتصال برقرار شد؛ سرور ${index + 1} پاسخ واقعی داد.")
                        val fallbackIntent = Intent(this@MainActivity, RahgozarVpnService::class.java)
                            .setAction(RahgozarVpnService.ACTION_SET_FALLBACKS)
                            .putStringArrayListExtra(RahgozarVpnService.EXTRA_FALLBACKS, ArrayList(candidates.drop(index + 1)))
                        startService(fallbackIntent)
                        append("آزمایش HTTPS از داخل تونل موفق بود؛ سرورهای جایگزین برای قطع احتمالی ذخیره شدند.")
                        return@thread
                    }
                    append("این سرور از داخل تونل پاسخ نداد؛ سرور بعدی آزمایش می‌شود.")
                }
                stopVpn()
                setStatus("هیچ‌کدام از سرورها از شبکهٔ فعلی پاسخ ندادند. بعداً دوباره جست‌وجو کن.")
            } catch (e: Exception) {
                append("خطای جست‌وجو: ${e.message}")
                setStatus("جست‌وجو ناموفق بود؛ دوباره تلاش کن.")
                stopVpn()
            } finally {
                scanning.set(false)
            }
        }
    }

    private fun fetchCandidates(): List<String> {
        val found = LinkedHashSet<String>()
        for (source in sources) {
            try {
                val connection = URL(source).openConnection() as HttpURLConnection
                connection.connectTimeout = 10000
                connection.readTimeout = 15000
                connection.setRequestProperty("User-Agent", "Rahgozar-Android/0.3")
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val decoded = if (body.contains("vless://")) body else try {
                    String(Base64.decode(body.filterNot { it.isWhitespace() }, Base64.DEFAULT), Charsets.UTF_8)
                } catch (_: Exception) { body }
                decoded.lineSequence()
                    .map { it.trim() }
                    .filter { it.startsWith("vless://") }
                    .filterNot { it.contains("type=xhttp", ignoreCase = true) }
                    .filter { it.contains("@") && it.contains("?") }
                    .forEach { found.add(it) }
                append("منبع دریافت شد: ${URL(source).host}")
            } catch (e: Exception) {
                append("یک منبع در دسترس نبود: ${e.message ?: "خطای شبکه"}")
            }
        }
        return found.take(30)
    }

    private fun startVpn(uri: String) {
        val intent = Intent(this, RahgozarVpnService::class.java)
            .setAction(RahgozarVpnService.ACTION_START)
            .putExtra(RahgozarVpnService.EXTRA_SERVER_URI, uri)
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    private fun stopVpn() {
        startService(Intent(this, RahgozarVpnService::class.java).setAction(RahgozarVpnService.ACTION_STOP))
        Thread.sleep(700)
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

    companion object { private const val REQ_VPN = 1 }
}
