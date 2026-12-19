package app.rahgozar.android

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import android.net.Network
import android.util.Log
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Low-rate HTTPS diagnostics through either the active VPN route or a selected underlying Android Network.
 * Only fixed public canaries are contacted; no arbitrary host scanning or
 * packet-manipulation payloads are used. A single wall-clock budget bounds
 * DNS, TCP, TLS and HTTP work for the complete diagnostic.
 */
internal object NetworkPathProbe {
    private data class Canary(val host: String, val path: String)

    private val canaries = listOf(
        Canary("www.gstatic.com", "/generate_204"),
        Canary("cp.cloudflare.com", "/generate_204"),
        Canary("example.com", "/")
    )

    fun diagnose(timeoutMs: Int = 6_000): NetworkDiagnosis =
        diagnoseOnNetwork(null, timeoutMs)

    /** Runs the same canaries on a specific non-VPN Android Network. */
    fun diagnose(network: Network, timeoutMs: Int = 6_000): NetworkDiagnosis =
        diagnoseOnNetwork(network, timeoutMs)

    private fun diagnoseOnNetwork(network: Network?, timeoutMs: Int): NetworkDiagnosis {
        val budget = timeoutMs.coerceIn(1_000, 10_000)
        val deadline = System.currentTimeMillis() + budget
        val traces = ArrayList<NetworkProbeTrace>(canaries.size)
        for (canary in canaries) {
            if (remaining(deadline) <= 0) break
            val trace = probe(canary, deadline, network)
            traces += trace
            Log.i(
                "RahgozarProbe",
                "canary=${canary.host} dns=${trace.dnsResolved} poison=${trace.dnsPoisoningSuspected} " +
                    "tcp=${trace.tcpConnected} tls=${trace.tlsHandshakeCompleted} " +
                    "http=${trace.httpStatusCode} block=${trace.httpBlockPageDetected} " +
                    "route=${if (network == null) "active-vpn" else "underlying-network"}"
            )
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
            udpHandshakeCompleted = null,
            dnsPoisoningSuspected = traces.any { it.dnsPoisoningSuspected }
        )
        return NetworkFailureClassifier.classify(aggregateTrace)
    }

    private fun probe(canary: Canary, deadline: Long, network: Network?): NetworkProbeTrace {
        val dnsBudget = remaining(deadline)
        if (dnsBudget <= 0) return NetworkProbeTrace()
        val resolution = resolve(canary.host, dnsBudget, network) ?: return NetworkProbeTrace()
        val addresses = resolution.getOrNull() ?: return NetworkProbeTrace(dnsResolved = false)
        if (addresses.isEmpty()) return NetworkProbeTrace(dnsResolved = false)
        val poisonedDns = addresses.any(::isSuspiciousDnsAnswer)

        var rawSocket: Socket? = null
        var tlsSocket: SSLSocket? = null
        try {
            var tcpAttempted = false
            for (address in selectProbeAddresses(addresses)) {
                val connectBudget = remaining(deadline)
                if (connectBudget <= 0) break
                val candidate = network?.socketFactory?.createSocket() ?: Socket()
                try {
                    tcpAttempted = true
                    candidate.connect(
                        InetSocketAddress(address, 443),
                        connectBudget.coerceAtMost(2_000)
                    )
                    rawSocket = candidate
                    break
                } catch (_: Exception) {
                    runCatching { candidate.close() }
                }
            }
            val connectedSocket = rawSocket
                ?: return NetworkProbeTrace(
                    dnsResolved = true,
                    dnsPoisoningSuspected = poisonedDns,
                    tcpConnected = if (tcpAttempted) false else null
                )

            val tlsBudget = remaining(deadline)
            if (tlsBudget <= 0) {
                return NetworkProbeTrace(dnsResolved = true, dnsPoisoningSuspected = poisonedDns, tcpConnected = true)
            }
            try {
                val securedSocket = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(connectedSocket, canary.host, 443, true) as SSLSocket
                tlsSocket = securedSocket
                securedSocket.soTimeout = tlsBudget
                securedSocket.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier()
                        .verify(canary.host, securedSocket.session)
                ) {
                    return NetworkProbeTrace(
                        dnsResolved = true,
                        dnsPoisoningSuspected = poisonedDns,
                        tcpConnected = true,
                        tlsHandshakeCompleted = false
                    )
                }
            } catch (_: Exception) {
                return NetworkProbeTrace(
                    dnsResolved = true,
                    dnsPoisoningSuspected = poisonedDns,
                    tcpConnected = true,
                    tlsHandshakeCompleted = false
                )
            }

            val httpBudget = remaining(deadline)
            if (httpBudget <= 0) {
                return NetworkProbeTrace(
                    dnsResolved = true,
                    dnsPoisoningSuspected = poisonedDns,
                    tcpConnected = true,
                    tlsHandshakeCompleted = true
                )
            }
            return try {
                val securedSocket = tlsSocket
                    ?: return NetworkProbeTrace(dnsResolved = true, dnsPoisoningSuspected = poisonedDns, tcpConnected = true, tlsHandshakeCompleted = false)
                securedSocket.soTimeout = httpBudget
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
                    dnsPoisoningSuspected = poisonedDns,
                    tcpConnected = true,
                    tlsHandshakeCompleted = true,
                    httpStatusCode = status,
                    httpBlockPageDetected = blockPage
                )
            } catch (_: Exception) {
                NetworkProbeTrace(
                    dnsResolved = true,
                    dnsPoisoningSuspected = poisonedDns,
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

    /** Try one resolved address per family so IPv6-only answers cannot hide a working IPv4 route. */
    internal fun selectProbeAddresses(addresses: Array<InetAddress>): List<InetAddress> =
        addresses.distinctBy { it.address.size }.take(2)

    internal fun isSuspiciousDnsAnswer(address: InetAddress): Boolean {
        val bytes = address.address
        if (bytes.size == 4) {
            val a = bytes[0].toInt() and 0xff
            val b = bytes[1].toInt() and 0xff
            return a == 0 || a == 10 || a == 127 ||
                (a == 169 && b == 254) ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 100 && b in 64..127)
        }
        if (bytes.size == 16) {
            val allZero = bytes.all { it.toInt() == 0 }
            val loopback = bytes.take(15).all { it.toInt() == 0 } && bytes[15].toInt() == 1
            val first = bytes[0].toInt() and 0xff
            val second = bytes[1].toInt() and 0xff
            return allZero || loopback || first in 0xfc..0xfd ||
                (first == 0xfe && (second and 0xc0) == 0x80)
        }
        return true
    }

    private fun resolve(host: String, timeoutMs: Int, network: Network?): Result<Array<InetAddress>>? {
        val task = FutureTask { network?.getAllByName(host) ?: InetAddress.getAllByName(host) }
        val worker = Thread(task, "RahgozarDnsProbe").apply { isDaemon = true }
        worker.start()
        return try {
            Result.success(task.get(timeoutMs.toLong(), TimeUnit.MILLISECONDS))
        } catch (e: TimeoutException) {
            task.cancel(true)
            // DNS was attempted and did not finish within the allotted budget.
            // Report a measured failure rather than "unknown", so retry logic
            // can prefer literal-IP endpoints and alternate resolver paths.
            Result.failure(e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            task.cancel(true)
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun remaining(deadline: Long): Int =
        (deadline - System.currentTimeMillis()).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
}
