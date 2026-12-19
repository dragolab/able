package com.dragolabs.able.feature.tools.nfctools

import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.nfc.tech.NfcA
import com.dragolabs.able.feature.tools.buttons.ButtonTarget
import java.io.IOException
import java.nio.charset.Charset

/** Record kinds the tool can decode, for labels. */
internal enum class RecordKind { URI, TEXT, WIFI, CONTACT, MIME, APP, ABLE_ACTION, ABLE_NOTE, ABLE_ARCHIVE, EXTERNAL, EMPTY, OTHER }

internal data class DecodedRecord(val kind: RecordKind, val type: String, val value: String)

/** Everything read from one tag (NFC-001). */
internal data class TagInfo(
    val uid: String,
    val techs: List<String>,
    val chip: String?,
    val nfcA: String?,
    val ndefType: String?,
    val maxSize: Int?,
    val usedSize: Int?,
    val writable: Boolean?,
    val canMakeReadOnly: Boolean?,
    val formatable: Boolean,
    val records: List<DecodedRecord>,
    val message: NdefMessage?,
) {
    val archiveParts: List<NfcArchive.Part>
        get() = message?.records.orEmpty()
            .filter { it.tnf == NdefRecord.TNF_EXTERNAL_TYPE && String(it.type) == "${NfcArchive.RECORD_DOMAIN}:${NfcArchive.RECORD_TYPE}" }
            .mapNotNull { NfcArchive.parsePart(it.payload) }

    val legacyNote: ByteArray?
        get() = message?.records.orEmpty().firstOrNull { it.tnf == NdefRecord.TNF_EXTERNAL_TYPE && String(it.type).endsWith("able-note") }?.payload
}

internal sealed interface TagOutcome {
    data object Done : TagOutcome
    data object TooBig : TagOutcome
    data object ReadOnly : TagOutcome
    data object NotNdef : TagOutcome
    data object AlreadyFormatted : TagOutcome
    data object CannotLock : TagOutcome
    data object Lost : TagOutcome
    data object Failed : TagOutcome
}

internal object NfcTagIo {
    const val ARCHIVE_TYPE = "${NfcArchive.RECORD_DOMAIN}:${NfcArchive.RECORD_TYPE}"

    fun emptyMessage() = NdefMessage(NdefRecord(NdefRecord.TNF_EMPTY, null, null, null))

    fun uriRecord(uri: String): NdefRecord = NdefRecord.createUri(uri)
    fun textRecord(text: String): NdefRecord = NdefRecord.createTextRecord(null, text)
    fun mimeRecord(mime: String, data: ByteArray): NdefRecord = NdefRecord.createMime(mime, data)
    fun appRecord(pkg: String): NdefRecord = NdefRecord.createApplicationRecord(pkg)
    fun archiveRecord(payload: ByteArray): NdefRecord = NdefRecord.createExternal(NfcArchive.RECORD_DOMAIN, NfcArchive.RECORD_TYPE, payload)

    fun read(tag: Tag): TagInfo {
        val techs = tag.techList.map { it.substringAfterLast('.') }
        var message: NdefMessage? = null
        var ndefType: String? = null
        var max: Int? = null
        var writable: Boolean? = null
        var lockable: Boolean? = null
        Ndef.get(tag)?.let { ndef ->
            runCatching {
                ndef.connect()
                message = runCatching { ndef.ndefMessage }.getOrNull() ?: ndef.cachedNdefMessage
                ndefType = ndef.type.substringAfterLast('.')
                max = ndef.maxSize
                writable = ndef.isWritable
                lockable = ndef.canMakeReadOnly()
            }
            runCatching { ndef.close() }
        }
        val msg = message
        return TagInfo(
            uid = NfcPayloads.hex(tag.id ?: ByteArray(0)),
            techs = techs,
            chip = chipName(tag),
            nfcA = NfcA.get(tag)?.let { "ATQA ${NfcPayloads.hex(it.atqa)} · SAK %02X".format(it.sak.toInt()) },
            ndefType = ndefType,
            maxSize = max,
            usedSize = msg?.byteArrayLength,
            writable = writable,
            canMakeReadOnly = lockable,
            formatable = NdefFormatable.get(tag) != null,
            records = msg?.records.orEmpty().map(::decode),
            message = msg,
        )
    }

    /** Chip family, with NTAG21x found through GET_VERSION when the tag answers it. */
    private fun chipName(tag: Tag): String? {
        MifareUltralight.get(tag)?.let { ul ->
            val version = runCatching {
                ul.connect()
                ul.transceive(byteArrayOf(0x60))
            }.getOrNull()
            runCatching { ul.close() }
            if (version != null && version.size >= 7 && version[2].toInt() == 0x04) {
                return when (version[6].toInt()) {
                    0x0F -> "NTAG213"
                    0x11 -> "NTAG215"
                    0x13 -> "NTAG216"
                    else -> "NTAG"
                }
            }
            return if (ul.type == MifareUltralight.TYPE_ULTRALIGHT_C) "MIFARE Ultralight C" else "MIFARE Ultralight"
        }
        MifareClassic.get(tag)?.let { mc ->
            return "MIFARE Classic " + when (mc.size) {
                MifareClassic.SIZE_MINI -> "Mini"
                MifareClassic.SIZE_1K -> "1K"
                MifareClassic.SIZE_2K -> "2K"
                MifareClassic.SIZE_4K -> "4K"
                else -> ""
            }
        }
        if (IsoDep.get(tag) != null) return "ISO 14443-4"
        return null
    }

    fun decode(r: NdefRecord): DecodedRecord {
        val type = String(r.type ?: ByteArray(0), Charsets.US_ASCII)
        return when (r.tnf) {
            NdefRecord.TNF_EMPTY -> DecodedRecord(RecordKind.EMPTY, "", "")
            NdefRecord.TNF_WELL_KNOWN, NdefRecord.TNF_ABSOLUTE_URI -> {
                if (r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_TEXT)) {
                    DecodedRecord(RecordKind.TEXT, "T", decodeText(r.payload))
                } else {
                    val uri = r.toUri()?.toString()
                    when {
                        uri == null -> DecodedRecord(RecordKind.OTHER, type, "${r.payload.size} B")
                        uri.startsWith("able://") -> DecodedRecord(RecordKind.ABLE_ACTION, "U", uri)
                        else -> DecodedRecord(RecordKind.URI, "U", uri)
                    }
                }
            }
            NdefRecord.TNF_MIME_MEDIA -> when {
                type.equals(NfcPayloads.WSC_MIME, true) ->
                    DecodedRecord(RecordKind.WIFI, type, NfcPayloads.parseWifi(r.payload)?.first ?: "?")
                type.equals("text/vcard", true) || type.equals("text/x-vcard", true) ->
                    DecodedRecord(RecordKind.CONTACT, type, NfcPayloads.vcardName(r.payload.decodeToString()) ?: "?")
                type.startsWith("text/") -> DecodedRecord(RecordKind.MIME, type, r.payload.decodeToString().take(200))
                else -> DecodedRecord(RecordKind.MIME, type, "${r.payload.size} B")
            }
            NdefRecord.TNF_EXTERNAL_TYPE -> when {
                type == "android.com:pkg" -> DecodedRecord(RecordKind.APP, type, r.payload.decodeToString())
                type == ARCHIVE_TYPE -> DecodedRecord(
                    RecordKind.ABLE_ARCHIVE, type,
                    NfcArchive.parsePart(r.payload)?.let { "${it.index + 1}/${it.total}" } ?: "?",
                )
                type.endsWith("able-note") -> DecodedRecord(RecordKind.ABLE_NOTE, type, "🔒")
                else -> DecodedRecord(RecordKind.EXTERNAL, type, "${r.payload.size} B")
            }
            else -> DecodedRecord(RecordKind.OTHER, type, "${r.payload?.size ?: 0} B")
        }
    }

    private fun decodeText(payload: ByteArray): String {
        if (payload.isEmpty()) return ""
        val status = payload[0].toInt()
        val lang = status and 0x3F
        val charset = if (status and 0x80 != 0) Charset.forName("UTF-16") else Charsets.UTF_8
        return String(payload, 1 + lang, payload.size - 1 - lang, charset)
    }

    fun ableTarget(info: TagInfo): ButtonTarget? =
        info.records.firstOrNull { it.kind == RecordKind.ABLE_ACTION }?.let { NfcPayloads.parseTarget(it.value) }

    /** Writes [message], formatting the tag first when it is blank but formatable. */
    fun write(tag: Tag, message: NdefMessage): TagOutcome = guard {
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            try {
                ndef.connect()
                if (!ndef.isWritable) return@guard TagOutcome.ReadOnly
                if (ndef.maxSize < message.byteArrayLength) return@guard TagOutcome.TooBig
                ndef.writeNdefMessage(message)
            } finally {
                runCatching { ndef.close() }
            }
            TagOutcome.Done
        } else {
            val formatable = NdefFormatable.get(tag) ?: return@guard TagOutcome.NotNdef
            try {
                formatable.connect()
                formatable.format(message)
            } finally {
                runCatching { formatable.close() }
            }
            TagOutcome.Done
        }
    }

    /** Formats a blank tag for NDEF; tags already formatted are reported as such. */
    fun format(tag: Tag): TagOutcome = guard {
        val formatable = NdefFormatable.get(tag) ?: return@guard if (Ndef.get(tag) != null) TagOutcome.AlreadyFormatted else TagOutcome.NotNdef
        try {
            formatable.connect()
            formatable.format(emptyMessage())
        } finally {
            runCatching { formatable.close() }
        }
        TagOutcome.Done
    }

    /** Permanently locks an NDEF tag. Irreversible: the UI confirms first. */
    fun makeReadOnly(tag: Tag): TagOutcome = guard {
        val ndef = Ndef.get(tag) ?: return@guard TagOutcome.NotNdef
        try {
            ndef.connect()
            if (!ndef.isWritable) return@guard TagOutcome.ReadOnly
            if (!ndef.canMakeReadOnly()) return@guard TagOutcome.CannotLock
            if (ndef.makeReadOnly()) TagOutcome.Done else TagOutcome.CannotLock
        } finally {
            runCatching { ndef.close() }
        }
    }

    private inline fun guard(block: () -> TagOutcome): TagOutcome = try {
        block()
    } catch (_: TagLostException) {
        TagOutcome.Lost
    } catch (_: IOException) {
        TagOutcome.Lost
    } catch (_: FormatException) {
        TagOutcome.Failed
    } catch (_: SecurityException) {
        TagOutcome.Lost
    } catch (_: RuntimeException) {
        TagOutcome.Failed
    }
}
