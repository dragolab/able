package com.dragolabs.able.feature.tools.nfctools

import android.nfc.NdefMessage
import android.nfc.Tag
import android.os.Handler
import android.os.Looper
import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.feature.tools.R
import java.util.concurrent.atomic.AtomicReference

/** What the next tag held to the phone is used for. `null` = just read it. */
internal sealed interface PendingOp {
    data class Write(val message: NdefMessage) : PendingOp
    data object Erase : PendingOp
    data object Format : PendingOp
    data object Lock : PendingOp
    data object CopySource : PendingOp
    data class CopyTarget(val message: NdefMessage, val sourceUid: String) : PendingOp
    data class ArchiveWrite(val parts: List<ByteArray>, val next: Int, val written: List<String>) : PendingOp
    data object Bind : PendingOp
}

internal data class OutcomeMessage(val level: StatusLevel, @StringRes val res: Int, val arg: String? = null)

/**
 * State of the NFC tool. The reader-mode callback runs on a binder thread: it reads the armed
 * operation from [pendingRef], talks to the tag there, and posts the result to the main thread.
 */
@Stable
internal class NfcSession(private val store: NfcStore) {
    private val main = Handler(Looper.getMainLooper())
    private val pendingRef = AtomicReference<PendingOp?>(null)

    var pending by mutableStateOf<PendingOp?>(null)
        private set
    var lastRead by mutableStateOf<TagInfo?>(null)
    var readBack by mutableStateOf<TagInfo?>(null)
    var outcome by mutableStateOf<OutcomeMessage?>(null)
    var bindCandidate by mutableStateOf<TagInfo?>(null)
    var history by mutableStateOf(store.history())
        private set
    var bindings by mutableStateOf(store.bindings())
        private set

    /** Archive parts read so far, by archive id then part index (NFC-003). */
    val archives = mutableStateMapOf<Int, Map<Int, NfcArchive.Part>>()

    /** Single-tag encrypted notes written by Able 0.12.0. */
    val notes = mutableStateListOf<ByteArray>()

    fun arm(op: PendingOp?) {
        pendingRef.set(op)
        pending = op
        if (op != null) {
            outcome = null
            readBack = null
        }
    }

    fun binding(uid: String): TagBinding? = bindings.firstOrNull { it.uid == uid }

    fun saveBinding(b: TagBinding) {
        store.saveBinding(b)
        bindings = store.bindings()
    }

    fun deleteBinding(uid: String) {
        store.deleteBinding(uid)
        bindings = store.bindings()
    }

    fun clearHistory() {
        store.clearHistory()
        history = emptyList()
    }

    fun forgetArchive(id: Int) = archives.remove(id)

    /** Reader-mode callback (binder thread). */
    fun onTag(tag: Tag) {
        val uid = NfcPayloads.hex(tag.id ?: ByteArray(0))
        val post: () -> Unit = when (val op = pendingRef.get()) {
            null -> {
                val info = NfcTagIo.read(tag)
                val done: () -> Unit = { recordRead(info) }
                done
            }
            is PendingOp.Write -> writeAndVerify(tag, op.message, R.string.nfctools_written)
            PendingOp.Erase -> writeAndVerify(tag, NfcTagIo.emptyMessage(), R.string.nfctools_erased)
            PendingOp.Format -> finish(NfcTagIo.format(tag), R.string.nfctools_formatted)
            PendingOp.Lock -> finish(NfcTagIo.makeReadOnly(tag), R.string.nfctools_locked)
            PendingOp.CopySource -> {
                val info = NfcTagIo.read(tag)
                val message = info.message
                val done: () -> Unit = if (message == null || info.records.all { it.kind == RecordKind.EMPTY }) {
                    { outcome = OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_copy_empty) }
                } else {
                    {
                        arm(PendingOp.CopyTarget(message, info.uid))
                        outcome = OutcomeMessage(StatusLevel.INFO, R.string.nfctools_copy_read, info.records.size.toString())
                    }
                }
                done
            }
            is PendingOp.CopyTarget -> if (uid == op.sourceUid) {
                { outcome = OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_copy_same) }
            } else {
                writeAndVerify(tag, op.message, R.string.nfctools_copied)
            }
            is PendingOp.ArchiveWrite -> archivePart(tag, uid, op)
            PendingOp.Bind -> {
                val info = NfcTagIo.read(tag)
                val done: () -> Unit = {
                    arm(null)
                    recordRead(info)
                    bindCandidate = info
                }
                done
            }
        }
        main.post(post)
    }

    private fun writeAndVerify(tag: Tag, message: NdefMessage, @StringRes success: Int): () -> Unit {
        val result = NfcTagIo.write(tag, message)
        val info = if (result == TagOutcome.Done) runCatching { NfcTagIo.read(tag) }.getOrNull() else null
        return {
            if (result == TagOutcome.Done) arm(null)
            outcome = outcomeFor(result, success)
            readBack = info
        }
    }

    private fun finish(result: TagOutcome, @StringRes success: Int): () -> Unit = {
        if (result == TagOutcome.Done) arm(null)
        outcome = outcomeFor(result, success)
    }

    private fun archivePart(tag: Tag, uid: String, op: PendingOp.ArchiveWrite): () -> Unit {
        if (uid in op.written) return { outcome = OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_archive_same_tag) }
        val result = NfcTagIo.write(tag, NdefMessage(NfcTagIo.archiveRecord(op.parts[op.next])))
        return {
            if (result == TagOutcome.Done) {
                val next = op.next + 1
                if (next >= op.parts.size) {
                    arm(null)
                    outcome = OutcomeMessage(StatusLevel.SUCCESS, R.string.nfctools_archive_written, op.parts.size.toString())
                } else {
                    arm(op.copy(next = next, written = op.written + uid))
                    outcome = OutcomeMessage(StatusLevel.SUCCESS, R.string.nfctools_archive_part_done, "${next}/${op.parts.size}")
                }
            } else {
                outcome = outcomeFor(result, 0)
            }
        }
    }

    private fun recordRead(info: TagInfo) {
        lastRead = info
        info.archiveParts.forEach { p -> archives[p.archiveId] = archives[p.archiveId].orEmpty() + (p.index to p) }
        info.legacyNote?.let { note -> if (notes.none { it.contentEquals(note) }) notes.add(note) }
        store.addReading(TagReading(System.currentTimeMillis(), info.uid, info.chip ?: info.techs.firstOrNull().orEmpty(), detailLines(info)))
        history = store.history()
    }

    private fun outcomeFor(result: TagOutcome, @StringRes success: Int): OutcomeMessage = when (result) {
        TagOutcome.Done -> OutcomeMessage(StatusLevel.SUCCESS, success)
        TagOutcome.TooBig -> OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_too_big)
        TagOutcome.ReadOnly -> OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_read_only)
        TagOutcome.NotNdef -> OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_not_ndef)
        TagOutcome.AlreadyFormatted -> OutcomeMessage(StatusLevel.INFO, R.string.nfctools_already_formatted)
        TagOutcome.CannotLock -> OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_cannot_lock)
        TagOutcome.Lost -> OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_failed)
        TagOutcome.Failed -> OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_write_failed)
    }

    companion object {
        /** Language-neutral keys stored in the history; labels are resolved when shown. */
        fun detailLines(info: TagInfo): List<Pair<String, String>> = buildList {
            add("uid" to info.uid)
            info.chip?.let { add("chip" to it) }
            add("tech" to info.techs.joinToString(", "))
            info.nfcA?.let { add("nfca" to it) }
            info.ndefType?.let { add("ndef" to it) }
            if (info.maxSize != null) add("size" to "${info.usedSize ?: 0} / ${info.maxSize} B")
            info.writable?.let { add("writable" to it.toString()) }
            info.canMakeReadOnly?.let { add("lockable" to it.toString()) }
            if (info.message == null && info.formatable) add("blank" to "true")
            info.records.forEachIndexed { i, r -> add("rec:${r.kind.name}:${i + 1}:${r.type}" to r.value) }
        }
    }
}
