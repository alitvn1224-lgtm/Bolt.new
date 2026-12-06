package app.rahgozar.android

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.*

class MainActivity : Activity() {
    private enum class UiState { OFF, CONNECTING, ON, DISCONNECTING }
    private var state = UiState.OFF
    private var selectedUri: String? = null
    private var selectedLatency: Long? = null
    private var connectedAt = 0L
    private var serverUris: List<String> = emptyList()
    private val busy = AtomicBoolean(false)
    private lateinit var statusText: TextView
    private lateinit var infoText: TextView
    private lateinit var orb: OrbView
    private lateinit var scanButton: TextView
    private lateinit var autoButton: TextView
    private val actionButtons = mutableListOf<TextView>()
    private val handler = Handler(Looper.getMainLooper())
    private val sources = listOf(
        "https://raw.githubusercontent.com/mehrtat/vless-collector/main/vless.txt",
        "https://cdn.jsdelivr.net/gh/mehrtat/vless-collector@main/vless.txt",
        "https://raw.githubusercontent.com/3000S-HTTP/sNSub/main/output/configs_vless_vmess_base64.txt",
        "https://cdn.jsdelivr.net/gh/3000S-HTTP/sNSub@main/output/configs_vless_vmess_base64.txt"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(2, 7, 7)
        window.navigationBarColor = Color.rgb(0, 35, 25)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        window.decorView.systemUiVisibility = 0
        ServerHealthStore.initialize(this)
        setContentView(buildScreen())
        renderState()
        handler.post(statusTicker)
        thread(name = "vpn-state-restore") {
            val active = isVpnTransportActive() && probeTunnel()
            runOnUiThread {
                if (active) {
                    state = UiState.ON
                    connectedAt = 0L // زمان شروع اتصال از اجرای قبلی در دسترس نیست.
                } else {
                    state = UiState.OFF
                }
                renderState()
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(statusTicker)
        super.onDestroy()
    }

    private val statusTicker = object : Runnable {
        override fun run() {
            if (state == UiState.ON && !isVpnTransportActive()) {
                state = UiState.OFF
                connectedAt = 0L
                renderState()
            }
            if (state == UiState.ON) renderInfo()
            handler.postDelayed(this, 1000)
        }
    }

    private fun buildScreen(): View {
        val frame = FrameLayout(this)
        frame.addView(GradientBackground(this), FrameLayout.LayoutParams(-1, -1))
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(20), dp(8), dp(20), dp(12))
        }
        frame.addView(content, FrameLayout.LayoutParams(-1, -1))

        statusText = TextView(this).apply {
            text = "●  متصل نیست"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(8), 0, dp(2))
        }
        content.addView(statusText, LinearLayout.LayoutParams(-1, dp(42)))

        orb = OrbView(this)
        orb.contentDescription = "اتصال یا قطع اتصال VPN"
        content.addView(orb, LinearLayout.LayoutParams(-1, 0, 1f))
        orb.isClickable = true
        orb.isFocusable = true
        orb.setOnClickListener { toggleVpn() }

        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val row3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }

        scanButton = glassButton("⌕", "اسکن سرورها") { scanServers() }
        val choose = glassButton("◎", "انتخاب سرور") { showServerPicker() }
        val speed = glassButton("◴", "تست سرعت") { runSpeedTest() }
        autoButton = glassButton("ϟ", "اتصال خودکار") { autoConnect() }
        val settings = glassButton("⚙", "تنظیمات") { showSettings() }

        row1.addView(scanButton, buttonParams())
        row1.addView(choose, buttonParams().apply { marginStart = dp(9) })
        row2.addView(speed, buttonParams())
        row2.addView(autoButton, buttonParams().apply { marginStart = dp(9) })
        row3.addView(settings, LinearLayout.LayoutParams(dp(220), dp(48)))

        content.addView(row1, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(7) })
        content.addView(row2, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(9) })
        content.addView(row3, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(9) })

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground(Color.argb(95, 0, 24, 20), Color.argb(130, 0, 205, 157), dp(24), dp(1))
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        val title = TextView(this).apply {
            text = "اطلاعات اتصال   ⓘ"
            textSize = 15f
            gravity = Gravity.END
            setTextColor(Color.rgb(0, 220, 220))
            typeface = Typeface.DEFAULT_BOLD
        }
        info.addView(title)
        infoText = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.RIGHT
            setTextColor(Color.WHITE)
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        info.addView(infoText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        content.addView(info, LinearLayout.LayoutParams(-1, dp(116)).apply { topMargin = dp(14) })
        renderInfo()
        return frame
    }

    private fun buttonParams() = LinearLayout.LayoutParams(0, dp(48), 1f)

    private fun glassButton(icon: String, label: String, action: () -> Unit): TextView =
        TextView(this).apply {
            text = "$icon     $label"
            textSize = 14f
            gravity = Gravity.CENTER
            maxLines = 1
            setTextColor(Color.rgb(236, 250, 247))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = roundedBackground(Color.argb(105, 0, 47, 39), Color.argb(115, 0, 190, 163), dp(18), dp(1))
            setOnClickListener { if (!busy.get()) action() }
            isClickable = true
            isFocusable = true
        }.also { actionButtons.add(it) }

    private fun roundedBackground(fill: Int, stroke: Int, radius: Int, strokeWidth: Int): android.graphics.drawable.Drawable {
        return android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = radius.toFloat()
            setColor(fill)
            setStroke(strokeWidth, stroke)
        }
    }

    private fun renderState() {
        val (label, color) = when (state) {
            UiState.OFF -> "●  متصل نیست" to Color.rgb(0, 220, 205)
            UiState.CONNECTING -> "●  در حال اتصال…" to Color.rgb(65, 205, 255)
            UiState.ON -> "●  متصل است" to Color.rgb(255, 105, 115)
            UiState.DISCONNECTING -> "●  در حال قطع اتصال…" to Color.rgb(65, 205, 255)
        }
        statusText.text = label
        statusText.setTextColor(color)
        orb.setConnected(state == UiState.ON)
        renderInfo()
    }

    private fun renderInfo(extra: String? = null) {
        val uri = selectedUri
        val host = uri?.let { serverHost(it) } ?: "انتخاب‌نشده"
        val country = "نامشخص"
        val duration = if (connectedAt > 0 && state == UiState.ON) {
            val sec = ((System.currentTimeMillis() - connectedAt) / 1000).toInt()
            "%02d:%02d:%02d".format(sec / 3600, (sec % 3600) / 60, sec % 60)
        } else "—"
        val ping = selectedLatency?.let { "$it ms" } ?: "—"
        infoText.text = "سرور: $host        کشور: $country\nزمان اتصال: $duration        Ping: $ping" +
            (extra?.let { "\n$it" } ?: "")
    }

    private fun scanServers() {
        if (!busy.compareAndSet(false, true)) return
        setBusy(true)
        setStatus(if (isVpnTransportActive()) UiState.ON else UiState.OFF, "در حال اسکن سرورها…")
        thread(name = "vpn-server-scan") {
            var found: List<String> = emptyList()
            var measured: List<Pair<String, Long>> = emptyList()
            var failure: String? = null
            try {
                found = fetchCandidates()
                measured = measureCandidates(found.take(32))
            } catch (e: Exception) {
                failure = e.message ?: "خطا در اسکن سرورها"
            }
            runOnUiThread {
                serverUris = found
                selectedLatency = measured.firstOrNull { it.first == selectedUri }?.second
                state = if (isVpnTransportActive()) UiState.ON else UiState.OFF
                renderState()
                setBusy(false)
                when {
                    failure != null -> renderInfo(failure)
                    measured.isNotEmpty() -> {
                        Toast.makeText(this, "فهرست: ${found.size} سرور؛ پاسخ TCP: ${measured.size}", Toast.LENGTH_LONG).show()
                        showMeasuredServers(measured)
                    }
                    else -> {
                        Toast.makeText(this, "فهرست: ${found.size} سرور؛ سرور پاسخ‌گو پیدا نشد", Toast.LENGTH_LONG).show()
                        renderInfo("سرور پاسخ‌گو پیدا نشد")
                    }
                }
                busy.set(false)
            }
        }
    }

    private fun showMeasuredServers(measured: List<Pair<String, Long>>) {
        val labels = measured.mapIndexed { i, item -> "${i + 1}. ${serverHost(item.first)}  •  ${item.second} ms" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("سرورهای پاسخ‌گو")
            .setItems(labels) { _, which ->
                selectedUri = measured[which].first
                selectedLatency = measured[which].second
                renderInfo()
            }.setNegativeButton("بستن", null).show()
    }

    private fun showServerPicker() {
        if (serverUris.isEmpty()) {
            AlertDialog.Builder(this).setMessage("هنوز فهرست سرورها دریافت نشده است. ابتدا اسکن سرورها را اجرا کن.")
                .setPositiveButton("اسکن", null).show()
            return
        }
        val labels = serverUris.mapIndexed { i, uri ->
            val selected = if (uri == selectedUri) " ✓" else ""
            "${i + 1}. ${serverHost(uri)}:$selected"
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("انتخاب سرور").setItems(labels) { _, which ->
            selectedUri = serverUris[which]
            selectedLatency = null
            renderInfo()
            Toast.makeText(this, "سرور انتخاب شد؛ برای اتصال، اتصال خودکار را بزن.", Toast.LENGTH_SHORT).show()
        }.setNegativeButton("بستن", null).show()
    }

    private fun autoConnect() {
        if (!busy.compareAndSet(false, true)) return
        val permission = VpnService.prepare(this)
        if (permission != null) {
            pendingAutoConnect = true
            @Suppress("DEPRECATION")
            startActivityForResult(permission, REQ_VPN)
            busy.set(false)
            return
        }
        setBusy(true)
        thread(name = "vpn-auto-connect") {
            var success: String? = null
            var failure: String? = null
            var successLatency: Long? = null
            try {
                val candidates = if (serverUris.isNotEmpty()) {
                    val chosen = selectedUri
                    (listOfNotNull(chosen) + serverUris.filter { it != chosen }).distinct()
                } else fetchCandidates()
                serverUris = candidates
                if (candidates.isEmpty()) throw IllegalStateException("فهرست سرورها دریافت نشد")

                val measured = measureCandidates(candidates.take(32))
                val ordered = AdaptiveConnectionPlanner.rank(
                    candidates = candidates,
                    tcpLatencyMs = measured.toMap(),
                    health = ServerHealthRegistry.ledger.snapshot(),
                    selectedUri = selectedUri
                ).take(12)
                if (ordered.isEmpty()) throw IllegalStateException("سروری برای آزمایش وجود ندارد")

                for ((index, uri) in ordered.withIndex()) {
                    runOnUiThread {
                        setStatus(UiState.CONNECTING, "آزمایش سرور ${index + 1} از ${ordered.size}…")
                    }
                    startVpn(uri)
                    if (awaitTunnel(12_000)) {
                        ServerHealthRegistry.ledger.recordSuccess(uri)
                        ServerHealthStore.persist(this@MainActivity)
                        success = uri
                        successLatency = measured.firstOrNull { it.first == uri }?.second
                        val fallbacks = ordered.drop(index + 1)
                        val intent = Intent(this, RahgozarVpnService::class.java)
                            .setAction(RahgozarVpnService.ACTION_SET_FALLBACKS)
                            .putStringArrayListExtra(RahgozarVpnService.EXTRA_FALLBACKS, ArrayList(fallbacks))
                        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
                        break
                    }
                    ServerHealthRegistry.ledger.recordFailure(uri)
                    ServerHealthStore.persist(this@MainActivity)
                    stopVpn()
                }
                if (success == null) failure = "اتصال تأیید نشد. وضعیت موتور: ${RahgozarVpnService.lastStatus}؛ تشخیص شبکه: ${RahgozarVpnService.lastDiagnosisSummary}"
            } catch (e: Exception) {
                failure = e.message ?: "خطای اتصال"
            } finally {
                runOnUiThread {
                    val connectedUri = success
                    if (connectedUri != null) {
                        selectedUri = connectedUri
                        selectedLatency = successLatency
                        connectedAt = System.currentTimeMillis()
                        state = UiState.ON
                        renderState()
                        Toast.makeText(this, "اتصال واقعی تأیید شد", Toast.LENGTH_LONG).show()
                    } else {
                        state = UiState.OFF
                        renderState()
                        renderInfo(failure ?: "اتصال برقرار نشد")
                        Toast.makeText(this, failure ?: "اتصال برقرار نشد", Toast.LENGTH_LONG).show()
                    }
                    setBusy(false)
                    busy.set(false)
                }
            }
        }
    }

    private var pendingAutoConnect = false

    private fun toggleVpn() {
        if (state == UiState.ON || isVpnTransportActive()) disconnectVpn()
        else autoConnect()
    }

    private fun disconnectVpn() {
        if (!busy.compareAndSet(false, true)) return
        setBusy(true)
        state = UiState.DISCONNECTING
        renderState()
        thread {
            stopVpn()
            val deadline = System.currentTimeMillis() + 7000
            while (System.currentTimeMillis() < deadline && isVpnTransportActive()) Thread.sleep(250)
            runOnUiThread {
                state = UiState.OFF
                connectedAt = 0L
                renderState()
                setBusy(false)
            }
            busy.set(false)
        }
    }

    private fun startVpn(uri: String) {
        // Clear a previous attempt's error before the asynchronous service start.
        // Otherwise awaitTunnel() can reject the new attempt using stale status.
        RahgozarVpnService.lastStatus = "در حال راه‌اندازی موتور برای سرور جدید"
        RahgozarVpnService.lastDiagnosisSummary = "در انتظار بررسی تونل"
        val intent = Intent(this, RahgozarVpnService::class.java)
            .setAction(RahgozarVpnService.ACTION_START)
            .putExtra(RahgozarVpnService.EXTRA_SERVER_URI, uri)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    private fun stopVpn() {
        startService(Intent(this, RahgozarVpnService::class.java).setAction(RahgozarVpnService.ACTION_STOP))
        Thread.sleep(600)
    }

    private fun awaitTunnel(timeoutMs: Long): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val remainingMs = (end - System.currentTimeMillis()).coerceAtLeast(1L).coerceAtMost(2_500L).toInt()
            if (isVpnTransportActive() && TunnelHealthProbe.verify(remainingMs)) return true
            if (RahgozarVpnService.lastStatus.startsWith("خطای اتصال")) return false
            Thread.sleep(500)
        }
        return false
    }

    private fun isVpnTransportActive(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    private fun probeTunnel(): Boolean =
        isVpnTransportActive() && TunnelHealthProbe.verify()

    private fun fetchCandidates(): List<String> {
        val executor = Executors.newFixedThreadPool(sources.size)
        try {
            val tasks = sources.map { source ->
                Callable {
                    val connection = URL(source).openConnection() as HttpURLConnection
                    try {
                        connection.connectTimeout = 3500
                        connection.readTimeout = 5000
                        connection.requestMethod = "GET"
                        connection.setRequestProperty("User-Agent", "Rahgozar-Android/0.5")
                        connection.setRequestProperty("Accept", "text/plain,*/*")
                        val code = connection.responseCode
                        if (code !in 200..299) emptyList()
                        else connection.inputStream.bufferedReader().use { reader ->
                            ServerScanSupport.parseCandidates(reader.readText())
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
            }
            val results = executor.invokeAll(tasks, 5, TimeUnit.SECONDS)
            val found = LinkedHashSet<String>()
            results.forEach { future ->
                if (!future.isCancelled) runCatching { found.addAll(future.get()) }
            }
            return found.take(40)
        } finally {
            executor.shutdownNow()
        }
    }

    private fun measureCandidates(candidates: List<String>): List<Pair<String, Long>> {
        if (candidates.isEmpty()) return emptyList()
        val executor = Executors.newFixedThreadPool(min(16, candidates.size))
        try {
            val tasks = candidates.map { uri ->
                Callable {
                    val latency = tcpLatency(serverHost(uri), serverPort(uri))
                    if (latency != null) uri to latency else null
                }
            }
            val results = executor.invokeAll(tasks, 1800, TimeUnit.MILLISECONDS)
            return results.mapNotNull { future ->
                if (future.isCancelled) null else runCatching { future.get() }.getOrNull()
            }.sortedBy { it.second }
        } finally {
            executor.shutdownNow()
        }
    }

    private fun tcpLatency(host: String, port: Int): Long? {
        if (host.isBlank() || port !in 1..65535) return null
        return try {
            val start = System.nanoTime()
            Socket().use { it.connect(java.net.InetSocketAddress(host, port), 1000) }
            (System.nanoTime() - start) / 1_000_000
        } catch (_: Exception) { null }
    }

    private fun serverHost(uri: String): String = ServerScanSupport.host(uri)

    private fun serverPort(uri: String): Int = ServerScanSupport.port(uri)



    private fun runSpeedTest() {
        if (!isVpnTransportActive() || state != UiState.ON) {
            Toast.makeText(this, "برای تست سرعت ابتدا VPN را وصل کن.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!busy.compareAndSet(false, true)) return
        setBusy(true)
        thread(name = "vpn-speed-test") {
            var result = "تست سرعت ناموفق بود"
            try {
                val url = URL("https://speed.cloudflare.com/__down?bytes=1000000")
                val c = url.openConnection() as HttpURLConnection
                c.connectTimeout = 7000
                c.readTimeout = 12000
                val start = System.nanoTime()
                val bytes = c.inputStream.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) { val n = input.read(buffer); if (n < 0) break; total += n }
                    total
                }
                val seconds = (System.nanoTime() - start) / 1_000_000_000.0
                c.disconnect()
                val mbps = if (seconds > 0) bytes * 8.0 / seconds / 1_000_000.0 else 0.0
                result = "سرعت دانلود تقریبی: %.2f Mbps".format(mbps)
            } catch (e: Exception) { result = "خطای تست: ${e.message ?: "شبکه"}" }
            runOnUiThread {
                renderInfo(result)
                Toast.makeText(this, result, Toast.LENGTH_LONG).show()
                setBusy(false)
            }
            busy.set(false)
        }
    }

    private fun showSettings() {
        val items = arrayOf("وضعیت سرویس VPN", "درباره برنامه")
        AlertDialog.Builder(this).setTitle("تنظیمات").setItems(items) { _, which ->
            if (which == 0) {
                AlertDialog.Builder(this).setTitle("وضعیت سرویس")
                    .setMessage("وضعیت موتور: ${RahgozarVpnService.lastStatus}\nتونل VPN: ${if (isVpnTransportActive()) "فعال" else "غیرفعال"}")
                    .setPositiveButton("باشه", null).show()
            } else {
                AlertDialog.Builder(this).setTitle("رهگذر VPN")
                    .setMessage("رابط کاربری رهگذر؛ موتور اتصال sing-box. سرورهای عمومی ناشناس‌اند و برای حساب‌های حساس توصیه نمی‌شوند.")
                    .setPositiveButton("باشه", null).show()
            }
        }.setNegativeButton("بستن", null).show()
    }

    private fun setStatus(next: UiState, message: String? = null) {
        state = next
        renderState()
        if (message != null) statusText.text = "●  $message"
    }

    private fun setBusy(value: Boolean) {
        // Keep every action visually and functionally disabled during a background operation.
        actionButtons.forEach { button ->
            button.isEnabled = !value
            button.alpha = if (value) 0.55f else 1f
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN && pendingAutoConnect) {
            pendingAutoConnect = false
            if (resultCode == RESULT_OK) autoConnect() else Toast.makeText(this, "مجوز VPN داده نشد", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object { private const val REQ_VPN = 1 }
}

private class GradientBackground(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Approved Rahgozar backdrop: black upper area, deep green/teal lower gradient.
        paint.shader = LinearGradient(0f, 0f, 0f, h,
            intArrayOf(Color.rgb(2, 5, 7), Color.rgb(2, 8, 8), Color.rgb(0, 43, 36), Color.rgb(0, 83, 66)),
            floatArrayOf(0f, .52f, .84f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // Soft green glow near the bottom; intentionally no corner light spots.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(w * .52f, h * 1.02f, w * .72f,
            intArrayOf(Color.argb(42, 0, 255, 155), Color.argb(20, 0, 220, 145), Color.TRANSPARENT),
            floatArrayOf(0f, .48f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // A single, very faint oversized ring on the right side of the background.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = resources.displayMetrics.density
        paint.color = Color.argb(17, 95, 235, 205)
        canvas.drawCircle(w * 1.01f, h * .53f, min(w, h) * .39f, paint)
        paint.style = Paint.Style.FILL
    }
}

private class OrbView(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var angle = 0f
    private var pulse = 0f
    private var connected = false
    private val rotation = android.animation.ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 26000
        repeatCount = android.animation.ValueAnimator.INFINITE
        interpolator = android.view.animation.LinearInterpolator()
        addUpdateListener { angle = it.animatedValue as Float; invalidate() }
    }
    private val breathing = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 3400
        repeatMode = android.animation.ValueAnimator.REVERSE
        repeatCount = android.animation.ValueAnimator.INFINITE
        interpolator = android.view.animation.AccelerateDecelerateInterpolator()
        addUpdateListener { pulse = it.animatedValue as Float; invalidate() }
    }
    init { rotation.start(); breathing.start() }
    fun setConnected(value: Boolean) { connected = value; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width * .235f, height * .39f) * (1f + .025f * pulse)
        val cyan = Color.rgb(0, 225, 238)
        val green = Color.rgb(0, 245, 160)
        val red = Color.rgb(255, 92, 112)

        p.style = Paint.Style.FILL
        p.color = Color.argb((25 + 18 * pulse).toInt(), 0, 230, 160)
        p.maskFilter = BlurMaskFilter(r * .85f, BlurMaskFilter.Blur.NORMAL)
        canvas.drawCircle(cx, cy, r * .8f, p)
        p.maskFilter = null

        val sphere = RadialGradient(cx - r * .2f, cy - r * .25f, r * 1.15f,
            intArrayOf(Color.rgb(135, 255, 235), cyan, Color.rgb(0, 58, 83), Color.rgb(0, 12, 25)),
            floatArrayOf(0f, .28f, .7f, 1f), Shader.TileMode.CLAMP)
        p.shader = sphere
        canvas.drawCircle(cx, cy, r * .57f, p)
        p.shader = null

        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.2f
        p.color = Color.argb((130 + 90 * pulse).toInt(), 0, 226, 218)
        canvas.drawCircle(cx, cy, r * .58f, p)

        canvas.save()
        canvas.rotate(angle, cx, cy)
        p.strokeWidth = r * .085f
        p.strokeCap = Paint.Cap.ROUND
        p.color = Color.argb(190, 0, 224, 222)
        val oval = RectF(cx - r * 1.04f, cy - r * .42f, cx + r * 1.04f, cy + r * .42f)
        canvas.drawArc(oval, 195f, 245f, false, p)
        p.strokeWidth = r * .045f
        p.color = Color.argb(175, 0, 255, 174)
        val oval2 = RectF(cx - r * .83f, cy - r * .72f, cx + r * .83f, cy + r * .72f)
        canvas.drawArc(oval2, 15f, 295f, false, p)
        p.strokeWidth = r * .035f
        p.color = Color.argb(160, 35, 180, 255)
        canvas.drawArc(RectF(cx - r * .92f, cy - r * .92f, cx + r * .92f, cy + r * .92f), 210f, 125f, false, p)
        canvas.restore()

        // Subtle connection tint, only when the VPN state has been verified.
        if (connected) {
            p.style = Paint.Style.FILL
            p.color = Color.argb((16 + 18 * pulse).toInt(), Color.red(red), Color.green(red), Color.blue(red))
            p.maskFilter = BlurMaskFilter(r * .5f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawCircle(cx + r * .65f, cy - r * .45f, r * .28f, p)
            p.maskFilter = null
        }
        p.style = Paint.Style.FILL
        p.color = Color.argb(220, 210, 255, 250)
        canvas.drawCircle(cx, cy, r * .07f, p)

        p.color = Color.argb(125, 190, 225, 220)
        p.textAlign = Paint.Align.CENTER
        p.textSize = 11f * resources.displayMetrics.density
        p.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        canvas.drawText(if (connected) "برای قطع اتصال لمس کن" else "برای اتصال لمس کن",
            cx, height - 5f * resources.displayMetrics.density, p)
    }

    override fun onDetachedFromWindow() {
        rotation.cancel()
        breathing.cancel()
        super.onDetachedFromWindow()
    }
}