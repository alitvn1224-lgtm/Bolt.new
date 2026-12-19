package app.rahgozar.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibboxStringArrayTest {
    @Test
    fun reportsTotalLengthAndIteratesEveryNetworkValue() {
        val values = LibboxStringArray(listOf("wlan0", "rmnet_data0").iterator())

        assertEquals(2, values.len())
        assertTrue(values.hasNext())
        assertEquals("wlan0", values.next())
        assertEquals(2, values.len())
        assertTrue(values.hasNext())
        assertEquals("rmnet_data0", values.next())
        assertFalse(values.hasNext())
    }

    @Test
    fun emptyArrayReportsZeroAndHasNoNextValue() {
        val values = LibboxStringArray(emptyList<String>().iterator())

        assertEquals(0, values.len())
        assertFalse(values.hasNext())
    }
}
