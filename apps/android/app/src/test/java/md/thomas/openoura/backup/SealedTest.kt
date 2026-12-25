package md.thomas.openoura.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

class SealedTest {

    @Test
    fun `a backup says itself whether it needs a password`() {
        assertTrue(Sealed.isSealed("OPENOURA1 and more".byteInputStream()))
        assertFalse(Sealed.isSealed("PK\u0003\u0004 a zip".byteInputStream()))
        assertThrows(Sealed.NotABackup::class.java) { Sealed.isSealed("a holiday photo".byteInputStream()) }
        assertThrows(Sealed.NotABackup::class.java) { Sealed.isSealed("".byteInputStream()) }
    }

    @Test
    fun `Drive is told from the phone's own storage`() {
        assertEquals(Backup.Place.DRIVE, Backup.placeOf("com.google.android.apps.docs.storage"))
        assertEquals(Backup.Place.THIS_PHONE, Backup.placeOf("com.android.providers.downloads.documents"))
        assertEquals(Backup.Place.THIS_PHONE, Backup.placeOf("com.android.externalstorage.documents"))
        assertEquals(Backup.Place.ELSEWHERE, Backup.placeOf("com.microsoft.skydrive.content.StorageAccessProvider"))
    }
    private val key = Sealed.key("correct horse", rounds = 1000)

    private fun seal(plain: ByteArray, with: Sealed.Key = key): ByteArray =
        ByteArrayOutputStream().also { Sealed.seal(plain.inputStream(), it, with) }.toByteArray()

    private fun open(sealed: ByteArray, password: String = "correct horse"): ByteArray =
        ByteArrayOutputStream().also { Sealed.open(sealed.inputStream(), it, password) }.toByteArray()

    private fun bytes(size: Int) = Random(7).nextBytes(size)

    @Test
    fun `opens to what went in, at every size around a piece`() {
        for (size in listOf(0, 1, 5000, (1 shl 20) - 1, 1 shl 20, (1 shl 20) + 1, 3 shl 20)) {
            assertArrayEquals("$size bytes", bytes(size), open(seal(bytes(size))))
        }
    }

    @Test
    fun `another password does not open it`() {
        assertThrows(Sealed.WrongPassword::class.java) { open(seal(bytes(100)), "correct house") }
    }

    @Test
    fun `a file that was cut short does not open, wherever it was cut`() {
        val sealed = seal(bytes((2 shl 20) + 10))
        val firstPiece = 37 + 4 + (1 shl 20) + 16
        for (cut in listOf(sealed.size - 1, firstPiece, firstPiece + 2, firstPiece + 4, 40, 37)) {
            assertThrows("cut at $cut", Sealed.WrongPassword::class.java) { open(sealed.copyOf(cut)) }
        }
        assertThrows(Sealed.NotABackup::class.java) { open(sealed.copyOf(20)) }
    }

    @Test
    fun `a changed bit, a swapped piece or an added byte does not open`() {
        val sealed = seal(bytes(3 shl 20))
        for (at in listOf(12, 20, 33, 60, sealed.size - 1)) {
            val changed = sealed.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            assertThrows("byte $at", java.io.IOException::class.java) { open(changed) }
        }
        val piece = 4 + (1 shl 20) + 16
        val head = sealed.copyOf(37)
        val first = sealed.copyOfRange(37, 37 + piece)
        val second = sealed.copyOfRange(37 + piece, 37 + 2 * piece)
        val swapped = head + second + first + sealed.copyOfRange(37 + 2 * piece, sealed.size)
        assertThrows(Sealed.WrongPassword::class.java) { open(swapped) }
        assertThrows(Sealed.WrongPassword::class.java) { open(sealed + 0) }
    }

    @Test
    fun `other files are told apart, and never keep the phone busy`() {
        assertThrows(Sealed.NotABackup::class.java) { open("a photo of a cat, say".toByteArray()) }
        assertThrows(Sealed.NotABackup::class.java) { open(ByteArray(0)) }
        val wild = seal(bytes(10)).also { it[9] = 0x7f }
        assertThrows(Sealed.NotABackup::class.java) { open(wild) }
    }

    @Test
    fun `the kept key seals what the password opens, and no two files are alike`() {
        val kept = Sealed.Key.unpack(key.pack())
        val a = seal(bytes(100), kept)
        val b = seal(bytes(100), kept)
        assertArrayEquals(bytes(100), open(a))
        assertFalse(a.contentEquals(b))
        assertEquals(1000, kept.rounds)
    }
}
