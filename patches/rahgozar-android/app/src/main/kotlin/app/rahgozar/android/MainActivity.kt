package app.rahgozar.android

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.Intent
import android.graphics.*
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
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
    @Volatile private var scanInProgress = false
    @Volatile private var scanWorker: Thread? = null
    private val scanCancelRequested = AtomicBoolean(false)
    private lateinit var webView: WebView
    private var uiReady = false
    @Volatile private var activityDestroyed = false
    private val handler = Handler(Looper.getMainLooper())
    // Public community feeds. They are untrusted candidates, not guaranteed working VPNs.
    // Prefer multi-protocol sources so sing-box can try VLESS/Reality, VMess, Trojan,
    // Shadowsocks, Hysteria2 and TUIC profiles rather than only VLESS.
    private val sources = listOf(
        "https://raw.githubusercontent.com/morpheusadam/v2ray-config/main/subs/bundles/best.txt",
        "https://cdn.jsdelivr.net/gh/morpheusadam/v2ray-config@main/subs/bundles/best.txt",
        "https://raw.githubusercontent.com/morpheusadam/v2ray-config/main/subs/bundles/iran.txt",
        "https://cdn.jsdelivr.net/gh/morpheusadam/v2ray-config@main/subs/bundles/iran.txt",
        // Independently measured nodes, refreshed every six hours.
        "https://radarhub.top/v2ray.txt",
        // GitHub-hosted snapshot of NodesRadar's independently tested top nodes.
        "https://raw.githubusercontent.com/nodesradar/nodesradar-en/main/README.md",
        "https://cdn.jsdelivr.net/gh/nodesradar/nodesradar-en@main/README.md",
        "https://raw.githubusercontent.com/wiki/gfpcom/free-proxy-list/lists/vless.txt",
        "https://raw.githubusercontent.com/wiki/gfpcom/free-proxy-list/lists/vmess.txt",
        "https://raw.githubusercontent.com/wiki/gfpcom/free-proxy-list/lists/trojan.txt",
        "https://raw.githubusercontent.com/wiki/gfpcom/free-proxy-list/lists/shadowsocks.txt",
        "https://raw.githubusercontent.com/wiki/gfpcom/free-proxy-list/lists/hysteria2.txt",
        "https://raw.githubusercontent.com/wiki/gfpcom/free-proxy-list/lists/tuic.txt"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { installCrashDiagnostics() }
            .onFailure { Log.e("RahgozarStartup", "Crash diagnostics initialization failed", it) }
        window.statusBarColor = Color.rgb(2, 7, 7)
        window.navigationBarColor = Color.rgb(0, 35, 25)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        window.decorView.systemUiVisibility = 0
        runCatching { ServerHealthStore.initialize(this) }
            .onFailure { Log.e("RahgozarStartup", "Health store initialization failed", it) }
        try {
            setContentView(buildScreen())
        } catch (error: Exception) {
            Log.e("RahgozarStartup", "Home screen initialization failed", error)
            setContentView(buildStartupErrorScreen(error))
        }
        renderState()
        handler.post(statusTicker)
        thread(name = "vpn-state-restore") {
            val active = runCatching { isVpnTransportActive() && probeTunnel() }
                .onFailure { Log.e("RahgozarStartup", "VPN state restore failed", it) }
                .getOrDefault(false)
            runOnUiThread {
                state = if (active) UiState.ON else UiState.OFF
                if (active) connectedAt = 0L // The previous session start time is unavailable.
                renderState()
            }
        }
    }

    private fun buildStartupErrorScreen(error: Exception): View {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            setBackgroundColor(Color.rgb(1, 16, 11))
        }
        layout.addView(TextView(this).apply {
            text = "Rahgozar could not initialize its home screen.\n\n${error.javaClass.simpleName}: ${error.message ?: "Unknown error"}"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
        })
        layout.addView(Button(this).apply {
            text = "Retry"
            setOnClickListener { recreate() }
        })
        return layout
    }

    private fun dispatchBridgeAction(name: String, action: () -> Unit) {
        runOnUiThread {
            if (activityDestroyed || isFinishing) return@runOnUiThread
            try {
                action()
            } catch (error: Exception) {
                Log.e("RahgozarBridge", "Native action failed: $name", error)
                state = if (isVpnTransportActive()) UiState.ON else UiState.OFF
                renderState()
                Toast.makeText(this, "$name failed: ${error.message ?: error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroy() {
        activityDestroyed = true
        uiReady = false
        handler.removeCallbacks(statusTicker)
        if (::webView.isInitialized) {
            runCatching {
                webView.stopLoading()
                webView.removeJavascriptInterface("Rahgozar")
                webView.destroy()
            }.onFailure { Log.w("RahgozarWebView", "WebView cleanup failed", it) }
        }
        super.onDestroy()
    }

    /**
     * Keep the last uncaught app exception on-device so the next launch can show
     * the real stack trace instead of leaving the user with Android's generic
     * "app has a bug" dialog. The original Android crash handler still runs.
     */
    /**
     * Android 11+ keeps process-exit records, including native crash and ANR
     * traces. Capture the previous abnormal exit on next launch so native
     * libbox crashes are diagnosable too (the Java uncaught handler cannot see SIGSEGV).
     */
    private fun capturePreviousProcessExit(prefs: android.content.SharedPreferences) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val lastSeen = prefs.getLong("last_exit_timestamp", 0L)
        val exitInfo = runCatching {
            getSystemService(android.app.ActivityManager::class.java)
                .getHistoricalProcessExitReasons(packageName, 0, 10)
                .asSequence()
                .filter { it.timestamp > lastSeen }
                .filter {
                    it.reason in setOf(
                        android.app.ApplicationExitInfo.REASON_CRASH,
                        android.app.ApplicationExitInfo.REASON_CRASH_NATIVE,
                        android.app.ApplicationExitInfo.REASON_ANR,
                        android.app.ApplicationExitInfo.REASON_LOW_MEMORY,
                        android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE
                    )
                }
                .maxByOrNull { it.timestamp }
        }.onFailure {
            Log.w("RahgozarCrash", "Could not read previous Android process exit", it)
        }.getOrNull() ?: return

        val reason = when (exitInfo.reason) {
            android.app.ApplicationExitInfo.REASON_CRASH -> "Java/Kotlin crash"
            android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash (for example SIGSEGV/SIGABRT)"
            android.app.ApplicationExitInfo.REASON_ANR -> "Application not responding (ANR)"
            android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "System terminated the app for low memory"
            android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "System terminated the app for excessive resource use"
            else -> "Abnormal process exit (" + exitInfo.reason + ")"
        }
        val trace = runCatching {
            exitInfo.traceInputStream?.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(2048)
                var total = 0
                while (total < 8192) {
                    val count = input.read(buffer, 0, minOf(buffer.size, 8192 - total))
                    if (count <= 0) break
                    output.write(buffer, 0, count)
                    total += count
                }
                output.toString(Charsets.UTF_8.name())
            }
        }.onFailure {
            Log.w("RahgozarCrash", "Could not read system crash trace", it)
        }.getOrNull()

        val report = buildString {
            append("Previous Android process exit\n")
            append("Reason: ").append(reason).append('\n')
            append("Timestamp: ").append(exitInfo.timestamp).append('\n')
            append("Status: ").append(exitInfo.status).append('\n')
            append("Description: ").append(exitInfo.description ?: "—").append('\n')
            append("PSS: ").append(exitInfo.pss).append(" KB; RSS: ").append(exitInfo.rss).append(" KB")
            if (!trace.isNullOrBlank()) append("\n\nSystem trace:\n").append(trace)
        }
        prefs.edit()
            .putString("last_uncaught", report.take(12000))
            .putLong("last_uncaught_at", exitInfo.timestamp)
            .putLong("last_exit_timestamp", exitInfo.timestamp)
            .commit()
    }

    private fun installCrashDiagnostics() {
        val prefs = getSharedPreferences("rahgozar_diagnostics", Context.MODE_PRIVATE)
        capturePreviousProcessExit(prefs)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                prefs.edit()
                    .putString("last_uncaught", android.util.Log.getStackTraceString(error).take(12000))
                    .putLong("last_uncaught_at", System.currentTimeMillis())
                    .commit()
            }
            previous?.uncaughtException(thread, error)
        }
        val report = prefs.getString("last_uncaught", null)
        if (!report.isNullOrBlank()) {
            handler.post {
                if (!isFinishing && !isDestroyed) {
                    AlertDialog.Builder(this)
                        .setTitle("Previous crash report")
                        .setMessage(report)
                        .setPositiveButton("Close") { _, _ ->
                            prefs.edit().remove("last_uncaught").remove("last_uncaught_at").apply()
                        }
                        .setNegativeButton("Keep", null)
                        .show()
                }
            }
        }
    }

    private val statusTicker = object : Runnable {
        override fun run() {
            try {
                if (state == UiState.ON && !isVpnTransportActive()) {
                    state = UiState.OFF
                    connectedAt = 0L
                    renderState()
                }
                if (state == UiState.ON) renderInfo()
            } catch (error: Throwable) {
                Log.e("RahgozarTicker", "Status refresh failed", error)
            } finally {
                if (!isFinishing && !isDestroyed) handler.postDelayed(this, 1000)
            }
        }
    }

    private fun buildScreen(): View {
        webView = WebView(this).apply {
            setBackgroundColor(Color.rgb(1, 3, 2))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.useWideViewPort = false
            settings.loadWithOverviewMode = false
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addJavascriptInterface(UiBridge(), "Rahgozar")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    installUiBindings()
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: android.webkit.WebResourceRequest?
                ): Boolean {
                    val target = request?.url ?: return true
                    return target.scheme != "file" || target.path != "/android_asset/VPN Home Screen.html"
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: android.webkit.WebResourceRequest?,
                    error: android.webkit.WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        runOnUiThread {
                            Toast.makeText(this@MainActivity, "Unable to load the home screen.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            loadUrl("file:///android_asset/VPN%20Home%20Screen.html")
        }
        return webView
    }

    private fun installUiBindings() {
        val script = """
            (function () {
              if (window.__rahgozarUiBootstrapStarted) return;
              window.__rahgozarUiBootstrapStarted = true;
              var attempts = 0;
              function installWhenReady() {
                const root = document.querySelector('[data-document-role="page"]');
                if (!root) {
                  if (++attempts < 120) window.setTimeout(installWhenReady, 100);
                  else if (window.Rahgozar) window.Rahgozar.uiLoadFailed("The reference screen did not finish loading.");
                  return;
                }
                let viewport = document.querySelector('meta[name="viewport"]');
                if (!viewport) {
                  viewport = document.createElement('meta');
                  viewport.name = 'viewport';
                  document.head.appendChild(viewport);
                }
                viewport.content = 'width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no';
                document.documentElement.style.cssText += 'width:100%;height:100%;overflow:hidden;';
                document.body.style.cssText += 'width:100vw;height:100dvh;min-height:0;margin:0;overflow:hidden;display:flex;align-items:center;justify-content:center;';
                root.style.setProperty('width', '390px', 'important');
                root.style.setProperty('height', '844px', 'important');
                root.style.setProperty('max-width', 'none', 'important');
                root.style.setProperty('max-height', 'none', 'important');
                root.style.setProperty('flex', 'none', 'important');
                root.style.setProperty('transform-origin', 'center center', 'important');
                const fit = function () {
                  const w = Math.max(1, window.innerWidth || document.documentElement.clientWidth);
                  const h = Math.max(1, window.innerHeight || document.documentElement.clientHeight);
                  root.style.setProperty('transform', 'scale(' + Math.min(w / 390, h / 844) + ')', 'important');
                };
                fit();
                window.addEventListener('resize', fit, { passive: true });
                if (window.visualViewport) window.visualViewport.addEventListener('resize', fit, { passive: true });

                const status = Array.from(root.querySelectorAll('span')).find(function (e) { return e.textContent.trim() === 'Not Connected'; });
                if (status) status.id = 'rgStatus';
                const actions = {
                  'Select Server': 'selectServer',
                  'Scan Servers': 'scanServers',
                  'Auto Connect': 'autoConnect',
                  'Speed Test': 'speedTest',
                  'Settings': 'settings'
                };
                const buttons = Array.from(root.querySelectorAll('button'));

                // Route the five home-screen actions to Android. The HTML file is
                // an approved visual reference and contains standalone preview
                // handlers; capture these clicks before those handlers can run.
                const nativeHomeActions = {
                  scan: 'scanServers',
                  servers: 'selectServer',
                  speed: 'speedTest',
                  auto: 'autoConnect',
                  settings: 'settings'
                };
                root.querySelectorAll('button.action[data-page]').forEach(function (button) {
                  button.addEventListener('click', function (event) {
                    const action = nativeHomeActions[button.getAttribute('data-page')];
                    if (!action) return;
                    event.preventDefault();
                    event.stopImmediatePropagation();
                    if (window.Rahgozar && typeof window.Rahgozar[action] === 'function') {
                      window.Rahgozar[action]();
                    } else {
                      console.error('Rahgozar native bridge unavailable for action:', action);
                      if (window.Rahgozar && typeof window.Rahgozar.uiLoadFailed === 'function') {
                        window.Rahgozar.uiLoadFailed('Native Android controls are unavailable. Please restart the app.');
                      }
                    }
                  }, true);
                });

                buttons.forEach(function (button) {
                  const label = button.textContent.replace(/\s+/g, ' ').trim();
                  const action = button.dataset.rgAction || actions[label];
                  if (!action || button.dataset.rgBound === '1') return;
                  button.dataset.rgBound = '1';
                  button.addEventListener('click', function () {
                    if (window.Rahgozar && typeof window.Rahgozar[action] === 'function') window.Rahgozar[action]();
                  });
                });
                // The HTML screen owns the orb click/keyboard handler; do not bind it twice.
                const title = Array.from(root.querySelectorAll('div')).find(function (e) {
                  return e.textContent.replace(/\s+/g, ' ').trim() === 'Connection Info';
                });
                const grid = title ? title.nextElementSibling : null;
                if (grid) {
                  grid.id = 'rgInfoGrid';
                  Array.from(grid.children).forEach(function (e) {
                    const label = e.textContent.trim();
                    if (label.indexOf('Server:') === 0) e.id = 'rgServer';
                    else if (label.indexOf('Country:') === 0) e.id = 'rgCountry';
                    else if (label.indexOf('Duration:') === 0) e.id = 'rgDuration';
                    else if (label.indexOf('Ping:') === 0) e.id = 'rgPing';
                  });
                }
                window.rahgozarSetStatus = function (label) {
                  const e = document.getElementById('rgStatus');
                  const dot = document.getElementById('statusDot');
                  const hint = document.getElementById('hint');
                  const orb = document.getElementById('orb');
                  const connected = label === 'Connected';
                  const transitioning = label === 'Connecting...' || label === 'Disconnecting...';
                  if (e) {
                    e.textContent = label;
                    e.style.color = connected ? '#ff7a85' : '#eef2f6';
                  }
                  if (dot) {
                    const color = connected ? '#ff7a85' : transitioning ? '#f5c46b' : '#5ff2d2';
                    dot.style.background = color;
                    dot.style.boxShadow = '0 0 12px ' + color;
                  }
                  if (hint) hint.textContent = connected ? 'Tap to Disconnect' : transitioning ? label : 'Tap to Connect';
                  if (orb) {
                    orb.setAttribute('aria-pressed', String(connected));
                    orb.setAttribute('aria-label', connected ? 'Tap to disconnect' : transitioning ? label : 'Tap to connect');
                  }
                };
                window.rahgozarSetInfo = function (server, country, duration, ping, extra) {
                  const put = function (id, value) { const e = document.getElementById(id); if (e) e.textContent = value; };
                  put('rgServer', 'Server: ' + server);
                  put('rgCountry', 'Country: ' + country);
                  put('rgDuration', 'Duration: ' + duration);
                  put('rgPing', 'Ping: ' + ping);
                  let x = document.getElementById('rgExtra');
                  if (extra) {
                    if (!x && grid) {
                      x = document.createElement('div');
                      x.id = 'rgExtra';
                      x.style.gridColumn = '1 / -1';
                      grid.appendChild(x);
                    }
                    if (x) x.textContent = extra;
                  } else if (x) x.remove();
                };
                window.rahgozarSetBusy = function (busy) {
                  buttons.forEach(function (button) {
                    // Keep the Scan action available while scanning so the user
                    // can tap it again to cancel the current scan.
                    const isScanAction = button.getAttribute('data-page') === 'scan' ||
                      button.dataset.rgAction === 'scanServers' ||
                      button.textContent.replace(/\\s+/g, ' ').trim() === 'Scan Servers';
                    button.disabled = !!busy && !isScanAction;
                    button.style.opacity = busy && !isScanAction ? '.55' : '1';
                  });
                };
                window.rahgozarSetAutoPreferences = function (autoSelect, autoReconnect) {
                  const select = document.getElementById('autoServer');
                  const reconnect = document.getElementById('autoReconnect');
                  if (select) select.classList.toggle('on', !!autoSelect);
                  if (reconnect) reconnect.classList.toggle('on', !!autoReconnect);
                };
                const applyAuto = document.getElementById('applyAuto');
                if (applyAuto && applyAuto.dataset.rgBound !== '1') {
                  applyAuto.dataset.rgBound = '1';
                  applyAuto.addEventListener('click', function (event) {
                    event.stopImmediatePropagation();
                    const selectButton = document.getElementById('autoServer');
                    const reconnectButton = document.getElementById('autoReconnect');
                    const autoSelect = !!(selectButton && selectButton.classList.contains('on'));
                    const autoReconnect = !!(reconnectButton && reconnectButton.classList.contains('on'));
                    if (window.Rahgozar && typeof window.Rahgozar.saveAutoPreferences === 'function') {
                      window.Rahgozar.saveAutoPreferences(autoSelect, autoReconnect);
                    }
                  }, true);
                }
                if (window.Rahgozar) window.Rahgozar.uiReady();
              }
              installWhenReady();
            })();
        """.trimIndent()
        webView.evaluateJavascript(script, null)
    }

    private inner class UiBridge {
        @JavascriptInterface fun uiReady() {
            runOnUiThread {
                uiReady = true
                renderState()
                renderInfo()
                setBusy(busy.get())
                renderAutoPreferences()
                maybeStartCiRemoteAutoConnect()
            }
        }
        @JavascriptInterface fun uiLoadFailed(message: String) {
            runOnUiThread { Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show() }
        }
        @JavascriptInterface fun selectServer() {
            dispatchBridgeAction("Select server") { this@MainActivity.showServerPicker() }
        }
        @JavascriptInterface fun scanServers() {
            dispatchBridgeAction("Server scan") { this@MainActivity.scanServers() }
        }
        @JavascriptInterface fun autoConnect() {
            dispatchBridgeAction("Auto connect") { this@MainActivity.autoConnect() }
        }
        @JavascriptInterface fun speedTest() {
            dispatchBridgeAction("Speed test") { this@MainActivity.runSpeedTest() }
        }
        @JavascriptInterface fun settings() {
            dispatchBridgeAction("Settings") { this@MainActivity.showSettings() }
        }
        @JavascriptInterface fun toggleVpn() {
            dispatchBridgeAction("VPN toggle") { this@MainActivity.toggleVpn() }
        }
        @JavascriptInterface fun saveAutoPreferences(autoSelect: Boolean, autoReconnect: Boolean) {
            getSharedPreferences("rahgozar_settings", Context.MODE_PRIVATE).edit()
                .putBoolean("auto_select_best_server", autoSelect)
                .putBoolean("auto_reconnect", autoReconnect)
                .apply()
            runOnUiThread {
                if (!activityDestroyed) Toast.makeText(this@MainActivity, "Preferences saved", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun renderAutoPreferences() {
        if (activityDestroyed || !::webView.isInitialized || !uiReady) return
        val prefs = getSharedPreferences("rahgozar_settings", Context.MODE_PRIVATE)
        val autoSelect = prefs.getBoolean("auto_select_best_server", true)
        val autoReconnect = prefs.getBoolean("auto_reconnect", false)
        webView.evaluateJavascript(
            "window.rahgozarSetAutoPreferences && window.rahgozarSetAutoPreferences($autoSelect,$autoReconnect)",
            null
        )
    }

    private fun renderState() {
        if (activityDestroyed) return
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
        if (activityDestroyed) return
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
        // The same home-screen scan action is a start/stop toggle. Cancellation
        // interrupts invokeAll, which cancels outstanding feed/probe futures.
        if (scanInProgress) {
            scanCancelRequested.set(true)
            scanWorker?.interrupt()
            setStatus(if (isVpnTransportActive()) UiState.ON else UiState.OFF, "Stopping server scan…")
            Toast.makeText(this, "Stopping server scan…", Toast.LENGTH_SHORT).show()
            return
        }
        if (!busy.compareAndSet(false, true)) return
        scanCancelRequested.set(false)
        scanInProgress = true
        setBusy(true)
        setStatus(if (isVpnTransportActive()) UiState.ON else UiState.OFF, "Scanning servers… Tap Scan Servers again to stop.")
        val worker = thread(name = "vpn-server-scan", start = false) {
            var found: List<String> = emptyList()
            var measured: List<Pair<String, Long>> = emptyList()
            var failure: String? = null
            try {
                found = fetchCandidatesWithRetry { scanCancelRequested.get() }
                if (!scanCancelRequested.get()) measured = measureCandidates(found.take(MAX_TCP_PROBE_CANDIDATES))
                if (found.isEmpty() && !scanCancelRequested.get()) failure = "No server profiles could be downloaded. Check the internet connection and try again."
            } catch (error: Throwable) {
                if (!scanCancelRequested.get()) {
                    Log.e("RahgozarScan", "Server scan failed", error)
                    failure = error.message ?: error.javaClass.simpleName
                }
            }
            runOnUiThread {
                if (activityDestroyed) {
                    scanInProgress = false
                    scanWorker = null
                    busy.set(false)
                    return@runOnUiThread
                }
                try {
                    if (scanCancelRequested.get()) {
                        Toast.makeText(this, "Server scan stopped. Found ${found.size} profiles so far.", Toast.LENGTH_LONG).show()
                    } else {
                        serverUris = found
                        selectedLatency = measured.firstOrNull { it.first == selectedUri }?.second?.takeIf { it >= 0L }
                        state = if (isVpnTransportActive()) UiState.ON else UiState.OFF
                        renderState()
                        when {
                            failure != null -> {
                                renderInfo("Scan failed: $failure")
                                AlertDialog.Builder(this)
                                    .setTitle("Server scan failed")
                                    .setMessage(failure)
                                    .setPositiveButton("OK", null)
                                    .show()
                            }
                            measured.isNotEmpty() -> {
                                val tcpCount = measured.count { it.second >= 0L }
                                val udpCount = measured.count { it.second < 0L }
                                Toast.makeText(this, "Found ${found.size} profiles; TCP responsive: $tcpCount; UDP profiles awaiting tunnel test: $udpCount", Toast.LENGTH_LONG).show()
                                showMeasuredServers(measured)
                            }
                            else -> {
                                val message = "Found ${found.size} profiles, but none responded to the TCP check."
                                renderInfo(message)
                                AlertDialog.Builder(this).setTitle("No responsive servers")
                                    .setMessage(message).setPositiveButton("OK", null).show()
                            }
                        }
                    }
                } catch (error: Throwable) {
                    Log.e("RahgozarScan", "Could not display scan results", error)
                } finally {
                    scanInProgress = false
                    scanWorker = null
                    scanCancelRequested.set(false)
                    setBusy(false)
                    busy.set(false)
                }
            }
        }
        scanWorker = worker
        worker.start()
    }

    private fun showMeasuredServers(measured: List<Pair<String, Long>>) {
        val labels = measured.mapIndexed { i, item ->
            val label = if (item.second < 0L) "UDP profile • tunnel test on connect" else "${item.second} ms TCP"
            "${i + 1}. ${serverHost(item.first)}  •  $label"
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Discovered Server Profiles")
            .setItems(labels) { _, which ->
                selectedUri = measured[which].first
                selectedLatency = measured[which].second.takeIf { it >= 0L }
                renderInfo()
            }.setNegativeButton("Close", null).show()
    }

    private fun showServerPicker() {
        if (serverUris.isEmpty()) {
            AlertDialog.Builder(this).setMessage("No server list yet. Run Scan Servers first.")
                .setPositiveButton("Scan") { _, _ -> scanServers() }.show()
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
            Toast.makeText(this, "Server selected. Tap Auto Connect to connect.", Toast.LENGTH_SHORT).show()
        }.setNegativeButton("Close", null).show()
    }

    private fun autoConnect() {
        if (!busy.compareAndSet(false, true)) return
        val permission = VpnService.prepare(this)
        if (permission != null) {
            if (isCiRemoteMode()) {
                Log.e("RahgozarConnect", "RAHGOZAR_REMOTE_E2E_NO_ROUTE result=VPN permission was not pre-authorized in CI")
                busy.set(false)
                setBusy(false)
                return
            }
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
            // Preserve the last real engine/tunnel failure before stopVpn() resets
            // the service status to "متوقف". Otherwise the UI hides the root cause.
            var lastEngineFailure: String? = null
            var lastTunnelFailure: String? = null
            try {
                val candidates = if (serverUris.isNotEmpty()) {
                    val chosen = selectedUri
                    (listOfNotNull(chosen) + serverUris.filter { it != chosen }).distinct()
                } else fetchCandidatesWithRetry()
                serverUris = candidates
                if (candidates.isEmpty()) throw IllegalStateException("Could not retrieve server list")

                val measured = measureCandidates(candidates.take(MAX_TCP_PROBE_CANDIDATES))
                val autoSelectBest = getSharedPreferences("rahgozar_settings", Context.MODE_PRIVATE)
                    .getBoolean("auto_select_best_server", true)
                val attemptLimit = if (isCiRemoteMode()) {
                    intent.getIntExtra("ci_max_attempts", 6).coerceIn(1, 8)
                } else {
                    MAX_CONNECTION_ATTEMPTS
                }
                val ordered = if (autoSelectBest) {
                    AdaptiveConnectionPlanner.rank(
                        candidates = candidates,
                        tcpLatencyMs = measured.filter { it.second >= 0L }.toMap(),
                        health = ServerHealthRegistry.ledger.snapshot(currentNetworkContextKey()),
                        selectedUri = selectedUri
                    ).take(attemptLimit)
                } else {
                    (listOfNotNull(selectedUri) + candidates.filter { it != selectedUri })
                        .distinct()
                        .take(attemptLimit)
                }
                if (ordered.isEmpty()) throw IllegalStateException("No servers available to test")

                val pending = ordered.toMutableList()
                var attemptsMade = 0
                Log.i("RahgozarConnect", "Starting batch: candidates=${candidates.size}, measured=${measured.size}, attempts=${pending.size}")
                while (pending.isNotEmpty() && attemptsMade < attemptLimit) {
                    val uri = pending.removeAt(0)
                    val attemptNumber = attemptsMade + 1
                    attemptsMade++
                    val attemptStartedAt = System.nanoTime()
                    val profileType = uri.substringBefore("://", "unknown").lowercase()
                    runOnUiThread {
                        setStatus(UiState.CONNECTING, "Testing server ${attemptNumber} of ${ordered.size}…")
                    }
                    val tunnelTimeoutMs = if (profileType in setOf("hysteria2", "hy2", "tuic", "naive+quic")) {
                        15_000L
                    } else {
                        10_000L
                    }
                    Log.i("RahgozarConnect", "Attempt ${attemptNumber}/${ordered.size} started; scheme=$profileType; timeout=${tunnelTimeoutMs}ms")
                    startVpn(uri)
                    if (awaitTunnel(tunnelTimeoutMs)) {
                        ServerHealthRegistry.ledger.recordSuccess(uri, networkContext = currentNetworkContextKey())
                        ServerHealthStore.persist(this@MainActivity)
                        success = uri
                        successLatency = measured.firstOrNull { it.first == uri }?.second?.takeIf { it >= 0L }
                        val fallbacks = pending.toList()
                        val intent = Intent(this, RahgozarVpnService::class.java)
                            .setAction(RahgozarVpnService.ACTION_SET_FALLBACKS)
                            .putStringArrayListExtra(RahgozarVpnService.EXTRA_FALLBACKS, ArrayList(fallbacks))
                        // This service is already in the foreground from ACTION_START.
                        // Do not call startForegroundService for a bookkeeping-only action:
                        // ACTION_SET_FALLBACKS does not create a new foreground notification.
                        startService(intent)
                        break
                    }
                    val elapsedMs = (System.nanoTime() - attemptStartedAt) / 1_000_000L
                    // Snapshot diagnostics before ACTION_STOP changes the status.
                    lastEngineFailure = RahgozarVpnService.lastStatus
                    lastTunnelFailure = RahgozarVpnService.lastDiagnosisSummary
                    Log.w("RahgozarConnect", "Attempt ${attemptNumber}/${ordered.size} failed after ${elapsedMs}ms; engine=${lastEngineFailure}; tunnel=${lastTunnelFailure}")
                    ServerHealthRegistry.ledger.recordFailure(uri, networkContext = currentNetworkContextKey())
                    ServerHealthStore.persist(this@MainActivity)
                    val diagnosis = RahgozarVpnService.lastDiagnosisSnapshot
                    if (diagnosis.measurementCoverage >= 0.2 && diagnosis.failures.isNotEmpty() && pending.isNotEmpty()) {
                        val adapted = InterferenceAwareRoutePlanner.rank(pending, diagnosis, uri)
                        pending.clear()
                        pending.addAll(adapted)
                        Log.i("RahgozarConnect", "Retry order adapted from measured stages: ${diagnosis.failures}")
                    }
                    stopVpn()
                }
                if (success == null) {
                    val engineFailure = lastEngineFailure ?: RahgozarVpnService.lastStatus
                    val tunnelFailure = lastTunnelFailure ?: RahgozarVpnService.lastDiagnosisSummary
                    failure = "Connection not verified. Engine: $engineFailure; network: $tunnelFailure"
                    Log.e("RahgozarConnect", "All ${ordered.size} attempts failed; final engine=$engineFailure; tunnel=$tunnelFailure")
                } else {
                    Log.i("RahgozarConnect", "Connection verified after ${attemptsMade} attempt(s)")
                }
            } catch (e: Exception) {
                failure = e.message ?: "Connection error"
                Log.e("RahgozarConnect", "Connection batch aborted", e)
            } finally {
                if (isCiRemoteMode()) {
                    if (success != null) {
                        val profileType = success.substringBefore("://", "unknown").lowercase()
                        Log.i("RahgozarConnect", "RAHGOZAR_REMOTE_E2E_PASS scheme=$profileType host=${serverHost(success)}")
                    } else {
                        Log.w("RahgozarConnect", "RAHGOZAR_REMOTE_E2E_NO_ROUTE result=${failure ?: "unknown"}")
                    }
                }
                runOnUiThread {
                    if (activityDestroyed) {
                        busy.set(false)
                        return@runOnUiThread
                    }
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
    private var ciRemoteAutoConnectStarted = false

    private fun isCiRemoteMode(): Boolean =
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 && intent.getBooleanExtra("ci_remote_autoconnect", false)

    private fun maybeStartCiRemoteAutoConnect() {
        if (!isCiRemoteMode() || ciRemoteAutoConnectStarted) return
        ciRemoteAutoConnectStarted = true
        handler.postDelayed({
            if (!activityDestroyed && !isFinishing) {
                Log.i("RahgozarConnect", "RAHGOZAR_REMOTE_E2E_BEGIN")
                autoConnect()
            }
        }, 800)
    }

    private fun toggleVpn() {
        if (state == UiState.ON || isVpnTransportActive()) disconnectVpn()
        else autoConnect()
    }

    private fun disconnectVpn() {
        if (!busy.compareAndSet(false, true)) return
        setBusy(true)
        state = UiState.DISCONNECTING
        renderState()
        thread(name = "vpn-disconnect") {
            var failure: String? = null
            try {
                stopVpn()
                val deadline = System.currentTimeMillis() + 7000
                while (System.currentTimeMillis() < deadline && isVpnTransportActive()) Thread.sleep(250)
            } catch (error: Exception) {
                failure = error.message ?: error.javaClass.simpleName
                Log.e("RahgozarDisconnect", "VPN disconnect failed", error)
            } finally {
                busy.set(false)
                if (!activityDestroyed) runOnUiThread {
                    if (activityDestroyed) return@runOnUiThread
                    val stillActive = isVpnTransportActive()
                    state = if (stillActive) UiState.ON else UiState.OFF
                    if (!stillActive) connectedAt = 0L
                    renderState()
                    if (failure != null) Toast.makeText(this, failure, Toast.LENGTH_LONG).show()
                    setBusy(false)
                }
            }
        }
    }

    private fun currentNetworkContextKey(): String = runCatching {
        val manager = getSystemService(ConnectivityManager::class.java)
        val candidates = manager.allNetworks.mapNotNull { manager.getNetworkCapabilities(it) }
            .filterNot { it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
        val capabilities = candidates.firstOrNull {
            it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } ?: candidates.firstOrNull()
        NetworkContextKey.fromCapabilities(capabilities)
    }.getOrElse {
        Log.w("RahgozarNetwork", "Could not inspect current network", it)
        "unknown"
    }

    private fun startVpn(uri: String) {
        // Clear a previous attempt's error and diagnosis before asynchronous startup.
        RahgozarVpnService.lastStatus = "Starting engine for a new server"
        RahgozarVpnService.lastDiagnosisSummary = "Waiting for tunnel verification"
        RahgozarVpnService.lastDiagnosisSnapshot = NetworkDiagnosis(emptySet(), emptyList(), 0.0, false)
        val intent = Intent(this, RahgozarVpnService::class.java)
            .setAction(RahgozarVpnService.ACTION_START)
            .putExtra(RahgozarVpnService.EXTRA_SERVER_URI, uri)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    private fun stopVpn() {
        // Do not start the next candidate while the previous native engine is still releasing TUN.
        RahgozarVpnService.lastStatus = "Stopping VPN service"
        startService(Intent(this, RahgozarVpnService::class.java).setAction(RahgozarVpnService.ACTION_STOP))
        val deadline = System.currentTimeMillis() + 4_000L
        while (RahgozarVpnService.lastStatus != "متوقف" && System.currentTimeMillis() < deadline) {
            Thread.sleep(100L)
        }
        if (RahgozarVpnService.lastStatus != "متوقف") {
            Log.w("RahgozarConnect", "VPN service stop acknowledgement timed out; next candidate may be delayed")
        }
    }

    private fun awaitTunnel(timeoutMs: Long): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val remainingMs = (end - System.currentTimeMillis()).coerceAtLeast(1L).coerceAtMost(2_500L).toInt()
            if (isVpnTransportActive() && TunnelHealthProbe.verify(remainingMs)) return true
            if (RahgozarVpnService.lastStatus.startsWith("Connection error") ||
                RahgozarVpnService.lastStatus.startsWith("خطای اتصال:")) return false
            Thread.sleep(500)
        }
        return false
    }

    private fun isVpnTransportActive(): Boolean = runCatching {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }.onFailure { Log.w("RahgozarNetwork", "VPN state query failed", it) }
        .getOrDefault(false)

    private fun probeTunnel(): Boolean = runCatching {
        isVpnTransportActive() && TunnelHealthProbe.verify()
    }.onFailure { Log.w("RahgozarNetwork", "Tunnel probe failed", it) }
        .getOrDefault(false)

    private fun fetchCandidatesWithRetry(cancelled: () -> Boolean = { false }): List<String> {
        repeat(3) { attempt ->
            if (cancelled() || Thread.currentThread().isInterrupted) return emptyList()
            val candidates = fetchCandidates()
            if (candidates.isNotEmpty()) {
                if (attempt > 0) Log.i("RahgozarFeeds", "Recovered ${candidates.size} profiles after ${attempt + 1} feed rounds")
                return candidates
            }
            Log.w("RahgozarFeeds", "Feed round ${attempt + 1}/3 returned no profiles")
            if (attempt < 2) {
                try { Thread.sleep(1_000L * (attempt + 1)) }
                catch (_: InterruptedException) { Thread.currentThread().interrupt(); return emptyList() }
            }
        }
        return emptyList()
    }

    private fun fetchCandidates(): List<String> {
        // Public subscription feeds can grow very large. Never read an unbounded
        // response into memory: that previously allowed a scan/connect tap to
        // exhaust the Android app process and appear as a generic app crash.
        val executor = Executors.newFixedThreadPool(minOf(16, sources.size))
        try {
            val tasks = sources.map { source ->
                Callable {
                    val host = source.substringAfter("://").substringBefore("/")
                    val connection = URL(source).openConnection() as HttpURLConnection
                    try {
                        connection.connectTimeout = 5000
                        connection.readTimeout = 10_000
                        connection.instanceFollowRedirects = true
                        connection.requestMethod = "GET"
                        connection.setRequestProperty("User-Agent", "Rahgozar-Android/0.4.1")
                        connection.setRequestProperty("Accept", "text/plain,*/*")
                        val code = connection.responseCode
                        if (code !in 200..299) {
                            Log.w("RahgozarFeeds", "source=$host http=$code profiles=0")
                            emptyList()
                        } else {
                            val parsed = connection.inputStream.bufferedReader().use { reader ->
                                val text = StringBuilder()
                                val buffer = CharArray(8192)
                                var remaining = MAX_FEED_CHARS
                                while (remaining > 0) {
                                    val count = reader.read(buffer, 0, minOf(buffer.size, remaining))
                                    if (count < 0) break
                                    text.append(buffer, 0, count)
                                    remaining -= count
                                }
                                ServerScanSupport.parseCandidates(text.toString())
                            }
                            Log.i("RahgozarFeeds", "source=$host http=$code profiles=${parsed.size}")
                            parsed
                        }
                    } catch (error: Exception) {
                        Log.w("RahgozarFeeds", "source=$host failed: ${error.javaClass.simpleName}: ${error.message}")
                        emptyList()
                    } finally {
                        connection.disconnect()
                    }
                }
            }
            val results = executor.invokeAll(tasks, 25, TimeUnit.SECONDS)
            val found = LinkedHashSet<String>()
            results.forEach { future ->
                if (!future.isCancelled) runCatching { found.addAll(future.get()) }
            }
            return found.take(1500)
        } finally {
            executor.shutdownNow()
        }
    }

    private fun measureCandidates(candidates: List<String>): List<Pair<String, Long>> {
        if (candidates.isEmpty()) return emptyList()
        val executor = Executors.newFixedThreadPool(min(24, candidates.size))
        try {
            val tasks = candidates.map { uri ->
                Callable {
                    val profile = runCatching { ProxyProfileParser.parse(uri) }.getOrNull()
                        ?: return@Callable null
                    // TCP cannot measure a UDP transport. Keep valid Hysteria2,
                    // TUIC and Naive-QUIC profiles visible as unverified instead
                    // of silently dropping them from discovery results.
                    val datagramProfile = profile.type == "hysteria2" ||
                        profile.type == "tuic" ||
                        (profile.type == "naive" && profile.naiveQuic)
                    if (datagramProfile) return@Callable uri to -1L
                    val latency = tcpLatency(profile.server, profile.port)
                    if (latency != null) uri to latency else null
                }
            }
            val results = executor.invokeAll(tasks, 7000, TimeUnit.MILLISECONDS)
            return results.mapNotNull { future ->
                if (future.isCancelled) null else runCatching { future.get() }.getOrNull()
            }.sortedWith(compareBy<Pair<String, Long>> { if (it.second < 0L) 1 else 0 }.thenBy { if (it.second < 0L) Long.MAX_VALUE else it.second })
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
            Toast.makeText(this, "Connect the VPN before running a speed test.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!busy.compareAndSet(false, true)) return
        setBusy(true)
        thread(name = "vpn-speed-test") {
            var result = "Speed test failed"
            var connection: HttpURLConnection? = null
            try {
                val url = URL("https://speed.cloudflare.com/__down?bytes=$MAX_SPEED_TEST_BYTES")
                connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 7000
                connection.readTimeout = 12000
                connection.instanceFollowRedirects = true
                val start = System.nanoTime()
                val bytes = connection.inputStream.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (total < MAX_SPEED_TEST_BYTES) {
                        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), MAX_SPEED_TEST_BYTES - total).toInt())
                        if (count < 0) break
                        total += count
                    }
                    total
                }
                val seconds = (System.nanoTime() - start) / 1_000_000_000.0
                val mbps = if (seconds > 0) bytes * 8.0 / seconds / 1_000_000.0 else 0.0
                result = "Estimated download speed: %.2f Mbps".format(mbps)
            } catch (e: Exception) {
                result = "Speed test error: ${e.message ?: "network"}"
                Log.w("RahgozarSpeedTest", "Speed test failed", e)
            } finally {
                connection?.disconnect()
            }
            busy.set(false)
            if (!activityDestroyed) runOnUiThread {
                if (activityDestroyed) return@runOnUiThread
                renderInfo(result)
                Toast.makeText(this, result, Toast.LENGTH_LONG).show()
                setBusy(false)
            }
        }
    }

    private fun showSettings() {
        val items = arrayOf("VPN Service Status", "About")
        AlertDialog.Builder(this).setTitle("Settings").setItems(items) { _, which ->
            if (which == 0) {
                AlertDialog.Builder(this).setTitle("Service Status")
                    .setMessage("Engine: ${RahgozarVpnService.lastStatus}\nVPN tunnel: ${if (isVpnTransportActive()) "Active" else "Inactive"}")
                    .setPositiveButton("OK", null).show()
            } else {
                AlertDialog.Builder(this).setTitle("Rahgozar VPN")
                    .setMessage("Rahgozar uses the sing-box engine. Public servers are untrusted and are not recommended for sensitive accounts.")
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
        if (activityDestroyed) return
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

    companion object {
        private const val REQ_VPN = 1
        private const val MAX_FEED_CHARS = 1_500_000
        private const val MAX_TCP_PROBE_CANDIDATES = 300
        private const val MAX_CONNECTION_ATTEMPTS = 48
        private const val MAX_SPEED_TEST_BYTES = 1_000_000L
    }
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