package ru.kiviuly.pikin.pc

import java.io.EOFException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

const val CHUNK = 1 shl 20
private const val TAG = 16
private const val NONCE = 12
const val SEALED_CHUNK = CHUNK + TAG

fun sealedSize(size: Long) = size + (size + CHUNK - 1) / CHUNK * TAG

class Tampered : IOException("посылку подменили или повредили")

enum class To(val word: String) { Pc("pc"), Phone("phone") }

/** Конверт для сервера, точная пара к `seal.rs` на компе: формат описан в docs/protocol.md. */
class Seal(linkKey: ByteArray, parcel: String, to: To) {
    private val root = hmac(parcel.toByteArray(), linkKey)
    private val file = key("pikin/1/${to.word}/file")
    private val label = key("pikin/1/${to.word}/label")

    fun sealLabel(text: ByteArray): String {
        val nonce = ByteArray(NONCE).also(SecureRandom()::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(nonce + run(Cipher.ENCRYPT_MODE, label, nonce, text))
    }

    fun openLabel(sealed: String): ByteArray {
        val bytes = try { Base64.getUrlDecoder().decode(sealed) } catch (_: IllegalArgumentException) { throw Tampered() }
        if (bytes.size < NONCE + TAG) throw Tampered()
        return run(Cipher.DECRYPT_MODE, label, bytes.copyOf(NONCE), bytes.copyOfRange(NONCE, bytes.size))
    }

    fun sealChunk(index: Long, last: Boolean, chunk: ByteArray) = run(Cipher.ENCRYPT_MODE, file, nonce(index, last), chunk)

    fun openChunk(index: Long, last: Boolean, chunk: ByteArray) = run(Cipher.DECRYPT_MODE, file, nonce(index, last), chunk)

    // Последний кусок помечен: обрезанный файл не сойдёт за целый.
    private fun nonce(index: Long, last: Boolean) = ByteBuffer.allocate(NONCE).put(if (last) 1 else 0).put(ByteArray(3)).putLong(index).array()

    /** HKDF-Expand на один блок: ключу как раз хватает 32 байт. */
    private fun key(purpose: String) = SecretKeySpec(hmac(root, purpose.toByteArray() + 1), "AES")

    private fun hmac(key: ByteArray, data: ByteArray) = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    private fun run(mode: Int, key: SecretKeySpec, nonce: ByteArray, data: ByteArray): ByteArray = try {
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(TAG * 8, nonce)) }.doFinal(data)
    } catch (_: GeneralSecurityException) {
        throw Tampered()
    }
}

/** Файл, который запечатывается или вскрывается на ходу, кусок за куском. */
private class ByChunks(source: InputStream, private val count: Long, first: Long, private val sizeOf: (Long) -> Int, private val turn: (Long, ByteArray) -> ByteArray) :
    FilterInputStream(source) {
    private var index = first
    private var ready = ByteArray(0)
    private var at = 0

    override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }

    override fun read(into: ByteArray, offset: Int, length: Int): Int {
        if (at == ready.size) {
            if (index >= count) return -1
            val chunk = `in`.readNBytes(sizeOf(index))
            if (chunk.size < sizeOf(index)) throw EOFException("файл оборвался")
            ready = turn(index, chunk)
            index++
            at = 0
        }
        val part = minOf(length, ready.size - at)
        ready.copyInto(into, offset, at, at + part)
        at += part
        return part
    }

    override fun skip(count: Long): Long = throw UnsupportedOperationException("перематывать нужно до вскрытия")
}

private fun plainSize(index: Long, count: Long, size: Long) = if (index == count - 1) (size - index * CHUNK).toInt() else CHUNK

/** Запечатывает файл с байта [from] конверта. [open] даёт сам файл с начала. */
fun Seal.sealing(size: Long, from: Long, open: () -> InputStream): InputStream {
    val (count, first) = (size + CHUNK - 1) / CHUNK to from / SEALED_CHUNK
    val source = open().apply { skipNBytes(first * CHUNK) }
    return ByChunks(source, count, first, { plainSize(it, count, size) }) { index, chunk -> sealChunk(index, index == count - 1, chunk) }
        .apply { readNBytes((from % SEALED_CHUNK).toInt()) }
}

/** Вскрывает конверт. [source] начинается с куска, в котором лежит байт [from] файла. */
fun Seal.opening(size: Long, from: Long, source: InputStream): InputStream {
    val (count, first) = (size + CHUNK - 1) / CHUNK to from / CHUNK
    return ByChunks(source, count, first, { plainSize(it, count, size) + TAG }) { index, chunk -> openChunk(index, index == count - 1, chunk) }
        .apply { readNBytes((from % CHUNK).toInt()) }
}
