package md.thomas.openoura.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LoggableTest {
    @Test
    fun `the frame that installs the key is never written out`() {
        val key = ByteArray(16) { (it * 17).toByte() }
        val shown = BleTransport.loggable(byteArrayOf(0x24, 0x10) + key)
        assertFalse(shown.contains("1122"))
        assertFalse(shown.contains("eeff"))
        assertEquals("2f012b", BleTransport.loggable(byteArrayOf(0x2f, 0x01, 0x2b)))
        assertEquals("", BleTransport.loggable(ByteArray(0)))
    }
}
