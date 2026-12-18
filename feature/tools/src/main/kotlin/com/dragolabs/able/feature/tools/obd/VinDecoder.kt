package com.dragolabs.able.feature.tools.obd

import java.util.Calendar

/**
 * Basic VIN facts from the public ISO 3779 / ISO 3780 structure: world region (first character),
 * a few well-known manufacturer identifiers (WMI), model year code (10th character, North America
 * and many other markets) and the check digit (mandatory only in North America).
 */
object VinDecoder {
    private val YEAR_CODES = "ABCDEFGHJKLMNPRSTVWXY123456789"

    private val WMI = mapOf(
        "ZFA" to "Fiat", "ZFF" to "Ferrari", "ZAR" to "Alfa Romeo", "ZLA" to "Lancia", "ZAM" to "Maserati", "ZHW" to "Lamborghini",
        "ZCF" to "Iveco", "ZDM" to "Ducati", "ZAP" to "Piaggio", "WVW" to "Volkswagen", "WV1" to "Volkswagen (commercial)",
        "WV2" to "Volkswagen (bus/van)", "WAU" to "Audi", "WBA" to "BMW", "WBS" to "BMW M", "WDB" to "Mercedes-Benz",
        "WDD" to "Mercedes-Benz", "W1K" to "Mercedes-Benz", "WP0" to "Porsche", "WF0" to "Ford (Germany)", "W0L" to "Opel/Vauxhall",
        "VF1" to "Renault", "VF3" to "Peugeot", "VF7" to "Citroën", "VR3" to "Peugeot", "VSS" to "SEAT", "TMB" to "Škoda",
        "UU1" to "Dacia", "YV1" to "Volvo", "YS3" to "Saab", "SAL" to "Land Rover", "SAJ" to "Jaguar", "SCC" to "Lotus",
        "JHM" to "Honda", "JT2" to "Toyota", "JTD" to "Toyota", "JN1" to "Nissan", "JMZ" to "Mazda", "JF1" to "Subaru",
        "JS2" to "Suzuki", "KMH" to "Hyundai", "KNA" to "Kia", "1FA" to "Ford (USA)", "1G1" to "Chevrolet (USA)",
        "1HG" to "Honda (USA)", "2T1" to "Toyota (Canada)", "3VW" to "Volkswagen (Mexico)", "5YJ" to "Tesla", "LRW" to "Tesla (China)",
        "XTA" to "Lada", "TRU" to "Audi (Hungary)", "VNK" to "Toyota (France)", "SB1" to "Toyota (UK)", "NMT" to "Toyota (Turkey)",
    )

    fun region(c: Char): Txt? = when (c) {
        in 'A'..'H' -> Txt("Africa", "Africa")
        in 'J'..'R' -> Txt("Asia", "Asia")
        in 'S'..'Z' -> Txt("Europe", "Europa")
        in '1'..'5' -> Txt("North America", "Nord America")
        '6', '7' -> Txt("Oceania", "Oceania")
        '8', '9', '0' -> Txt("South America", "Sud America")
        else -> null
    }

    fun manufacturer(vin: String): String? = WMI[vin.take(3)]

    /** Most recent model year matching the 10th character, not later than next year. */
    fun modelYear(vin: String, currentYear: Int = Calendar.getInstance().get(Calendar.YEAR)): Int? {
        if (vin.length != 17) return null
        val idx = YEAR_CODES.indexOf(vin[9])
        if (idx < 0) return null
        var year = 1980 + idx
        while (year + 30 <= currentYear + 1) year += 30
        return year
    }

    /** ISO 3779 check digit (position 9) as used in North America. */
    fun checkDigitValid(vin: String): Boolean {
        if (vin.length != 17) return false
        val weights = intArrayOf(8, 7, 6, 5, 4, 3, 2, 10, 0, 9, 8, 7, 6, 5, 4, 3, 2)
        var sum = 0
        for (i in 0 until 17) {
            val v = translit(vin[i]) ?: return false
            sum += v * weights[i]
        }
        val r = sum % 11
        return vin[8] == if (r == 10) 'X' else '0' + r
    }

    private fun translit(c: Char): Int? = when (c) {
        in '0'..'9' -> c - '0'
        'A', 'J' -> 1
        'B', 'K', 'S' -> 2
        'C', 'L', 'T' -> 3
        'D', 'M', 'U' -> 4
        'E', 'N', 'V' -> 5
        'F', 'W' -> 6
        'G', 'P', 'X' -> 7
        'H', 'Y' -> 8
        'R', 'Z' -> 9
        else -> null
    }

    fun summary(vin: String, italian: Boolean): String {
        val parts = mutableListOf<String>()
        manufacturer(vin)?.let { parts += it }
        region(vin.firstOrNull() ?: ' ')?.let { parts += it.get(italian) }
        modelYear(vin)?.let { parts += (if (italian) "anno modello ~" else "model year ~") + it }
        if (vin.length == 17 && vin[0] in '1'..'5') {
            parts += if (checkDigitValid(vin)) (if (italian) "cifra di controllo valida" else "check digit valid")
            else (if (italian) "cifra di controllo non valida" else "check digit invalid")
        }
        return parts.joinToString(" · ")
    }
}
