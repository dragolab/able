package com.dragolabs.able.feature.tools.barcode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BarcodeFormatTest {

    @Test
    fun everyWritableFormatEncodesAValidSample() {
        val samples = mapOf(
            "QR_CODE" to "hello", "AZTEC" to "hello", "DATA_MATRIX" to "hello", "PDF_417" to "hello",
            "CODE_128" to "ABC-123", "CODE_39" to "ABC 123", "CODE_93" to "ABC123", "CODABAR" to "A123456B",
            "ITF" to "123456", "EAN_13" to "400638133393", "EAN_8" to "9638507", "UPC_A" to "03600029145", "UPC_E" to "0123456",
        )
        assertEquals(WritableFormats.toSet(), samples.keys)
        samples.forEach { (f, v) -> assertNotNull("$f should encode $v", encodeBarcode(v, f)) }
    }

    @Test
    fun invalidContentIsRejected() {
        assertNull(encodeBarcode("12AB", "EAN_13"))
        assertNull(encodeBarcode("12345", "ITF"))
        assertNull(encodeBarcode("", "QR_CODE"))
        assertNull(encodeBarcode("x", "NOT_A_FORMAT"))
    }

    @Test
    fun contrastFollowsWcag() {
        assertEquals(21.0, contrastRatio(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.01)
        assertEquals(1.0, contrastRatio(0xFF777777.toInt(), 0xFF777777.toInt()), 0.0001)
        assertTrue(contrastRatio(0xFFFFFF00.toInt(), 0xFFFFFFFF.toInt()) < 3.0)
        assertTrue(isLight(0xFFFFFFFF.toInt()))
        assertFalse(isLight(0xFF1A237E.toInt()))
    }

    @Test
    fun parsesColours() {
        assertEquals(0xFF112233.toInt(), parseHexColor("#112233"))
        assertEquals(0x80112233.toInt(), parseHexColor("80112233"))
        assertNull(parseHexColor("#12345"))
        assertEquals(0xFF0A141E.toInt(), parseCssColor("rgb(10, 20, 30)"))
        assertEquals(0xFFFFFFFF.toInt(), parseCssColor("#FFFFFF"))
        assertNull(parseCssColor(""))
        assertEquals("#112233", hexOf(0xFF112233.toInt()))
    }

    @Test
    fun labelsAreReadable() {
        assertEquals("QR", formatLabel("QR_CODE"))
        assertEquals("EAN-13", formatLabel("EAN_13"))
        assertEquals("PDF417", formatLabel("PDF_417"))
    }
}
