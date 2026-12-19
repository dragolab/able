package com.dragolabs.able.feature.tools.nfctools

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * NFC-003 encrypted archive (ideas from NFC Archiver, MIT): a text or a small file is
 * GZIP-compressed, optionally encrypted with [NoteCrypto], then split across several tags. Each
 * tag holds one external record `dragolabs.com:able-arch` whose payload is
 * `'A' 'A' | version | flags | archiveId(4) | index | total | chunk`. Parts can be read in any order.
 */
internal object NfcArchive {
    const val RECORD_DOMAIN = "dragolabs.com"
    const val RECORD_TYPE = "able-arch"
    private const val VERSION: Byte = 1
    private const val FLAG_ENCRYPTED = 1
    const val PART_HEADER = 10
    const val MAX_PARTS = 64

    /** Length of the external type "dragolabs.com:able-arch". */
    private val typeLength = "$RECORD_DOMAIN:$RECORD_TYPE".length

    /** Tag sizes offered to the user, with the NDEF message size Android reports for them. */
    enum class TagSize(val label: String, val ndefBytes: Int) {
        NTAG213("NTAG213", 137),
        NTAG215("NTAG215", 492),
        NTAG216("NTAG216", 868),
    }

    /** Bytes of archive data one part can carry on a tag whose NDEF area is [ndefBytes]. */
    fun chunkSize(ndefBytes: Int): Int {
        val short = 3 + typeLength
        val long = 6 + typeLength
        val withShort = minOf(255, ndefBytes - short) - PART_HEADER
        val withLong = ndefBytes - long - PART_HEADER
        return maxOf(withShort, withLong)
    }

    enum class Kind { TEXT, FILE }

    data class Content(val kind: Kind, val name: String, val mime: String, val data: ByteArray) {
        val text: String get() = data.decodeToString()
    }

    data class Part(val archiveId: Int, val index: Int, val total: Int, val encrypted: Boolean, val chunk: ByteArray)

    /** Serialises, compresses and (with a password) encrypts [content]. */
    fun seal(content: Content, password: String?): Pair<ByteArray, Boolean> {
        val raw = ByteArrayOutputStream()
        DataOutputStream(raw).use { out ->
            out.writeByte(content.kind.ordinal)
            out.writeUTF(content.name)
            out.writeUTF(content.mime)
            out.write(content.data)
        }
        val zipped = ByteArrayOutputStream().also { b -> GZIPOutputStream(b).use { it.write(raw.toByteArray()) } }.toByteArray()
        return if (password.isNullOrEmpty()) zipped to false else NoteCrypto.encryptBytes(zipped, password) to true
    }

    /** Parts ready to write, or null when [content] would need more than [MAX_PARTS] tags. */
    fun split(content: Content, password: String?, ndefBytes: Int, random: SecureRandom = SecureRandom()): List<ByteArray>? {
        val (blob, encrypted) = seal(content, password)
        val size = chunkSize(ndefBytes)
        val chunks = blob.toList().chunked(size).map { it.toByteArray() }
        if (chunks.isEmpty() || chunks.size > MAX_PARTS) return null
        val id = random.nextInt()
        return chunks.mapIndexed { i, chunk -> header(id, i, chunks.size, encrypted) + chunk }
    }

    /** Size of the sealed blob without running the (slow) key derivation. */
    fun sealedSize(content: Content, encrypted: Boolean): Int = seal(content, null).first.size + if (encrypted) NoteCrypto.OVERHEAD else 0

    /** How many tags of [ndefBytes] a sealed blob of [size] needs (0 when it exceeds [MAX_PARTS]). */
    fun partsFor(size: Int, ndefBytes: Int): Int {
        val n = (size + chunkSize(ndefBytes) - 1) / chunkSize(ndefBytes)
        return if (n > MAX_PARTS) 0 else maxOf(1, n)
    }

    private fun header(id: Int, index: Int, total: Int, encrypted: Boolean) = byteArrayOf(
        'A'.code.toByte(), 'A'.code.toByte(), VERSION, (if (encrypted) FLAG_ENCRYPTED else 0).toByte(),
        (id ushr 24).toByte(), (id ushr 16).toByte(), (id ushr 8).toByte(), id.toByte(),
        index.toByte(), total.toByte(),
    )

    fun parsePart(payload: ByteArray): Part? {
        if (payload.size <= PART_HEADER || payload[0] != 'A'.code.toByte() || payload[1] != 'A'.code.toByte() || payload[2] != VERSION) return null
        val id = ((payload[4].toInt() and 0xFF) shl 24) or ((payload[5].toInt() and 0xFF) shl 16) or
            ((payload[6].toInt() and 0xFF) shl 8) or (payload[7].toInt() and 0xFF)
        val index = payload[8].toInt() and 0xFF
        val total = payload[9].toInt() and 0xFF
        if (total == 0 || index >= total) return null
        return Part(id, index, total, payload[3].toInt() and FLAG_ENCRYPTED != 0, payload.copyOfRange(PART_HEADER, payload.size))
    }

    sealed interface Opened {
        data class Ok(val content: Content) : Opened
        data object WrongPassword : Opened
        data object Incomplete : Opened
        data object Corrupt : Opened
    }

    /** Joins all parts of one archive (any order) and opens it. */
    fun open(parts: Collection<Part>, password: String?): Opened {
        val first = parts.firstOrNull() ?: return Opened.Incomplete
        val byIndex = parts.associateBy { it.index }
        if ((0 until first.total).any { it !in byIndex }) return Opened.Incomplete
        val blob = (0 until first.total).fold(ByteArray(0)) { acc, i -> acc + byIndex.getValue(i).chunk }
        val zipped = if (first.encrypted) {
            if (password.isNullOrEmpty()) return Opened.WrongPassword
            NoteCrypto.decryptBytes(blob, password) ?: return Opened.WrongPassword
        } else {
            blob
        }
        return runCatching {
            val raw = GZIPInputStream(ByteArrayInputStream(zipped)).use { it.readBytes() }
            DataInputStream(ByteArrayInputStream(raw)).use { input ->
                val kind = Kind.entries.getOrElse(input.readUnsignedByte()) { Kind.FILE }
                val name = input.readUTF()
                val mime = input.readUTF()
                Opened.Ok(Content(kind, name, mime, input.readBytes()))
            }
        }.getOrElse { Opened.Corrupt }
    }
}
