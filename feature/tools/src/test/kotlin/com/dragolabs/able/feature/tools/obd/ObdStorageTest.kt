package com.dragolabs.able.feature.tools.obd

import android.bluetooth.BluetoothGattCharacteristic
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdStorageTest {

    @Test
    fun settingsJson_roundTrip() {
        val s = ObdSettings(
            cars = listOf(
                CarProfile("a", "Panda", FuelType.LPG, 1.2, 0.8, 0.75, ElmProtocol.ISO_9141_2, 0, 0x64, true, 9600, false, AdapterRef.Classic("00:11:22:33:44:55", "OBDII")),
                CarProfile("b", "Golf", adapter = AdapterRef.Wifi("192.168.0.10", 35000)),
                CarProfile("c", "Demo", adapter = AdapterRef.Demo),
            ),
            selectedCarId = "b",
            customPids = listOf(CustomPid("x", "Oil", "Oil", "221310", "A-40", "°C", -40.0, 150.0, "7E0")),
            dashboard = listOf(DashPage("1", listOf(DashGauge("010D", GaugeStyle.DIGITAL)))),
            liveSelection = listOf("010C", "C:x"),
            perfHistory = listOf(PerfResult(PerfTest(PerfTestKind.ACCELERATION, 0, 100), 123L, 9.5, 140.0, 100.0, 80)),
            terminalSafeMode = false,
            recordIntervalMs = 500,
            recordGps = true,
        )
        assertEquals(s, ObdJson.decode(ObdJson.encode(s)))
    }

    @Test
    fun settingsJson_corruptOrEmpty_fallsBackToDefaults() {
        assertEquals(ObdSettings(), ObdJson.decode(null))
        assertEquals(ObdSettings(), ObdJson.decode("{not json"))
        assertEquals("default", ObdJson.decode("{\"v\":1}").car.id)
    }

    @Test
    fun recordingCsv_roundTrip() {
        val cols = listOf(RecColumn("010C", "Engine speed", "rpm"), RecColumn("C:x", "Boost, abs", "kPa"))
        val text = RecordingCsv.headerLine(cols) + "\n" +
            RecordingCsv.row(0.0, 0L, listOf(800.0, null)) + "\n" +
            RecordingCsv.row(1.5, 1_500L, listOf(1234.25, 101.3)) + "\n"
        val rec = RecordingCsv.parse(text)!!
        assertEquals(listOf("010C", "C:x"), rec.columns.map { it.id })
        assertEquals("rpm", rec.columns[0].unit)
        assertEquals(1.5, rec.timesS[1], 0.0)
        assertTrue(rec.values[1][0].isNaN())
        assertEquals(1234.25, rec.values[0][1], 0.0)
        assertTrue(text.lines()[2].contains("1970-01-01T00:00:01.500Z"))
        assertNull(RecordingCsv.parse("garbage"))
    }

    @Test
    fun blePicker_prefersKnownLayouts() {
        val notify = BluetoothGattCharacteristic.PROPERTY_NOTIFY
        val write = BluetoothGattCharacteristic.PROPERTY_WRITE
        val wnr = BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
        fun u(x: Int) = UUID.fromString("0000%04x-0000-1000-8000-00805f9b34fb".format(x))
        val chars = listOf(
            GattCharSpec(u(0x180A), u(0x2A29), BluetoothGattCharacteristic.PROPERTY_READ),
            GattCharSpec(u(0xFFF0), u(0xFFF1), notify),
            GattCharSpec(u(0xFFF0), u(0xFFF2), wnr),
        )
        val (n, w) = BleCharacteristicPicker.pick(chars)!!
        assertEquals(u(0xFFF1), n.characteristic)
        assertEquals(u(0xFFF2), w.characteristic)

        val custom = UUID.fromString("e7810a71-73ae-499d-8c15-faa9aef0c3f2")
        val generic = BleCharacteristicPicker.pick(listOf(GattCharSpec(u(0x1801), u(0x2A05), notify), GattCharSpec(custom, custom, notify or write)))!!
        assertEquals(custom, generic.first.characteristic)
        assertEquals(custom, generic.second.characteristic)
        assertNull(BleCharacteristicPicker.pick(listOf(GattCharSpec(u(0x180F), u(0x2A19), notify))))
    }

    @Test
    fun vinDecoder() {
        assertTrue(VinDecoder.checkDigitValid("1M8GDM9AXKP042788"))
        assertFalse(VinDecoder.checkDigitValid("1M8GDM9A1KP042788"))
        assertEquals("Fiat", VinDecoder.manufacturer("ZFA31200000123456"))
        assertEquals(2019, VinDecoder.modelYear("1M8GDM9AXKP042788", currentYear = 2026))
        assertEquals(2024, VinDecoder.modelYear("ZFA312000R0123456", currentYear = 2026))
        assertNotNull(VinDecoder.region('W'))
        assertTrue(VinDecoder.summary("1M8GDM9AXKP042788", italian = false).contains("check digit valid"))
    }

    @Test
    fun iso15765_29bit_multiFrameVin_andKwpTerminal() {
        // CAN 29-bit, headers off: VIN arrives as ISO-TP multi-frame from two ECUs.
        val transport = SimulatedTransport(ElmSimulator(protocol = ElmProtocol.CAN_29_500))
        val session = Elm327Session(transport)
        val report = kotlinx.coroutines.runBlocking { session.initialize() }
        assertEquals(ElmProtocol.CAN_29_500, report.protocol)
        val info = kotlinx.coroutines.runBlocking { ObdDiagnostics(session, report.protocol).vehicleInfo() }
        assertEquals("WDB12345678901234", info.vin)

        // KWP fast init: single-frame values work and multi-PID is not attempted on non-CAN.
        val kwp = SimulatedTransport(ElmSimulator(protocol = ElmProtocol.KWP_FAST))
        val s2 = Elm327Session(kwp)
        val r2 = kotlinx.coroutines.runBlocking { s2.initialize() }
        assertEquals(ElmProtocol.KWP_FAST, r2.protocol)
        val (values, _) = kotlinx.coroutines.runBlocking { ObdDiagnostics(s2, r2.protocol).readPids(listOf(0x0C, 0x0D), multi = true) }
        assertEquals(setOf(0x0C, 0x0D), values.keys)
        assertTrue(kwp.received.none { it == "010C0D" })
    }
}
