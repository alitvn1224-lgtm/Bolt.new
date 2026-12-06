package app.rahgozar.android

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Low-rate, bounded HTTPS diagnostics through the currently active Android
 * network route. The probes only contact fixed public connectivity canaries;
 * they do not scan arbitrary hosts or send packet-manipulation payloads.
 */
internal object NetworkPathProbe {
    private data class Canary(val host: String, val path: String)

    private val canaries = listOf(
        Canary("www.gstatic.com", "/generate_204"),
        Canary("cp.cloudflare.com", "/generate_204"),
        Canary("www.cloudflare.com", "/cdn-cgi/trace")
    )

    fun diagnose(timeoutMs: Int = 2_200): NetworkDiagnosis {
        val traces = ArrayList<NetworkProbeTrace>(canaries.size)
        for (canary in canaries) {
            val trace = probe(canary, timeoutMs.coerceIn(500, 5_000))
            traces += trace
            if (trace.dnsResolved == true &&
                trace.tcpConnected == true &&
                trace.tlsHandshakeCompleted == true &&
                trace.httpStatusCode?.let { it in 200..299 } == true &&
                !trace.httpBlockPageDetected
            ) {
                return NetworkFailureClassifier.classify(trace)
            }
        }

        fun aggregate(selector: (NetworkProbeTrace) -> Boolean?): Boolean? {
            val values = traces.mapNotNull(selector)
            return when {
                values.isEmpty() -> null
                values.any { it } -> true
                else -> false
            }
        }

        val aggregateTrace = NetworkProbeTrace(
            dnsResolved = aggregate { it.dnsResolved },
            tcpConnected = aggregate { it.tcpConnected },
            tlsHandshakeCompleted = aggregate { it.tlsHandshakeCompleted },
            httpStatusCode = traces.mapNotNull { it.httpStatusCode }.firstOrNull { it in 200..299 }
                ?: traces.mapNotNull { it.httpStatusCode }.lastOrNull(),
            httpBlockPageDetected = traces.any { it.httpBlockPageDetected },
            udpHandshakeCompleted = null
        )
        return NetworkFailureClassifier.classify(aggregateTrace)
    }

    private fun probe(canary: Canary, timeoutMs: Int): NetworkProbeTrace {
        val addresses = try {
            InetAddress.getAllByName(canary.host)
        } catch (_: Exception) {
            return NetworkProbeTrace(dnsResolved = false)
        }
        if (addresses.isEmpty()) return NetworkProbeTrace(dnsResolved = false)

        var rawSocket: Socket? = null
        var tlsSocket: SSLSocket? = null
        try {
            for (address in addresses.take(2)) {
                val candidate = Socket()
                try {
                    candidate.connect(InetSocketAddress(address, 443), timeoutMs)
                    rawSocket = candidate
                    break
                } catch (_: Exception) {
                    runCatching { candidate.close() }
                }
            }
            if (rawSocket == null) {
                return NetworkProbeTrace(dnsResolved = true, tcpConnected = false)
            }

            val connectedSocket = rawSocket
                ?: return NetworkProbeTrace(dnsResolved = true, tcpConnected = false)
            try {
                val securedSocket = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(connectedSocket, canary.host, 443, true) as SSLSocket
                tlsSocket = securedSocket
                securedSocket.soTimeout = timeoutMs
                securedSocket.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier()
                        .verify(canary.host, securedSocket.session)
                ) {
                    return NetworkProbeTrace(
                        dnsResolved = true,
                        tcpConnected = true,
                        tlsHandshakeCompleted = false
                    )
                }
            } catch (_: Exception) {
                return NetworkProbeTrace(
                    dnsResolved = true,
                    tcpConnected = true,
                    tlsHandshakeCompleted = false
                )
            }

            return try {
                val securedSocket = tlsSocket
                    ?: return NetworkProbeTrace(dnsResolved = true, tcpConnected = true, tlsHandshakeCompleted = false)
                val writer = OutputStreamWriter(securedSocket.outputStream, Charsets.US_ASCII)
                writer.write("GET ${canary.path} HTTP/1.1\r\n")
                writer.write("Host: ${canary.host}\r\n")
                writer.write("Connection: close\r\n")
                writer.write("User-Agent: Rahgozar-Diagnostic/1\r\n")
                writer.write("Accept: */*\r\n\r\n")
                writer.flush()

                val reader = BufferedReader(InputStreamReader(securedSocket.inputStream, Charsets.UTF_8))
                val statusLine = reader.readLine().orEmpty()
                val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
                var contentType = ""
                while (true) {
                    val header = reader.readLine() ?: break
                    if (header.isEmpty()) break
                    if (header.startsWith("Content-Type:", ignoreCase = true)) {
                        contentType = header.substringAfter(':').trim()
                    }
                }
                val body = if (status != 204 && contentType.contains("text", true)) {
                    buildString {
                        repeat(12) {
                            val line = reader.readLine() ?: return@repeat
                            append(line.take(256))
                            append(' ')
                        }
                    }.lowercase()
                } else ""
                val blockPage = status in setOf(403, 451) &&
                    listOf("blocked", "access denied", "filtered", "censored").any { it in body }
                NetworkProbeTrace(
                    dnsResolved = true,
                    tcpConnected = true,
                    tlsHandshakeCompleted = true,
                    httpStatusCode = status,
                    httpBlockPageDetected = blockPage
                )
            } catch (_: Exception) {
                NetworkProbeTrace(
                    dnsResolved = true,
                    tcpConnected = true,
                    tlsHandshakeCompleted = true,
                    httpStatusCode = 0
                )
            }
        } finally {
            runCatching { tlsSocket?.close() }
            runCatching { rawSocket?.close() }
        }
    }
}
