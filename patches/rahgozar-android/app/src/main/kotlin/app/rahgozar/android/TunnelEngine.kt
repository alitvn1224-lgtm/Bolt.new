package app.rahgozar.android

import android.net.VpnService

interface TunnelEngine {
    fun start(service: VpnService, serverUri: String)
    fun stop()
}
