package com.dragolabs.able.feature.tools.nfctools

import com.dragolabs.able.feature.tools.buttons.ButtonTarget
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class NfcLogicTest {

    @Test
    fun wifi_wscRoundTripAndLayout() {
        val payload = NfcPayloads.wifi("Casa", "segreta123", NfcPayloads.WifiSecurity.WPA_PSK)
        // Outer Credential TLV 0x100E.
        assertEquals(0x10, payload[0].toInt())
        assertEquals(0x0E, payload[1].toInt())
        assertEquals(payload.size - 4, ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF))
        assertEquals("Casa" to true, NfcPayloads.parseWifi(payload))
        assertEquals("Open" to false, NfcPayloads.parseWifi(NfcPayloads.wifi("Open", "ignored", NfcPayloads.WifiSecurity.OPEN)))
        assertNull(NfcPayloads.parseWifi(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun wifi_passwordRules() {
        assertTrue(NfcPayloads.wifiPasswordValid("", NfcPayloads.WifiSecurity.OPEN))
        assertFalse(NfcPayloads.wifiPasswordValid("short", NfcPayloads.WifiSecurity.WPA_PSK))
        assertTrue(NfcPayloads.wifiPasswordValid("12345678", NfcPayloads.WifiSecurity.WPA_PSK))
        assertTrue(NfcPayloads.wifiPasswordValid("abcde", NfcPayloads.WifiSecurity.WEP))
        assertTrue(NfcPayloads.wifiPasswordValid("0123456789", NfcPayloads.WifiSecurity.WEP))
        assertFalse(NfcPayloads.wifiPasswordValid("012345678g", NfcPayloads.WifiSecurity.WEP))
    }

    @Test
    fun vcard_escapesAndNames() {
        val card = NfcPayloads.vcard(NfcPayloads.Contact("Rossi, Mario", phone = "+39 333", email = "m@x.it"))
        assertTrue(card.startsWith("BEGIN:VCARD\r\nVERSION:3.0\r\n"))
        assertTrue(card.contains("FN:Rossi\\, Mario\r\n"))
        assertTrue(card.contains("TEL:+39 333\r\n"))
        assertFalse(card.contains("ORG:"))
        assertEquals("Rossi, Mario", NfcPayloads.vcardName(card))
    }

    @Test
    fun uris_validateAndEncode() {
        assertEquals("https://example.com", NfcPayloads.normaliseUrl(" example.com "))
        assertEquals("http://a.it/x", NfcPayloads.normaliseUrl("http://a.it/x"))
        assertNull(NfcPayloads.normaliseUrl(""))
        assertNull(NfcPayloads.normaliseUrl("not a link"))
        assertNull(NfcPayloads.normaliseUrl("https://localhost"))
        assertEquals("tel:+39333123", NfcPayloads.phone("+39 333-123"))
        assertNull(NfcPayloads.phone("ab"))
        assertEquals("sms:123?body=ciao%20a%20tutti", NfcPayloads.sms("123", "ciao a tutti"))
        assertEquals("mailto:a@b.it?subject=Hi", NfcPayloads.email("a@b.it", "Hi", ""))
        assertNull(NfcPayloads.email("nope", "", ""))
        assertEquals("geo:45.5,9.2", NfcPayloads.geo("45,5", "9.2"))
        assertNull(NfcPayloads.geo("95", "0"))
    }

    @Test
    fun ableTargets_roundTripAndRejectJunk() {
        listOf(
            ButtonTarget.Catalog("torch"),
            ButtonTarget.Camera,
            ButtonTarget.App("com.example.app"),
            ButtonTarget.Activity("com.example.app", "com.example.app.Settings\$Inner"),
        ).forEach { assertEquals(it, NfcPayloads.parseTarget(NfcPayloads.targetUri(it))) }
        assertNull(NfcPayloads.parseTarget("able://action/../x"))
        assertNull(NfcPayloads.parseTarget("able://action/a/b"))
        assertNull(NfcPayloads.parseTarget("https://action/torch"))
        assertNull(NfcPayloads.parseTarget(null))
    }

    @Test
    fun writeForm_validation() {
        assertEquals(setOf("url"), WriteForm(kind = WriteKind.URL).errors())
        assertTrue(WriteForm(kind = WriteKind.URL, url = "able.app").errors().isEmpty())
        assertEquals(setOf("ssid", "secret"), WriteForm(kind = WriteKind.WIFI, secret = "x").errors())
        assertTrue(WriteForm(kind = WriteKind.WIFI, ssid = "Casa", security = NfcPayloads.WifiSecurity.OPEN).errors().isEmpty())
        assertTrue(WriteForm(kind = WriteKind.ABLE).errors().isEmpty())
    }

    @Test
    fun archive_splitsAndReassemblesInAnyOrder() {
        val text = (1..400).joinToString(" ") { "riga $it con dati casuali ${it * 7919 % 1000}" }
        val content = NfcArchive.Content(NfcArchive.Kind.TEXT, "", "text/plain", text.toByteArray())
        val raw = NfcArchive.split(content, "password1", NfcArchive.TagSize.NTAG213.ndefBytes, SecureRandom())
        assertNotNull(raw)
        raw!!
        assertTrue(raw.size > 1)
        raw.forEach { assertTrue(it.size <= NfcArchive.chunkSize(NfcArchive.TagSize.NTAG213.ndefBytes) + NfcArchive.PART_HEADER) }
        val parts = raw.map { NfcArchive.parsePart(it)!! }.shuffled()
        assertEquals(1, parts.map { it.archiveId }.distinct().size)
        assertTrue(parts.all { it.encrypted && it.total == raw.size })

        assertEquals(NfcArchive.Opened.Incomplete, NfcArchive.open(parts.drop(1), "password1"))
        assertEquals(NfcArchive.Opened.WrongPassword, NfcArchive.open(parts, "wrong-pass"))
        val ok = NfcArchive.open(parts, "password1") as NfcArchive.Opened.Ok
        assertEquals(text, ok.content.text)
        assertEquals(NfcArchive.Kind.TEXT, ok.content.kind)
    }

    @Test
    fun archive_plainFileKeepsNameAndMime() {
        val bytes = ByteArray(300) { (it % 7).toByte() }
        val content = NfcArchive.Content(NfcArchive.Kind.FILE, "a.bin", "application/octet-stream", bytes)
        val raw = NfcArchive.split(content, null, NfcArchive.TagSize.NTAG216.ndefBytes)!!
        assertEquals(1, raw.size)
        val ok = NfcArchive.open(raw.map { NfcArchive.parsePart(it)!! }, null) as NfcArchive.Opened.Ok
        assertEquals("a.bin", ok.content.name)
        assertEquals("application/octet-stream", ok.content.mime)
        assertArrayEquals(bytes, ok.content.data)
        assertEquals(1, NfcArchive.partsFor(NfcArchive.sealedSize(content, false), NfcArchive.TagSize.NTAG216.ndefBytes))
    }

    @Test
    fun archive_rejectsForeignPayloads() {
        assertNull(NfcArchive.parsePart(byteArrayOf(1, 2, 3)))
        assertNull(NfcArchive.parsePart("AA".toByteArray() + byteArrayOf(1, 0, 0, 0, 0, 1, 5, 3, 9)))
        assertEquals(NfcArchive.Opened.Incomplete, NfcArchive.open(emptyList(), null))
    }

    @Test
    fun chunkSize_fitsTagMessage() {
        NfcArchive.TagSize.entries.forEach { size ->
            val chunk = NfcArchive.chunkSize(size.ndefBytes)
            val payload = chunk + NfcArchive.PART_HEADER
            val typeLen = "dragolabs.com:able-arch".length
            val record = (if (payload <= 255) 3 else 6) + typeLen + payload
            assertTrue("${size.label}: $record > ${size.ndefBytes}", record <= size.ndefBytes)
        }
    }

    @Test
    fun noteCrypto_bytesRoundTrip() {
        val data = ByteArray(100) { it.toByte() }
        val sealed = NoteCrypto.encryptBytes(data, "secret!")
        assertEquals(data.size + NoteCrypto.OVERHEAD, sealed.size)
        assertArrayEquals(data, NoteCrypto.decryptBytes(sealed, "secret!"))
        assertNull(NoteCrypto.decryptBytes(sealed, "other"))
        assertEquals("ciao", NoteCrypto.decrypt(NoteCrypto.encrypt("ciao", "secret!"), "secret!"))
    }

    @Test
    fun randomUid_detection() {
        assertTrue(looksRandomUid("08:12:34:56"))
        assertFalse(looksRandomUid("04:A1:B2:C3:D4:E5:F6"))
    }
}
