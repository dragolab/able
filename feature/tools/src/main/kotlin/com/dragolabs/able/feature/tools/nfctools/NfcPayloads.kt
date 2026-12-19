package com.dragolabs.able.feature.tools.nfctools

import com.dragolabs.able.feature.tools.buttons.ButtonTarget
import java.io.ByteArrayOutputStream
import java.net.URLEncoder

/**
 * Pure builders and parsers for what NFC tags carry (NFC-001, NFC-002). Kept free of Android
 * classes so they are unit tested on the JVM; [NfcTagIo] turns them into NDEF records.
 */
internal object NfcPayloads {

    // region Wi-Fi Simple Configuration (MIME application/vnd.wfa.wsc), NFC Forum / Wi-Fi Alliance

    const val WSC_MIME = "application/vnd.wfa.wsc"

    enum class WifiSecurity(val authType: Int, val encryptionType: Int) {
        OPEN(0x0001, 0x0001),
        WEP(0x0001, 0x0002),
        WPA_PSK(0x0022, 0x000C),
        WPA3_SAE(0x0040, 0x0008),
    }

    private const val CREDENTIAL = 0x100E
    private const val NETWORK_INDEX = 0x1026
    private const val SSID = 0x1045
    private const val AUTH_TYPE = 0x1003
    private const val ENCRYPTION_TYPE = 0x100F
    private const val NETWORK_KEY = 0x1027
    private const val MAC_ADDRESS = 0x1020

    private fun tlv(out: ByteArrayOutputStream, type: Int, value: ByteArray) {
        out.write(type ushr 8); out.write(type and 0xFF)
        out.write(value.size ushr 8); out.write(value.size and 0xFF)
        out.write(value)
    }

    private fun u16(v: Int) = byteArrayOf((v ushr 8).toByte(), v.toByte())

    fun wifi(ssid: String, password: String, security: WifiSecurity): ByteArray {
        val inner = ByteArrayOutputStream()
        tlv(inner, NETWORK_INDEX, byteArrayOf(1))
        tlv(inner, SSID, ssid.toByteArray())
        tlv(inner, AUTH_TYPE, u16(security.authType))
        tlv(inner, ENCRYPTION_TYPE, u16(security.encryptionType))
        tlv(inner, NETWORK_KEY, if (security == WifiSecurity.OPEN) ByteArray(0) else password.toByteArray())
        tlv(inner, MAC_ADDRESS, ByteArray(6) { 0xFF.toByte() })
        return ByteArrayOutputStream().also { tlv(it, CREDENTIAL, inner.toByteArray()) }.toByteArray()
    }

    /** WPA/WPA3 passphrases are 8..63 characters (or 64 hex digits); WEP keys 5/13 characters or 10/26 hex digits. */
    fun wifiPasswordValid(password: String, security: WifiSecurity): Boolean = when (security) {
        WifiSecurity.OPEN -> true
        WifiSecurity.WEP -> password.length in setOf(5, 13) || (password.length in setOf(10, 26) && password.all { it.isHex() })
        WifiSecurity.WPA_PSK, WifiSecurity.WPA3_SAE -> password.length in 8..63 || (password.length == 64 && password.all { it.isHex() })
    }

    private fun Char.isHex() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    /** SSID and whether a key is set, read from a WSC payload; null when it is not one. */
    fun parseWifi(payload: ByteArray): Pair<String, Boolean>? {
        fun walk(bytes: ByteArray): Map<Int, ByteArray> {
            val map = mutableMapOf<Int, ByteArray>()
            var i = 0
            while (i + 4 <= bytes.size) {
                val type = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
                val len = ((bytes[i + 2].toInt() and 0xFF) shl 8) or (bytes[i + 3].toInt() and 0xFF)
                if (i + 4 + len > bytes.size) break
                map[type] = bytes.copyOfRange(i + 4, i + 4 + len)
                i += 4 + len
            }
            return map
        }
        val credential = walk(payload)[CREDENTIAL] ?: return null
        val fields = walk(credential)
        val ssid = fields[SSID]?.decodeToString() ?: return null
        return ssid to ((fields[NETWORK_KEY]?.size ?: 0) > 0)
    }

    // endregion

    // region vCard 3.0 (MIME text/vcard)

    data class Contact(
        val name: String,
        val phone: String = "",
        val email: String = "",
        val organization: String = "",
        val url: String = "",
    )

    private fun esc(s: String) = s.replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;").replace("\n", "\\n")

    fun vcard(c: Contact): String = buildString {
        append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
        append("N:;").append(esc(c.name.trim())).append(";;;\r\n")
        append("FN:").append(esc(c.name.trim())).append("\r\n")
        if (c.phone.isNotBlank()) append("TEL:").append(esc(c.phone.trim())).append("\r\n")
        if (c.email.isNotBlank()) append("EMAIL:").append(esc(c.email.trim())).append("\r\n")
        if (c.organization.isNotBlank()) append("ORG:").append(esc(c.organization.trim())).append("\r\n")
        if (c.url.isNotBlank()) append("URL:").append(esc(c.url.trim())).append("\r\n")
        append("END:VCARD\r\n")
    }

    /** Display name of a vCard (FN, else N), or null. */
    fun vcardName(text: String): String? {
        val lines = text.lines()
        val fn = lines.firstOrNull { it.startsWith("FN", ignoreCase = true) }?.substringAfter(':')
        val n = lines.firstOrNull { it.startsWith("N:", ignoreCase = true) || it.startsWith("N;", ignoreCase = true) }
            ?.substringAfter(':')?.split(';')?.filter { it.isNotBlank() }?.reversed()?.joinToString(" ")
        return (fn ?: n)?.replace("\\,", ",")?.replace("\\;", ";")?.trim()?.takeIf { it.isNotEmpty() }
    }

    // endregion

    // region URIs

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Adds https:// when the user typed a bare domain. */
    fun normaliseUrl(input: String): String? {
        val t = input.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        val withScheme = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(t)) t else "https://$t"
        val host = withScheme.substringAfter("://", "").substringBefore('/')
        if (withScheme.startsWith("http", ignoreCase = true) && (host.isEmpty() || !host.contains('.'))) return null
        return withScheme
    }

    fun phone(number: String): String? = number.filter { it.isDigit() || it == '+' }.takeIf { it.count(Char::isDigit) >= 3 }?.let { "tel:$it" }

    fun sms(number: String, body: String): String? {
        val n = number.filter { it.isDigit() || it == '+' }.takeIf { it.count(Char::isDigit) >= 3 } ?: return null
        return if (body.isBlank()) "sms:$n" else "sms:$n?body=${enc(body)}"
    }

    fun email(address: String, subject: String, body: String): String? {
        val a = address.trim()
        if (!Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(a)) return null
        val q = listOfNotNull(subject.takeIf { it.isNotBlank() }?.let { "subject=${enc(it)}" }, body.takeIf { it.isNotBlank() }?.let { "body=${enc(it)}" })
        return "mailto:$a" + if (q.isEmpty()) "" else "?" + q.joinToString("&")
    }

    fun geo(lat: String, lon: String): String? {
        val la = lat.trim().replace(',', '.').toDoubleOrNull() ?: return null
        val lo = lon.trim().replace(',', '.').toDoubleOrNull() ?: return null
        if (la !in -90.0..90.0 || lo !in -180.0..180.0) return null
        return "geo:$la,$lo"
    }

    // endregion

    // region Able targets on tags and in UID bindings (NFC-002)

    /** `able://action/<id>`, `able://camera`, `able://app/<pkg>`, `able://activity/<pkg>/<class>`. */
    fun targetUri(target: ButtonTarget): String = when (target) {
        is ButtonTarget.Catalog -> "able://action/${target.actionId}"
        ButtonTarget.Camera -> "able://camera"
        is ButtonTarget.App -> "able://app/${target.packageName}"
        is ButtonTarget.Activity -> "able://activity/${target.packageName}/${target.className}"
    }

    private val token = Regex("^[A-Za-z0-9._$-]+$")

    fun parseTarget(uri: String?): ButtonTarget? {
        if (uri == null || !uri.startsWith("able://")) return null
        val parts = uri.removePrefix("able://").split('/')
        return when (parts.firstOrNull()) {
            "action" -> parts.getOrNull(1)?.takeIf { parts.size == 2 && token.matches(it) }?.let { ButtonTarget.Catalog(it) }
            "camera" -> ButtonTarget.Camera.takeIf { parts.size == 1 }
            "app" -> parts.getOrNull(1)?.takeIf { parts.size == 2 && token.matches(it) }?.let { ButtonTarget.App(it) }
            "activity" -> if (parts.size == 3 && token.matches(parts[1]) && token.matches(parts[2])) ButtonTarget.Activity(parts[1], parts[2]) else null
            else -> null
        }
    }

    // endregion

    fun hex(bytes: ByteArray): String = bytes.joinToString(":") { "%02X".format(it) }
}
