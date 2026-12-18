package app.rahgozar.android

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsPoisoningHeuristicTest {
    @Test
    fun selectsOneCanaryAddressPerIpFamily() {
        val ipv6First = InetAddress.getByName("2001:4860:4860::8888")
        val ipv6Second = InetAddress.getByName("2606:4700:4700::1111")
        val ipv4 = InetAddress.getByName("1.1.1.1")
        assertEquals(
            listOf(ipv6First, ipv4),
            NetworkPathProbe.selectProbeAddresses(arrayOf(ipv6First, ipv6Second, ipv4))
        )
    }

    @Test
    fun detectsIranStylePrivateRangeBlockPageAddress() {
        assertTrue(NetworkPathProbe.isSuspiciousDnsAnswer(InetAddress.getByName("10.10.34.35")))
    }

    @Test
    fun detectsOtherNonPublicIpv4Ranges() {
        listOf("192.168.1.1", "172.20.1.1", "127.0.0.1", "169.254.1.1", "100.64.0.1")
            .forEach { assertTrue("$it should be non-public", NetworkPathProbe.isSuspiciousDnsAnswer(InetAddress.getByName(it))) }
    }

    @Test
    fun doesNotFlagOrdinaryPublicAddresses() {
        listOf("1.1.1.1", "8.8.8.8", "93.184.216.34")
            .forEach { assertFalse("$it should be public", NetworkPathProbe.isSuspiciousDnsAnswer(InetAddress.getByName(it))) }
    }

    @Test
    fun detectsIpv6UniqueLocalAndLinkLocalAnswers() {
        assertTrue(NetworkPathProbe.isSuspiciousDnsAnswer(InetAddress.getByName("fd00::1")))
        assertTrue(NetworkPathProbe.isSuspiciousDnsAnswer(InetAddress.getByName("fe80::1")))
    }
}
