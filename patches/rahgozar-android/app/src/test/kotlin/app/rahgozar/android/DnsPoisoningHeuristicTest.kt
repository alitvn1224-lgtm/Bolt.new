package app.rahgozar.android

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsPoisoningHeuristicTest {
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
