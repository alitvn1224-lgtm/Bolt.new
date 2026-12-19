package app.rahgozar.android

import android.app.Activity
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.util.Log
import kotlin.concurrent.thread

/**
 * Debug-only end-to-end harness. CI supplies a local VLESS server and a test
 * profile; this activity grants VPN consent, starts the real service, and
 * verifies HTTPS traffic while Android reports VPN as the active transport.
 */
class VpnE2eTestActivity : Activity() {
    private var serverUri: String = ""
    @Volatile private var testStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        serverUri = intent.getStringExtra(EXTRA_SERVER_URI).orEmpty()
        if (serverUri.isBlank()) {
            finishWithFailure("Missing server_uri test extra")
            return
        }

        val permissionIntent = VpnService.prepare(this)
        if (permissionIntent != null) {
            Log.i(TAG, "Waiting for Android VPN consent")
            startActivityForResult(permissionIntent, REQUEST_VPN)
        } else {
            startTest()
        }
    }

    override fun onResume() {
        super.onResume()
        // The system VPN confirmation can recreate/resume a translucent test
        // activity without reliably delivering the legacy result callback.
        // Re-check the actual grant state on resume; startTest is idempotent.
        if (!testStarted && serverUri.isNotBlank() && VpnService.prepare(this) == null) {
            Log.i(TAG, "VPN permission is available on resume; starting E2E service")
            startTest()
        }
    }

    @Deprecated("Used by this debug-only system VPN consent harness")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_VPN) return
        Log.i(TAG, "VPN consent activity result=$resultCode")
        if (resultCode == RESULT_OK) startTest()
        else finishWithFailure("Android VPN consent was not granted")
    }

    private fun startTest() {
        if (testStarted) return
        testStarted = true
        try {
            val serviceIntent = Intent(this, RahgozarVpnService::class.java).apply {
                action = RahgozarVpnService.ACTION_START
                // Keep the CI marker inside the Intent extra. A # fragment in an adb shell argument can be parsed as a shell comment.
                putExtra(RahgozarVpnService.EXTRA_SERVER_URI, "$serverUri#ci-e2e")
            }
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent)
            else startService(serviceIntent)
            Log.i(TAG, "Started RahgozarVpnService with local VLESS test endpoint")
        } catch (error: Exception) {
            finishWithFailure("Could not start VPN service: ${error.message}")
            return
        }

        thread(name = "rahgozar-e2e-verifier") {
            val deadline = System.currentTimeMillis() + 60_000L
            var lastResult = "Android VPN transport has not become active"
            var lastVpnActive: Boolean? = null
            while (System.currentTimeMillis() < deadline) {
                val vpnActive = runCatching {
                    val manager = getSystemService(ConnectivityManager::class.java)
                    val network = manager.activeNetwork ?: return@runCatching false
                    manager.getNetworkCapabilities(network)
                        ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                }.getOrDefault(false)

                if (lastVpnActive != vpnActive) {
                    Log.i(TAG, "Android VPN active transport=$vpnActive")
                    lastVpnActive = vpnActive
                }
                if (vpnActive) {
                    val diagnosis = try {
                        TunnelHealthProbe.diagnose(10_000).also {
                            Log.i(
                                TAG,
                                "Tunnel probe: healthy=${it.healthy}, verified=${it.verifiedHealthy}, failures=${it.failures}, coverage=${it.measurementCoverage}, hints=${it.recoveryHints}"
                            )
                        }
                    } catch (error: Exception) {
                        Log.e(TAG, "Tunnel probe threw an exception", error)
                        null
                    }
                    if (diagnosis?.healthy == true) {
                        stopVpnService()
                        if (!waitForVpnStopped()) {
                            finishWithFailure("Verified tunnel did not release the Android VPN interface after the E2E probe")
                            return@thread
                        }
                        Log.i(TAG, "RAHGOZAR_E2E_PASS: VPN active, HTTPS canaries passed through the VLESS tunnel, and the test VPN was cleanly released")
                        runOnUiThread { setResult(RESULT_OK); finish() }
                        return@thread
                    }
                    lastResult = diagnosis?.failures?.joinToString()
                        ?: "Tunnel health probe did not return a diagnosis"
                } else {
                    lastResult = "Android active network is not TRANSPORT_VPN; engine=${RahgozarVpnService.lastStatus}"
                }
                try { Thread.sleep(750L) } catch (_: InterruptedException) { break }
            }
            finishWithFailure(lastResult)
        }
    }

    private fun finishWithFailure(reason: String) {
        Log.e(TAG, "RAHGOZAR_E2E_FAIL: $reason; engine=${RahgozarVpnService.lastStatus}; tunnel=${RahgozarVpnService.lastDiagnosisSummary}")
        stopVpnService()
        runOnUiThread { setResult(RESULT_CANCELED); finish() }
    }

    private fun waitForVpnStopped(): Boolean {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            val active = runCatching {
                val manager = getSystemService(ConnectivityManager::class.java)
                val network = manager.activeNetwork ?: return@runCatching false
                manager.getNetworkCapabilities(network)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }.getOrDefault(false)
            if (!active) return true
            try { Thread.sleep(100L) } catch (_: InterruptedException) { return false }
        }
        return false
    }

    private fun stopVpnService() {
        runCatching {
            startService(
                Intent(this, RahgozarVpnService::class.java)
                    .setAction(RahgozarVpnService.ACTION_STOP)
            )
        }.onFailure { Log.w(TAG, "Could not stop E2E VPN service", it) }
    }

    companion object {
        const val EXTRA_SERVER_URI = "server_uri"
        private const val REQUEST_VPN = 931
        private const val TAG = "RahgozarE2E"
    }
}
