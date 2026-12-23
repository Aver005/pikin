package ru.kiviuly.pikin

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import ru.kiviuly.pikin.pc.CHUNK
import ru.kiviuly.pikin.pc.SEALED_CHUNK
import ru.kiviuly.pikin.pc.Seal
import ru.kiviuly.pikin.pc.Tampered
import ru.kiviuly.pikin.pc.To
import ru.kiviuly.pikin.pc.opening
import ru.kiviuly.pikin.pc.sealedSize
import ru.kiviuly.pikin.pc.sealing
import java.io.IOException
import java.util.Base64

class SealTest {
    private val key = ByteArray(32) { 7 }

    /** Те же числа, что в `seal.rs`: телефон и комп обязаны понимать друг друга. */
    @Test fun `совпадает с компом`() {
        val sealed = Seal(key, "0b7d5a52-1111-4222-8333-944455556666", To.Pc).sealChunk(1, true, "Пикинь".toByteArray())
        assertEquals("bSTCsD7HjN7uZHQc4AhkGTEW8J5lfu3C7wPgcA", Base64.getUrlEncoder().withoutPadding().encodeToString(sealed))
    }

    @Test fun `конверт цел после дороги и докачки с любого места`() {
        for (size in listOf(1, CHUNK - 1, CHUNK, CHUNK + 1, 2 * CHUNK + 17)) {
            val plain = ByteArray(size) { (it * 31 % 251).toByte() }
            val seal = Seal(key, "parcel-1", To.Phone)
            val whole = seal.sealing(size.toLong(), 0) { plain.inputStream() }.readBytes()
            assertEquals(sealedSize(size.toLong()), whole.size.toLong())
            for (from in listOf(0, 1, whole.size / 2, whole.size - 1)) {
                assertArrayEquals(whole.copyOfRange(from, whole.size), seal.sealing(size.toLong(), from.toLong()) { plain.inputStream() }.readBytes())
            }
            for (have in listOf(0, size / 2, size - 1)) {
                val source = whole.inputStream().apply { skip(have.toLong() / CHUNK * SEALED_CHUNK) }
                assertArrayEquals(plain.copyOfRange(have, size), seal.opening(size.toLong(), have.toLong(), source).readBytes())
            }
            assertThrows(IOException::class.java) { seal.opening(size.toLong(), 0, whole.copyOf(whole.size - 1).inputStream()).readBytes() }
        }
    }

    @Test fun `чужое и подменённое не открывается`() {
        val sealed = Seal(key, "parcel-1", To.Pc).sealLabel("Котик.jpg".toByteArray())
        assertEquals("Котик.jpg", Seal(key, "parcel-1", To.Pc).openLabel(sealed).decodeToString())
        for (other in listOf(Seal(key, "parcel-2", To.Pc), Seal(key, "parcel-1", To.Phone), Seal(ByteArray(32), "parcel-1", To.Pc))) {
            assertThrows(Tampered::class.java) { other.openLabel(sealed) }
        }
        assertThrows(Tampered::class.java) { Seal(key, "parcel-1", To.Pc).openLabel("???") }
    }
}
