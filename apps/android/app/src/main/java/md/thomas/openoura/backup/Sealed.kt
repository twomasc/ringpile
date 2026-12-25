package md.thomas.openoura.backup

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * A backup file only its password opens: AES-256-GCM in pieces of a megabyte, so a year of ring
 * data never has to fit in memory, under a key made from the password (PBKDF2, SHA-256).
 *
 * Every piece is bound to the file's header, its place and whether it is the last, so a file
 * that was cut short, put together from two or changed in one bit does not open at all.
 *
 *     "OPENOURA1" · rounds (4) · salt (16) · nonce prefix (8) · pieces: length (4) + sealed bytes
 */
object Sealed {
    private val MAGIC = "OPENOURA1".toByteArray(Charsets.US_ASCII)
    private const val SALT = 16
    private const val PREFIX = 8
    private const val TAG = 16
    private const val PIECE = 1 shl 20
    const val ROUNDS = 600_000
    const val MIN_PASSWORD = 8

    class WrongPassword : IOException("the password does not open this backup, or the file is damaged")
    class NotABackup : IOException("this is not a Ringpile backup")

    /** Whether a backup needs its password: told by how it begins. */
    fun isSealed(file: InputStream): Boolean {
        val start = ByteArray(MAGIC.size)
        var filled = 0
        while (filled < start.size) {
            val n = file.read(start, filled, start.size - filled)
            if (n < 0) break
            filled += n
        }
        if (start.contentEquals(MAGIC)) return true
        if (filled > 4 && start[0] == 'P'.code.toByte() && start[1] == 'K'.code.toByte()) return false
        throw NotABackup()
    }

    /** The password's key and the salt it was made with. The password itself is never kept. */
    class Key(val bytes: ByteArray, val salt: ByteArray, val rounds: Int = ROUNDS) {
        fun pack(): ByteArray =
            ByteBuffer.allocate(4 + SALT + bytes.size).putInt(rounds).put(salt).put(bytes).array()

        companion object {
            fun unpack(packed: ByteArray): Key {
                val buffer = ByteBuffer.wrap(packed)
                val rounds = buffer.int
                val salt = ByteArray(SALT).also(buffer::get)
                return Key(ByteArray(buffer.remaining()).also(buffer::get), salt, rounds)
            }
        }
    }

    fun key(
        password: String,
        salt: ByteArray = random(SALT),
        rounds: Int = ROUNDS,
    ): Key {
        val spec = PBEKeySpec(password.toCharArray(), salt, rounds, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return Key(bytes, salt, rounds)
    }

    fun seal(plain: InputStream, out: OutputStream, key: Key) {
        val prefix = random(PREFIX)
        val header = MAGIC + int(key.rounds) + key.salt + prefix
        val data = DataOutputStream(out)
        data.write(header)
        var piece = plain.readPiece()
        var index = 0
        while (true) {
            val next = if (piece.size < PIECE) ByteArray(0) else plain.readPiece()
            val last = next.isEmpty()
            val sealed = cipher(Cipher.ENCRYPT_MODE, key, prefix, index, last, header).doFinal(piece)
            data.writeInt(sealed.size)
            data.write(sealed)
            if (last) break
            piece = next
            index++
        }
        data.flush()
    }

    fun open(sealed: InputStream, out: OutputStream, password: String) {
        val data = DataInputStream(sealed)
        val magic = ByteArray(MAGIC.size)
        val rounds: Int
        val salt = ByteArray(SALT)
        val prefix = ByteArray(PREFIX)
        try {
            data.readFully(magic)
            if (!magic.contentEquals(MAGIC)) throw NotABackup()
            rounds = data.readInt()
            data.readFully(salt)
            data.readFully(prefix)
        } catch (_: EOFException) {
            throw NotABackup()
        }
        // The number comes from the file: a wild one must not hang the phone.
        if (rounds !in 1..10_000_000) throw NotABackup()
        val header = MAGIC + int(rounds) + salt + prefix
        val key = key(password, salt, rounds)
        var index = 0
        var size = data.nextSize() ?: throw WrongPassword()
        while (true) {
            if (size !in TAG..PIECE + TAG) throw WrongPassword()
            val piece = ByteArray(size)
            try {
                data.readFully(piece)
            } catch (_: EOFException) {
                throw WrongPassword()
            }
            val next = data.nextSize()
            val plain = try {
                cipher(Cipher.DECRYPT_MODE, key, prefix, index, next == null, header).doFinal(piece)
            } catch (_: GeneralSecurityException) {
                throw WrongPassword()
            }
            out.write(plain)
            size = next ?: break
            index++
        }
        out.flush()
    }

    private fun cipher(
        mode: Int,
        key: Key,
        prefix: ByteArray,
        index: Int,
        last: Boolean,
        header: ByteArray,
    ): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key.bytes, "AES"), GCMParameterSpec(TAG * 8, prefix + int(index)))
        updateAAD(header)
        updateAAD(byteArrayOf(if (last) 1 else 0))
    }

    private fun DataInputStream.nextSize(): Int? {
        val first = read()
        if (first < 0) return null
        return try {
            (first shl 24) or (readUnsignedByte() shl 16) or (readUnsignedByte() shl 8) or readUnsignedByte()
        } catch (_: EOFException) {
            throw WrongPassword()
        }
    }

    private fun InputStream.readPiece(): ByteArray {
        val piece = ByteArray(PIECE)
        var filled = 0
        while (filled < PIECE) {
            val n = read(piece, filled, PIECE - filled)
            if (n < 0) break
            filled += n
        }
        return if (filled == PIECE) piece else piece.copyOf(filled)
    }

    private fun int(value: Int): ByteArray = ByteBuffer.allocate(4).putInt(value).array()

    private fun random(size: Int): ByteArray = ByteArray(size).also(SecureRandom()::nextBytes)
}
