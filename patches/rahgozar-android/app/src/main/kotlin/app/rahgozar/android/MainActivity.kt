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
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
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
    private lateinit var webView: WebView
    private var uiReady = false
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
        webView = WebView(this).apply {
            setBackgroundColor(Color.rgb(1, 3, 2))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.useWideViewPort = false
            settings.loadWithOverviewMode = false
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            addJavascriptInterface(UiBridge(), "Rahgozar")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    handler.postDelayed({ installUiBindings() }, 500)
                }
            }
            loadUrl("file:///android_asset/VPN%20Home%20Screen.html")
        }
        return webView
    }

    private fun installUiBindings() {
        val script = """
            (function(){
              const root=document.querySelector('[data-document-role="page"]');
              if(!root){setTimeout(()=>window.Rahgozar && window.Rahgozar.bindUi(),300);return;}
              root.style.setProperty('width','100vw','important');
              root.style.setProperty('height','100dvh','important');
              root.style.setProperty('max-width','100vw','important');
              const status=Array.from(root.querySelectorAll('span')).find(e=>e.textContent.trim()==='Not Connected');
              if(status) status.id='rgStatus';
              const buttons=Array.from(root.querySelectorAll('button'));
              const actions=['selectServer','scanServers','autoConnect','speedTest','settings'];
              buttons.slice(0,5).forEach((button,i)=>{if(button.dataset.rgBound)return;button.dataset.rgBound='1';button.addEventListener('click',()=>window.Rahgozar && window.Rahgozar[actions[i]]());});
              const orb=root.querySelector('[role="img"]');
              if(orb&&!orb.dataset.rgBound){orb.dataset.rgBound='1';orb.style.cursor='pointer';orb.addEventListener('click',()=>window.Rahgozar && window.Rahgozar.toggleVpn());}
              const title=Array.from(root.querySelectorAll('div')).find(e=>e.childElementCount===1&&e.textContent.trim()==='Connection Info');
              if(title&&title.nextElementSibling){const g=title.nextElementSibling;g.id='rgInfoGrid';const c=g.children;if(c.length>=4){c[0].id='rgServer';c[1].id='rgCountry';c[2].id='rgDuration';c[3].id='rgPing';}}
              window.rahgozarSetStatus=(label)=>{const e=document.getElementById('rgStatus');if(e)e.textContent=label;};
              window.rahgozarSetInfo=(server,country,duration,ping,extra)=>{const put=(id,v)=>{const e=document.getElementById(id);if(e)e.textContent=v;};put('rgServer','Server: '+server);put('rgCountry','Country: '+country);put('rgDuration','Duration: '+duration);put('rgPing','Ping: '+ping);let x=document.getElementById('rgExtra');if(extra){if(!x){x=document.createElement('div');x.id='rgExtra';x.style.gridColumn='1 / -1';document.getElementById('rgInfoGrid')?.appendChild(x);}x.textContent=extra;}else if(x)x.remove();};
              window.rahgozarSetBusy=(busy)=>buttons.forEach(x=>{x.disabled=busy;x.style.opacity=busy?'.55':'1';});
              window.Rahgozar.bindUi=()=>{};
              window.rahgozarSetStatus('Not Connected');
            })();
        """.trimIndent()
        webView.evaluateJavascript(script, null)
        uiReady = true
        renderState()
        renderInfo()
    }

    private inner class UiBridge {
        @JavascriptInterface fun bindUi() { runOnUiThread { installUiBindings() } }
        @JavascriptInterface fun selectServer() { runOnUiThread { showServerPicker() } }
        @JavascriptInterface fun scanServers() { runOnUiThread { scanServers() } }
        @JavascriptInterface fun autoConnect() { runOnUiThread { autoConnect() } }
        @JavascriptInterface fun speedTest() { runOnUiThread { runSpeedTest() } }
        @JavascriptInterface fun settings() { runOnUiThread { showSettings() } }
        @JavascriptInterface fun toggleVpn() { runOnUiThread { toggleVpn() } }
    }

    private fun renderState() {
        val label = when (state) {
            UiState.OFF -> "Not Connected"
            UiState.CONNECTING -> "Connecting..."
            UiState.ON -> "Connected"
            UiState.DISCONNECTING -> "Disconnecting..."
        }
        if (::webView.isInitialized && uiReady) webView.evaluateJavascript("window.rahgozarSetStatus && window.rahgozarSetStatus(${JSONObject.quote(label)})", null)
        renderInfo()
    }

    private fun renderInfo(extra: String? = null) {
        val host = selectedUri?.let { serverHost(it) } ?: "Not selected"
        val country = "Unknown"
        val duration = if (connectedAt > 0 && state == UiState.ON) {
            val sec = ((System.currentTimeMillis() - connectedAt) / 1000).toInt()
            "%02d:%02d:%02d".format(sec / 3600, (sec % 3600) / 60, sec % 60)
        } else "—"
        val ping = selectedLatency?.let { "$it ms" } ?: "—"
        if (::webView.isInitialized && uiReady) {
            val js = "window.rahgozarSetInfo && window.rahgozarSetInfo(${JSONObject.quote(host)},${JSONObject.quote(country)},${JSONObject.quote(duration)},${JSONObject.quote(ping)},${JSONObject.quote(extra ?: "")})"
            webView.evaluateJavascript(js, null)
        }
    }
    private fun scanServers() {
        if (!busy.compareAndSet(false, true)) return
        setBusy(true)
        setStatus(if (isVpnTransportActive()) UiState.ON else UiState.OFF, "در حال Scan Servers…")
        thread(name = "vpn-server-scan") {
            var found: List<String> = emptyList()
            var measured: List<Pair<String, Long>> = emptyList()
            var failure: String? = null
            try {
                found = fetchCandidates()
                measured = measureCandidates(found.take(32))
            } catch (e: Exception) {
                failure = e.message ?: "خطا در Scan Servers"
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
                        Toast.makeText(this, "فهرست: ${found.size} سرور؛ No responsive server found", Toast.LENGTH_LONG).show()
                        renderInfo("No responsive server found")
                    }
                }
                busy.set(false)
            }
        }
    }

    private fun showMeasuredServers(measured: List<Pair<String, Long>>) {
        val labels = measured.mapIndexed { i, item -> "${i + 1}. ${serverHost(item.first)}  •  ${item.second} ms" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Responsive Servers")
            .setItems(labels) { _, which ->
                selectedUri = measured[which].first
                selectedLatency = measured[which].second
                renderInfo()
            }.setNegativeButton("Close", null).show()
    }

    private fun showServerPicker() {
        if (serverUris.isEmpty()) {
            AlertDialog.Builder(this).setMessage("هنوز Could not retrieve server listه است. ابتدا Scan Servers را اجرا کن.")
                .setPositiveButton("Scan", null).show()
            return
        }
        val labels = serverUris.mapIndexed { i, uri ->
            val selected = if (uri == selectedUri) " ✓" else ""
            "${i + 1}. ${serverHost(uri)}:$selected"
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Select Server").setItems(labels) { _, which ->
            selectedUri = serverUris[which]
            selectedLatency = null
            renderInfo()
            Toast.makeText(this, "سرور انتخاب شد؛ برای اتصال، Auto Connect را بزن.", Toast.LENGTH_SHORT).show()
        }.setNegativeButton("Close", null).show()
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
                if (candidates.isEmpty()) throw IllegalStateException("Could not retrieve server list")

                val measured = measureCandidates(candidates.take(32))
                val ordered = AdaptiveConnectionPlanner.rank(
                    candidates = candidates,
                    tcpLatencyMs = measured.toMap(),
                    health = ServerHealthRegistry.ledger.snapshot(),
                    selectedUri = selectedUri
                ).take(12)
                if (ordered.isEmpty()) throw IllegalStateException("No servers available to test")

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
                if (success == null) failure = "Connection not verified. Engine status: ${RahgozarVpnService.lastStatus}؛ تشخیص network: ${RahgozarVpnService.lastDiagnosisSummary}"
            } catch (e: Exception) {
                failure = e.message ?: "Connection error"
            } finally {
                runOnUiThread {
                    val connectedUri = success
                    if (connectedUri != null) {
                        selectedUri = connectedUri
                        selectedLatency = successLatency
                        connectedAt = System.currentTimeMillis()
                        state = UiState.ON
                        renderState()
                        Toast.makeText(this, "Connection verified", Toast.LENGTH_LONG).show()
                    } else {
                        state = UiState.OFF
                        renderState()
                        renderInfo(failure ?: "Connection failed")
                        Toast.makeText(this, failure ?: "Connection failed", Toast.LENGTH_LONG).show()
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
        RahgozarVpnService.lastStatus = "Starting engine for a new server"
        RahgozarVpnService.lastDiagnosisSummary = "Waiting for tunnel verification"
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
            if (RahgozarVpnService.lastStatus.startsWith("Connection error")) return false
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
            Toast.makeText(this, "برای Speed Test ابتدا VPN را وصل کن.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!busy.compareAndSet(false, true)) return
        setBusy(true)
        thread(name = "vpn-speed-test") {
            var result = "Speed Test ناموفق بود"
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
                result = "Estimated download speed: %.2f Mbps".format(mbps)
            } catch (e: Exception) { result = "Speed test error: ${e.message ?: "network"}" }
            runOnUiThread {
                renderInfo(result)
                Toast.makeText(this, result, Toast.LENGTH_LONG).show()
                setBusy(false)
            }
            busy.set(false)
        }
    }

    private fun showSettings() {
        val items = arrayOf("VPN Service Status", "About")
        AlertDialog.Builder(this).setTitle("Settings").setItems(items) { _, which ->
            if (which == 0) {
                AlertDialog.Builder(this).setTitle("Service Status")
                    .setMessage("Engine status: ${RahgozarVpnService.lastStatus}\nVPN tunnel: ${if (isVpnTransportActive()) "Active" else "غیرActive"}")
                    .setPositiveButton("OK", null).show()
            } else {
                AlertDialog.Builder(this).setTitle("Rahgozar VPN")
                    .setMessage("رابط کاربری رهگذر؛ موتور اتصال sing-box. سرورهای عمومی ناشناس‌اند و برای حساب‌های حساس توصیه نمی‌شوند.")
                    .setPositiveButton("OK", null).show()
            }
        }.setNegativeButton("Close", null).show()
    }

    private fun setStatus(next: UiState, message: String? = null) {
        state = next
        renderState()
        if (message != null && ::webView.isInitialized && uiReady) webView.evaluateJavascript("window.rahgozarSetStatus && window.rahgozarSetStatus(${JSONObject.quote(message)})", null)
    }

    private fun setBusy(value: Boolean) {
        if (::webView.isInitialized && uiReady) webView.evaluateJavascript("window.rahgozarSetBusy && window.rahgozarSetBusy($value)", null)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN && pendingAutoConnect) {
            pendingAutoConnect = false
            if (resultCode == RESULT_OK) autoConnect() else Toast.makeText(this, "VPN permission was not granted", Toast.LENGTH_SHORT).show()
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
        canvas.drawText(if (connected) "Tap to disconnect" else "Tap to connect",
            cx, height - 5f * resources.displayMetrics.density, p)
    }

    override fun onDetachedFromWindow() {
        rotation.cancel()
        breathing.cancel()
        super.onDetachedFromWindow()
    }
}