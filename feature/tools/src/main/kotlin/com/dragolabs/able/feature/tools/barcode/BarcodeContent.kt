package com.dragolabs.able.feature.tools.barcode

import java.net.URLDecoder
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * QR-001 smart content recognition and QR-002 payload builders. Pure Kotlin (no Android types) so
 * it is covered by JVM tests. Formats: ZXing's de-facto standards (WIFI:, MECARD:, MATMSG:, SMSTO:),
 * RFC 6350 vCard 3.0, RFC 5545 VEVENT, RFC 5870 geo:, RFC 6068 mailto:, RFC 3966 tel:.
 */
sealed interface ScanContent {
    val raw: String

    data class Url(override val raw: String, val url: String) : ScanContent
    data class Wifi(override val raw: String, val ssid: String, val password: String, val security: WifiSecurity, val hidden: Boolean) : ScanContent
    data class Contact(override val raw: String, val card: ContactCard) : ScanContent
    data class Geo(override val raw: String, val latitude: Double, val longitude: Double, val query: String?) : ScanContent
    data class Email(override val raw: String, val to: String, val subject: String, val body: String) : ScanContent
    data class Sms(override val raw: String, val number: String, val body: String) : ScanContent
    data class Phone(override val raw: String, val number: String) : ScanContent
    data class Event(override val raw: String, val event: CalendarEvent) : ScanContent
    data class Product(override val raw: String, val code: String) : ScanContent
    data class Text(override val raw: String) : ScanContent
}

enum class WifiSecurity(val key: String) { WPA("WPA"), WEP("WEP"), NONE("nopass"), SAE("SAE") }

data class ContactCard(
    val name: String = "",
    val organization: String = "",
    val title: String = "",
    val phones: List<String> = emptyList(),
    val emails: List<String> = emptyList(),
    val address: String = "",
    val url: String = "",
    val note: String = "",
)

/** Start/end in epoch milliseconds; [allDay] for date-only events. */
data class CalendarEvent(
    val summary: String = "",
    val startMs: Long? = null,
    val endMs: Long? = null,
    val allDay: Boolean = false,
    val location: String = "",
    val description: String = "",
)

private val PRODUCT_FORMATS = setOf("EAN_8", "EAN_13", "UPC_A", "UPC_E")

object BarcodeContent {

    fun parse(text: String, format: String = "QR_CODE"): ScanContent {
        val t = text.trim()
        val upper = t.uppercase()
        return when {
            format in PRODUCT_FORMATS && t.all(Char::isDigit) -> ScanContent.Product(text, t)
            upper.startsWith("HTTP://") || upper.startsWith("HTTPS://") -> ScanContent.Url(text, t)
            upper.startsWith("URLTO:") -> ScanContent.Url(text, t.substring(6))
            upper.startsWith("WIFI:") -> parseWifi(text, t) ?: ScanContent.Text(text)
            upper.startsWith("BEGIN:VCARD") -> ScanContent.Contact(text, parseVCard(t))
            upper.startsWith("MECARD:") -> ScanContent.Contact(text, parseMeCard(t))
            upper.startsWith("GEO:") -> parseGeo(text, t) ?: ScanContent.Text(text)
            upper.startsWith("MAILTO:") -> parseMailto(text, t)
            upper.startsWith("MATMSG:") -> parseMatmsg(text, t)
            upper.startsWith("SMSTO:") || upper.startsWith("MMSTO:") -> {
                val rest = t.substringAfter(':')
                ScanContent.Sms(text, rest.substringBefore(':'), if (':' in rest) rest.substringAfter(':') else "")
            }
            upper.startsWith("SMS:") -> {
                val rest = t.substring(4)
                val body = queryParam(rest.substringAfter('?', ""), "body")
                ScanContent.Sms(text, rest.substringBefore('?').substringBefore(';'), body)
            }
            upper.startsWith("TEL:") -> ScanContent.Phone(text, t.substring(4))
            upper.startsWith("BEGIN:VEVENT") || (upper.startsWith("BEGIN:VCALENDAR") && "BEGIN:VEVENT" in upper) ->
                parseEvent(t)?.let { ScanContent.Event(text, it) } ?: ScanContent.Text(text)
            looksLikeWebAddress(t) -> ScanContent.Url(text, "https://$t")
            else -> ScanContent.Text(text)
        }
    }

    private fun looksLikeWebAddress(t: String): Boolean =
        !t.contains(' ') && t.startsWith("www.", ignoreCase = true) && t.length > 5 && '.' in t.substring(4)

    // region parsers

    /** Splits "K:v;K2:v2;;" honouring backslash escapes. */
    internal fun splitFields(body: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val cur = StringBuilder()
        var i = 0
        fun flush() {
            val s = cur.toString()
            cur.clear()
            if (s.isEmpty()) return
            val idx = indexOfUnescaped(s, ':')
            if (idx > 0) out += s.substring(0, idx).uppercase() to unescape(s.substring(idx + 1))
        }
        while (i < body.length) {
            val c = body[i]
            if (c == '\\' && i + 1 < body.length) {
                cur.append(c).append(body[i + 1]); i += 2; continue
            }
            if (c == ';') flush() else cur.append(c)
            i++
        }
        flush()
        return out
    }

    private fun indexOfUnescaped(s: String, ch: Char): Int {
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\') { i += 2; continue }
            if (s[i] == ch) return i
            i++
        }
        return -1
    }

    private fun unescape(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) { sb.append(s[i + 1]); i += 2 } else { sb.append(s[i]); i++ }
        }
        return sb.toString()
    }

    private fun parseWifi(raw: String, t: String): ScanContent.Wifi? {
        val fields = splitFields(t.substring(5)).toMap()
        val ssid = fields["S"] ?: return null
        val type = fields["T"].orEmpty().uppercase()
        val security = when {
            type.startsWith("WPA") -> WifiSecurity.WPA
            type == "SAE" -> WifiSecurity.SAE
            type == "WEP" -> WifiSecurity.WEP
            else -> if (fields["P"].isNullOrEmpty()) WifiSecurity.NONE else WifiSecurity.WPA
        }
        return ScanContent.Wifi(raw, ssid, fields["P"].orEmpty(), security, fields["H"].equals("true", true))
    }

    private fun parseMeCard(t: String): ContactCard {
        val fields = splitFields(t.substring(7))
        fun all(k: String) = fields.filter { it.first == k }.map { it.second }.filter(String::isNotBlank)
        val n = all("N").firstOrNull().orEmpty()
        // MECARD names are "Last,First".
        val name = if (',' in n) n.split(',', limit = 2).let { "${it[1].trim()} ${it[0].trim()}".trim() } else n
        return ContactCard(
            name = name,
            organization = all("ORG").firstOrNull().orEmpty(),
            phones = all("TEL"),
            emails = all("EMAIL"),
            address = all("ADR").firstOrNull().orEmpty(),
            url = all("URL").firstOrNull().orEmpty(),
            note = all("NOTE").firstOrNull().orEmpty(),
        )
    }

    /** Unfolded "NAME;PARAMS:value" lines of a vCard / iCalendar text. */
    internal fun contentLines(t: String): List<Pair<String, String>> {
        val unfolded = t.replace("\r\n", "\n").replace("\r", "\n").replace(Regex("\n[ \t]"), "")
        return unfolded.lines().mapNotNull { line ->
            val idx = line.indexOf(':')
            if (idx <= 0) null else line.substring(0, idx).substringBefore(';').uppercase() to vUnescape(line.substring(idx + 1))
        }
    }

    private fun vUnescape(s: String) = s.replace("\\n", "\n").replace("\\N", "\n").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")

    private fun parseVCard(t: String): ContactCard {
        val lines = contentLines(t)
        fun all(k: String) = lines.filter { it.first == k }.map { it.second.trim() }.filter(String::isNotBlank)
        val fn = all("FN").firstOrNull() ?: all("N").firstOrNull()?.split(';')?.let { p ->
            listOf(p.getOrNull(1), p.getOrNull(0)).filterNot { it.isNullOrBlank() }.joinToString(" ")
        }.orEmpty()
        return ContactCard(
            name = fn,
            organization = all("ORG").firstOrNull()?.replace(';', ' ')?.trim().orEmpty(),
            title = all("TITLE").firstOrNull().orEmpty(),
            phones = all("TEL"),
            emails = all("EMAIL"),
            address = all("ADR").firstOrNull()?.split(';')?.filter(String::isNotBlank)?.joinToString(", ").orEmpty(),
            url = all("URL").firstOrNull().orEmpty(),
            note = all("NOTE").firstOrNull().orEmpty(),
        )
    }

    private fun parseGeo(raw: String, t: String): ScanContent.Geo? {
        val body = t.substring(4)
        val coords = body.substringBefore('?').substringBefore(';').split(',')
        val lat = coords.getOrNull(0)?.trim()?.toDoubleOrNull() ?: return null
        val lon = coords.getOrNull(1)?.trim()?.toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        val q = queryParam(body.substringAfter('?', ""), "q").ifBlank { null }
        return ScanContent.Geo(raw, lat, lon, q)
    }

    private fun queryParam(query: String, name: String): String =
        query.split('&').firstOrNull { it.substringBefore('=').equals(name, true) }
            ?.substringAfter('=', "")?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }.orEmpty()

    private fun parseMailto(raw: String, t: String): ScanContent.Email {
        val rest = t.substring(7)
        val q = rest.substringAfter('?', "")
        val to = runCatching { URLDecoder.decode(rest.substringBefore('?'), "UTF-8") }.getOrDefault(rest.substringBefore('?'))
        return ScanContent.Email(raw, to, queryParam(q, "subject"), queryParam(q, "body"))
    }

    private fun parseMatmsg(raw: String, t: String): ScanContent.Email {
        val f = splitFields(t.substring(7)).toMap()
        return ScanContent.Email(raw, f["TO"].orEmpty(), f["SUB"].orEmpty(), f["BODY"].orEmpty())
    }

    private fun parseEvent(t: String): CalendarEvent? {
        val start = t.uppercase().indexOf("BEGIN:VEVENT")
        val end = t.uppercase().indexOf("END:VEVENT").let { if (it < 0) t.length else it }
        if (start < 0) return null
        val lines = contentLines(t.substring(start, end))
        fun one(k: String) = lines.firstOrNull { it.first == k }?.second?.trim().orEmpty()
        val (s, allDay) = parseIcalDate(one("DTSTART"))
        val (e, _) = parseIcalDate(one("DTEND"))
        val ev = CalendarEvent(one("SUMMARY"), s, e, allDay, one("LOCATION"), one("DESCRIPTION"))
        return if (ev.summary.isBlank() && ev.startMs == null) null else ev
    }

    /** "20261219", "20261219T153000" (local) or "20261219T153000Z" (UTC). */
    internal fun parseIcalDate(v: String): Pair<Long?, Boolean> {
        if (v.isBlank()) return null to false
        return runCatching {
            if (v.length == 8) {
                LocalDate.parse(v, DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() to true
            } else {
                val utc = v.endsWith("Z")
                val ldt = LocalDateTime.parse(v.removeSuffix("Z").take(15), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"))
                (if (utc) ldt.toInstant(ZoneOffset.UTC) else ldt.atZone(ZoneId.systemDefault()).toInstant()).toEpochMilli() to false
            }
        }.getOrElse { null to false }
    }

    // endregion

    // region builders (QR-002)

    private fun escMe(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:").replace("\"", "\\\"")
    private fun escV(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun wifi(ssid: String, password: String, security: WifiSecurity, hidden: Boolean): String = buildString {
        append("WIFI:T:").append(security.key).append(";S:").append(escMe(ssid)).append(';')
        if (security != WifiSecurity.NONE) append("P:").append(escMe(password)).append(';')
        if (hidden) append("H:true;")
        append(';')
    }

    fun vCard(c: ContactCard): String = buildString {
        append("BEGIN:VCARD\nVERSION:3.0\n")
        val parts = c.name.trim().split(Regex("\\s+"))
        val last = if (parts.size > 1) parts.last() else ""
        val first = if (parts.size > 1) parts.dropLast(1).joinToString(" ") else c.name.trim()
        append("N:").append(escV(last)).append(';').append(escV(first)).append(";;;\n")
        append("FN:").append(escV(c.name.trim())).append('\n')
        if (c.organization.isNotBlank()) append("ORG:").append(escV(c.organization)).append('\n')
        if (c.title.isNotBlank()) append("TITLE:").append(escV(c.title)).append('\n')
        c.phones.filter(String::isNotBlank).forEach { append("TEL:").append(it.trim()).append('\n') }
        c.emails.filter(String::isNotBlank).forEach { append("EMAIL:").append(it.trim()).append('\n') }
        if (c.address.isNotBlank()) append("ADR:;;").append(escV(c.address)).append(";;;;\n")
        if (c.url.isNotBlank()) append("URL:").append(c.url.trim()).append('\n')
        if (c.note.isNotBlank()) append("NOTE:").append(escV(c.note)).append('\n')
        append("END:VCARD")
    }

    fun email(to: String, subject: String, body: String): String = buildString {
        append("mailto:").append(to.trim())
        val q = listOfNotNull(subject.takeIf(String::isNotBlank)?.let { "subject=" + enc(it) }, body.takeIf(String::isNotBlank)?.let { "body=" + enc(it) })
        if (q.isNotEmpty()) append('?').append(q.joinToString("&"))
    }

    fun sms(number: String, body: String): String = "SMSTO:${number.trim()}:$body"

    fun phone(number: String): String = "tel:" + number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }

    fun geo(lat: Double, lon: Double, query: String = ""): String =
        "geo:${"%.6f".format(java.util.Locale.ROOT, lat)},${"%.6f".format(java.util.Locale.ROOT, lon)}" +
            if (query.isNotBlank()) "?q=" + enc(query) else ""

    fun event(e: CalendarEvent): String = buildString {
        val fmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
        val dayFmt = DateTimeFormatter.BASIC_ISO_DATE.withZone(ZoneId.systemDefault())
        fun stamp(ms: Long) = if (e.allDay) dayFmt.format(java.time.Instant.ofEpochMilli(ms)) else fmt.format(java.time.Instant.ofEpochMilli(ms))
        append("BEGIN:VEVENT\n")
        append("SUMMARY:").append(escV(e.summary)).append('\n')
        e.startMs?.let { append("DTSTART").append(if (e.allDay) ";VALUE=DATE:" else ":").append(stamp(it)).append('\n') }
        e.endMs?.let { append("DTEND").append(if (e.allDay) ";VALUE=DATE:" else ":").append(stamp(it)).append('\n') }
        if (e.location.isNotBlank()) append("LOCATION:").append(escV(e.location)).append('\n')
        if (e.description.isNotBlank()) append("DESCRIPTION:").append(escV(e.description)).append('\n')
        append("END:VEVENT")
    }

    fun url(input: String): String {
        val t = input.trim()
        return if (t.isEmpty() || t.contains("://") || t.startsWith("mailto:", true)) t else "https://$t"
    }

    // endregion
}
