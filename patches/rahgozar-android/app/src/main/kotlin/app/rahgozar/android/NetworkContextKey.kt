package app.rahgozar.android

import android.net.NetworkCapabilities

/**
 * Coarse, privacy-preserving network context. We deliberately do not persist
 * SSIDs, carrier names, BSSIDs, IP addresses, or subscriber identifiers.
 */
internal object NetworkContextKey {
    fun fromTransport(
        wifi: Boolean,
        cellular: Boolean,
        ethernet: Boolean,
        other: Boolean = false
    ): String = when {
        wifi -> "wifi"
        cellular -> "cellular"
        ethernet -> "ethernet"
        other -> "other"
        else -> "unknown"
    }

    fun fromCapabilities(capabilities: NetworkCapabilities?): String {
        if (capabilities == null || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            return "unknown"
        }
        return fromTransport(
            wifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
            cellular = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
            ethernet = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
            other = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_USB)
        )
    }
}
