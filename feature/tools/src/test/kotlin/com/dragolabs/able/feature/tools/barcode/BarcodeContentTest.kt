package com.dragolabs.able.feature.tools.barcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BarcodeContentTest {

    private inline fun <reified T : ScanContent> parse(text: String, format: String = "QR_CODE"): T {
        val c = BarcodeContent.parse(text, format)
        assertTrue("expected ${T::class.simpleName} but was $c", c is T)
        return c as T
    }

    @Test
    fun recognisesUrls() {
        assertEquals("https://example.org/a?b=1", parse<ScanContent.Url>("https://example.org/a?b=1").url)
        assertEquals("http://x.it", parse<ScanContent.Url>("HTTP://x.it".lowercase()).url)
        assertEquals("https://www.example.org", parse<ScanContent.Url>("www.example.org").url)
        assertEquals("https://a.b", parse<ScanContent.Url>("URLTO:https://a.b").url)
        parse<ScanContent.Text>("www. not a url")
    }

    @Test
    fun parsesWifiWithEscapes() {
        val w = parse<ScanContent.Wifi>("WIFI:T:WPA;S:My\\;Net;P:pa\\:ss\\\\w;H:true;;")
        assertEquals("My;Net", w.ssid)
        assertEquals("pa:ss\\w", w.password)
        assertEquals(WifiSecurity.WPA, w.security)
        assertTrue(w.hidden)
        val open = parse<ScanContent.Wifi>("WIFI:S:Cafe;T:nopass;;")
        assertEquals(WifiSecurity.NONE, open.security)
        assertFalse(open.hidden)
        parse<ScanContent.Text>("WIFI:T:WPA;P:x;;")
    }

    @Test
    fun wifiBuilderRoundTrips() {
        val payload = BarcodeContent.wifi("a;b,c", "p\"w:d", WifiSecurity.SAE, hidden = true)
        val w = parse<ScanContent.Wifi>(payload)
        assertEquals("a;b,c", w.ssid)
        assertEquals("p\"w:d", w.password)
        assertEquals(WifiSecurity.SAE, w.security)
        assertTrue(w.hidden)
        assertEquals("WIFI:T:nopass;S:Free;;", BarcodeContent.wifi("Free", "ignored", WifiSecurity.NONE, false))
    }

    @Test
    fun parsesMeCard() {
        val c = parse<ScanContent.Contact>("MECARD:N:Rossi,Mario;TEL:+39 333 1;TEL:02 1;EMAIL:m@r.it;ORG:ACME;;").card
        assertEquals("Mario Rossi", c.name)
        assertEquals(listOf("+39 333 1", "02 1"), c.phones)
        assertEquals(listOf("m@r.it"), c.emails)
        assertEquals("ACME", c.organization)
    }

    @Test
    fun vCardRoundTrips() {
        val card = ContactCard("Anna Maria Bianchi", "Drago, Labs", "CTO", listOf("+391"), listOf("a@b.it"), "Via Roma 1", "https://x.it", "line1\nline2")
        val c = parse<ScanContent.Contact>(BarcodeContent.vCard(card)).card
        assertEquals(card.name, c.name)
        assertEquals(card.organization, c.organization)
        assertEquals(card.title, c.title)
        assertEquals(card.phones, c.phones)
        assertEquals(card.emails, c.emails)
        assertEquals("Via Roma 1", c.address)
        assertEquals(card.url, c.url)
        assertEquals(card.note, c.note)
    }

    @Test
    fun vCardWithoutFnUsesN() {
        val c = parse<ScanContent.Contact>("BEGIN:VCARD\r\nVERSION:3.0\r\nN:Verdi;Luca;;;\r\nTEL;TYPE=CELL:123\r\nEND:VCARD").card
        assertEquals("Luca Verdi", c.name)
        assertEquals(listOf("123"), c.phones)
    }

    @Test
    fun parsesGeo() {
        val g = parse<ScanContent.Geo>("geo:45.4642,9.19?q=Duomo%20di%20Milano")
        assertEquals(45.4642, g.latitude, 1e-9)
        assertEquals(9.19, g.longitude, 1e-9)
        assertEquals("Duomo di Milano", g.query)
        parse<ScanContent.Text>("geo:200,10")
        val built = parse<ScanContent.Geo>(BarcodeContent.geo(-33.8688, 151.2093, "Opera House"))
        assertEquals(-33.8688, built.latitude, 1e-6)
        assertEquals("Opera House", built.query)
    }

    @Test
    fun parsesEmailForms() {
        val m = parse<ScanContent.Email>("mailto:a@b.it?subject=Ciao%20a%20tutti&body=x%26y")
        assertEquals("a@b.it", m.to)
        assertEquals("Ciao a tutti", m.subject)
        assertEquals("x&y", m.body)
        val mat = parse<ScanContent.Email>("MATMSG:TO:c@d.it;SUB:Hi;BODY:Text;;")
        assertEquals("c@d.it", mat.to)
        assertEquals("Hi", mat.subject)
        val built = parse<ScanContent.Email>(BarcodeContent.email("e@f.it", "S & T", "a b"))
        assertEquals("S & T", built.subject)
        assertEquals("a b", built.body)
        assertEquals("mailto:e@f.it", BarcodeContent.email("e@f.it", "", ""))
    }

    @Test
    fun parsesSmsAndPhone() {
        val s = parse<ScanContent.Sms>("SMSTO:+39123:hello: world")
        assertEquals("+39123", s.number)
        assertEquals("hello: world", s.body)
        val s2 = parse<ScanContent.Sms>("sms:555?body=hi%20there")
        assertEquals("555", s2.number)
        assertEquals("hi there", s2.body)
        assertEquals("+39 02 1234", parse<ScanContent.Phone>("tel:+39 02 1234").number)
        assertEquals("tel:+39021234", BarcodeContent.phone("+39 (02) 1234"))
        assertEquals("SMSTO:12:ok", BarcodeContent.sms(" 12 ", "ok"))
    }

    @Test
    fun parsesEventsAndRoundTrips() {
        val e = parse<ScanContent.Event>("BEGIN:VCALENDAR\nBEGIN:VEVENT\nSUMMARY:Meet\\, plan\nDTSTART:20261219T100000Z\nDTEND:20261219T110000Z\nLOCATION:Room 1\nEND:VEVENT\nEND:VCALENDAR").event
        assertEquals("Meet, plan", e.summary)
        assertEquals(1_797_674_400_000L, e.startMs)
        assertEquals(3_600_000L, e.endMs!! - e.startMs!!)
        assertEquals("Room 1", e.location)
        assertFalse(e.allDay)

        val src = CalendarEvent("Party; fun", 1_797_674_400_000L, 1_797_681_600_000L, false, "Home", "Bring food")
        val back = parse<ScanContent.Event>(BarcodeContent.event(src)).event
        assertEquals(src, back)

        val day = parse<ScanContent.Event>("BEGIN:VEVENT\nSUMMARY:Holiday\nDTSTART;VALUE=DATE:20261225\nEND:VEVENT").event
        assertTrue(day.allDay)
        assertNotNull(day.startMs)
    }

    @Test
    fun icalDateFallsBackOnGarbage() {
        assertNull(BarcodeContent.parseIcalDate("notadate").first)
        assertNull(BarcodeContent.parseIcalDate("").first)
    }

    @Test
    fun productCodesOnlyForRetailFormats() {
        assertEquals("8001234567890", parse<ScanContent.Product>("8001234567890", "EAN_13").code)
        parse<ScanContent.Text>("8001234567890", "QR_CODE")
        parse<ScanContent.Product>("012345678905", "UPC_A")
    }

    @Test
    fun urlBuilderAddsScheme() {
        assertEquals("https://able.app", BarcodeContent.url(" able.app "))
        assertEquals("http://x", BarcodeContent.url("http://x"))
        assertEquals("", BarcodeContent.url("  "))
    }
}
