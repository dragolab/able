package com.dragolabs.able.feature.tools.obd

/**
 * Short descriptions of common generic (SAE-defined) fault codes, written by the Able team in
 * our own words. The code structure (P/C/B/U, generic vs manufacturer ranges) follows SAE
 * J2012 / ISO 15031-6. No manufacturer or third-party database is included: manufacturer-specific
 * ranges are labelled as such, and uncommon generic codes fall back to the subsystem name.
 */
enum class DtcSystem(val label: Txt) {
    POWERTRAIN(Txt("Powertrain", "Motore e trasmissione")),
    CHASSIS(Txt("Chassis", "Telaio")),
    BODY(Txt("Body", "Carrozzeria")),
    NETWORK(Txt("Network / communication", "Rete / comunicazione")),
}

data class DtcInfo(
    val code: String,
    val system: DtcSystem,
    /** True for SAE-defined codes, false for manufacturer-specific ranges. */
    val generic: Boolean,
    /** Our description, or null when we do not have one. */
    val description: Txt?,
    /** Subsystem of the code family (e.g. "Ignition system or misfire"), when generic. */
    val area: Txt?,
)

object DtcDescriptions {

    private val CODE = Regex("^[PCBU][0-3][0-9A-F]{3}$")

    fun isValid(code: String) = CODE.matches(code)

    fun describe(code: String): DtcInfo {
        val c = code.substringBefore('-').uppercase()
        val system = when (c.firstOrNull()) {
            'C' -> DtcSystem.CHASSIS
            'B' -> DtcSystem.BODY
            'U' -> DtcSystem.NETWORK
            else -> DtcSystem.POWERTRAIN
        }
        val generic = isGeneric(c)
        return DtcInfo(
            code = c,
            system = system,
            generic = generic,
            description = if (generic) table[c] else null,
            area = if (generic && system == DtcSystem.POWERTRAIN) powertrainArea(c) else null,
        )
    }

    /** SAE J2012 ranges: P0/P2/P34-P39, C0/C3, B0/B3, U0/U3 are generic; the rest manufacturer-specific. */
    fun isGeneric(code: String): Boolean {
        if (code.length < 3) return false
        val d = code[1]
        return when (code[0]) {
            'P' -> d == '0' || d == '2' || (d == '3' && code[2] in '4'..'9')
            'C', 'B', 'U' -> d == '0' || d == '3'
            else -> false
        }
    }

    private fun powertrainArea(code: String): Txt? {
        if (code[1] != '0') return when {
            code[1] == '2' -> Txt("Fuel, air and emission controls", "Carburante, aria e controllo emissioni")
            code[1] == '3' -> Txt("Fuel, air and emission controls", "Carburante, aria e controllo emissioni")
            else -> null
        }
        return when (code[2]) {
            '0' -> Txt("Fuel and air metering, auxiliary emission controls", "Dosaggio aria/carburante, emissioni ausiliarie")
            '1', '2' -> Txt("Fuel and air metering", "Dosaggio aria/carburante")
            '3' -> Txt("Ignition system or misfire", "Accensione o mancate accensioni")
            '4' -> Txt("Auxiliary emission controls", "Controlli emissioni ausiliari")
            '5' -> Txt("Vehicle speed, idle control and auxiliary inputs", "Velocità, controllo minimo e ingressi ausiliari")
            '6' -> Txt("Control module and outputs", "Centralina e uscite")
            '7', '8', '9' -> Txt("Transmission", "Trasmissione")
            'A' -> Txt("Hybrid propulsion", "Propulsione ibrida")
            else -> null
        }
    }

    private val SENSOR_FAULTS = listOf(
        Txt("circuit", "circuito"),
        Txt("circuit low voltage", "circuito tensione bassa"),
        Txt("circuit high voltage", "circuito tensione alta"),
        Txt("slow response", "risposta lenta"),
        Txt("no activity detected", "nessuna attività rilevata"),
        Txt("heater circuit", "circuito riscaldatore"),
    )

    private val table: Map<String, Txt> by lazy { build() }

    val size: Int get() = table.size

    private fun build(): Map<String, Txt> {
        val m = HashMap<String, Txt>(512)
        RAW.trimIndent().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            val parts = line.split('|')
            if (parts.size == 3) m[parts[0]] = Txt(parts[1], parts[2])
        }
        // Generated families.
        m["P0300"] = Txt("Random or multiple cylinder misfire detected", "Mancate accensioni casuali o su più cilindri")
        for (n in 1..12) {
            m["P03%02d".format(n)] = Txt("Cylinder $n misfire detected", "Mancata accensione cilindro $n")
            m["P02%02d".format(n)] = Txt("Injector circuit open / fault, cylinder $n", "Circuito iniettore cilindro $n aperto o guasto")
            val coil = ('A' + n - 1)
            m["P0%03d".format(350 + n)] = Txt("Ignition coil $coil primary/secondary circuit (usually cylinder $n)", "Circuito primario/secondario bobina $coil (di solito cilindro $n)")
            m["P06%02d".format(70 + n)] = Txt("Glow plug circuit, cylinder $n", "Circuito candeletta cilindro $n")
        }
        val o2Bases = listOf(130 to "bank 1 sensor 1", 136 to "bank 1 sensor 2", 142 to "bank 1 sensor 3", 150 to "bank 2 sensor 1", 156 to "bank 2 sensor 2", 162 to "bank 2 sensor 3")
        val o2BasesIt = listOf("banco 1 sensore 1", "banco 1 sensore 2", "banco 1 sensore 3", "banco 2 sensore 1", "banco 2 sensore 2", "banco 2 sensore 3")
        o2Bases.forEachIndexed { idx, (base, en) ->
            val start = base
            SENSOR_FAULTS.forEachIndexed { k, fault ->
                m["P0%03d".format(start + k)] = Txt("O2 sensor ${fault.en}, $en", "Sonda lambda ${o2BasesIt[idx]}: ${fault.it}")
            }
        }
        return m
    }

    // CODE|English|Italiano — our own short wording.
    private const val RAW = """
P0010|Camshaft A actuator circuit, bank 1|Circuito attuatore albero a camme A, banco 1
P0011|Camshaft A timing over-advanced or performance, bank 1|Fasatura albero a camme A troppo anticipata o prestazioni, banco 1
P0012|Camshaft A timing over-retarded, bank 1|Fasatura albero a camme A troppo ritardata, banco 1
P0013|Camshaft B actuator circuit, bank 1|Circuito attuatore albero a camme B, banco 1
P0014|Camshaft B timing over-advanced or performance, bank 1|Fasatura albero a camme B troppo anticipata o prestazioni, banco 1
P0015|Camshaft B timing over-retarded, bank 1|Fasatura albero a camme B troppo ritardata, banco 1
P0016|Crankshaft/camshaft position correlation, bank 1 sensor A|Correlazione albero motore/albero a camme, banco 1 sensore A
P0017|Crankshaft/camshaft position correlation, bank 1 sensor B|Correlazione albero motore/albero a camme, banco 1 sensore B
P0018|Crankshaft/camshaft position correlation, bank 2 sensor A|Correlazione albero motore/albero a camme, banco 2 sensore A
P0019|Crankshaft/camshaft position correlation, bank 2 sensor B|Correlazione albero motore/albero a camme, banco 2 sensore B
P0020|Camshaft A actuator circuit, bank 2|Circuito attuatore albero a camme A, banco 2
P0021|Camshaft A timing over-advanced or performance, bank 2|Fasatura albero a camme A troppo anticipata o prestazioni, banco 2
P0022|Camshaft A timing over-retarded, bank 2|Fasatura albero a camme A troppo ritardata, banco 2
P0030|O2 sensor heater control circuit, bank 1 sensor 1|Circuito comando riscaldatore sonda lambda, banco 1 sensore 1
P0031|O2 sensor heater circuit low, bank 1 sensor 1|Circuito riscaldatore sonda lambda basso, banco 1 sensore 1
P0032|O2 sensor heater circuit high, bank 1 sensor 1|Circuito riscaldatore sonda lambda alto, banco 1 sensore 1
P0036|O2 sensor heater control circuit, bank 1 sensor 2|Circuito comando riscaldatore sonda lambda, banco 1 sensore 2
P0037|O2 sensor heater circuit low, bank 1 sensor 2|Circuito riscaldatore sonda lambda basso, banco 1 sensore 2
P0038|O2 sensor heater circuit high, bank 1 sensor 2|Circuito riscaldatore sonda lambda alto, banco 1 sensore 2
P0045|Turbo/supercharger boost control A circuit|Circuito controllo sovralimentazione A
P0046|Turbo/supercharger boost control A range/performance|Controllo sovralimentazione A fuori campo/prestazioni
P0047|Turbo/supercharger boost control A circuit low|Circuito controllo sovralimentazione A basso
P0048|Turbo/supercharger boost control A circuit high|Circuito controllo sovralimentazione A alto
P0050|O2 sensor heater control circuit, bank 2 sensor 1|Circuito comando riscaldatore sonda lambda, banco 2 sensore 1
P0051|O2 sensor heater circuit low, bank 2 sensor 1|Circuito riscaldatore sonda lambda basso, banco 2 sensore 1
P0052|O2 sensor heater circuit high, bank 2 sensor 1|Circuito riscaldatore sonda lambda alto, banco 2 sensore 1
P0056|O2 sensor heater control circuit, bank 2 sensor 2|Circuito comando riscaldatore sonda lambda, banco 2 sensore 2
P0057|O2 sensor heater circuit low, bank 2 sensor 2|Circuito riscaldatore sonda lambda basso, banco 2 sensore 2
P0058|O2 sensor heater circuit high, bank 2 sensor 2|Circuito riscaldatore sonda lambda alto, banco 2 sensore 2
P0068|Manifold pressure / air flow vs throttle position correlation|Correlazione pressione collettore / flusso aria e posizione farfalla
P0069|Manifold pressure vs barometric pressure correlation|Correlazione pressione collettore e pressione barometrica
P0071|Ambient air temperature sensor range/performance|Sensore temperatura esterna fuori campo/prestazioni
P0072|Ambient air temperature sensor circuit low|Circuito sensore temperatura esterna basso
P0073|Ambient air temperature sensor circuit high|Circuito sensore temperatura esterna alto
P0087|Fuel rail / system pressure too low|Pressione rail / sistema carburante troppo bassa
P0088|Fuel rail / system pressure too high|Pressione rail / sistema carburante troppo alta
P0089|Fuel pressure regulator 1 performance|Prestazioni regolatore pressione carburante 1
P0090|Fuel pressure regulator 1 control circuit|Circuito comando regolatore pressione carburante 1
P0093|Fuel system leak detected, large leak|Perdita impianto carburante rilevata (grande)
P0095|Intake air temperature sensor 2 circuit|Circuito sensore temperatura aria aspirata 2
P0097|Intake air temperature sensor 2 circuit low|Circuito sensore temperatura aria aspirata 2 basso
P0098|Intake air temperature sensor 2 circuit high|Circuito sensore temperatura aria aspirata 2 alto
P0100|Mass air flow (MAF) sensor circuit|Circuito sensore flusso massa aria (MAF)
P0101|Mass air flow (MAF) sensor range/performance|Sensore MAF fuori campo/prestazioni
P0102|Mass air flow (MAF) sensor circuit low|Circuito sensore MAF basso
P0103|Mass air flow (MAF) sensor circuit high|Circuito sensore MAF alto
P0104|Mass air flow (MAF) sensor circuit intermittent|Circuito sensore MAF intermittente
P0105|Manifold pressure (MAP) / barometric sensor circuit|Circuito sensore pressione collettore (MAP) / barometrico
P0106|Manifold pressure (MAP) sensor range/performance|Sensore MAP fuori campo/prestazioni
P0107|Manifold pressure (MAP) sensor circuit low|Circuito sensore MAP basso
P0108|Manifold pressure (MAP) sensor circuit high|Circuito sensore MAP alto
P0109|Manifold pressure (MAP) sensor circuit intermittent|Circuito sensore MAP intermittente
P0110|Intake air temperature sensor 1 circuit|Circuito sensore temperatura aria aspirata 1
P0111|Intake air temperature sensor 1 range/performance|Sensore temperatura aria aspirata 1 fuori campo/prestazioni
P0112|Intake air temperature sensor 1 circuit low|Circuito sensore temperatura aria aspirata 1 basso
P0113|Intake air temperature sensor 1 circuit high|Circuito sensore temperatura aria aspirata 1 alto
P0114|Intake air temperature sensor 1 circuit intermittent|Circuito sensore temperatura aria aspirata 1 intermittente
P0115|Coolant temperature sensor 1 circuit|Circuito sensore temperatura refrigerante 1
P0116|Coolant temperature sensor 1 range/performance|Sensore temperatura refrigerante 1 fuori campo/prestazioni
P0117|Coolant temperature sensor 1 circuit low|Circuito sensore temperatura refrigerante 1 basso
P0118|Coolant temperature sensor 1 circuit high|Circuito sensore temperatura refrigerante 1 alto
P0119|Coolant temperature sensor 1 circuit intermittent|Circuito sensore temperatura refrigerante 1 intermittente
P0120|Throttle/pedal position sensor A circuit|Circuito sensore posizione farfalla/pedale A
P0121|Throttle/pedal position sensor A range/performance|Sensore posizione farfalla/pedale A fuori campo/prestazioni
P0122|Throttle/pedal position sensor A circuit low|Circuito sensore posizione farfalla/pedale A basso
P0123|Throttle/pedal position sensor A circuit high|Circuito sensore posizione farfalla/pedale A alto
P0124|Throttle/pedal position sensor A intermittent|Sensore posizione farfalla/pedale A intermittente
P0125|Coolant temperature too low for closed-loop fuel control|Temperatura refrigerante insufficiente per il controllo in anello chiuso
P0126|Coolant temperature too low for stable operation|Temperatura refrigerante insufficiente per funzionamento stabile
P0128|Coolant below thermostat regulating temperature (thermostat)|Refrigerante sotto la temperatura del termostato (termostato)
P0170|Fuel trim malfunction, bank 1|Anomalia correzione carburante, banco 1
P0171|System too lean, bank 1|Miscela troppo magra, banco 1
P0172|System too rich, bank 1|Miscela troppo ricca, banco 1
P0173|Fuel trim malfunction, bank 2|Anomalia correzione carburante, banco 2
P0174|System too lean, bank 2|Miscela troppo magra, banco 2
P0175|System too rich, bank 2|Miscela troppo ricca, banco 2
P0190|Fuel rail pressure sensor A circuit|Circuito sensore pressione rail A
P0191|Fuel rail pressure sensor A range/performance|Sensore pressione rail A fuori campo/prestazioni
P0192|Fuel rail pressure sensor A circuit low|Circuito sensore pressione rail A basso
P0193|Fuel rail pressure sensor A circuit high|Circuito sensore pressione rail A alto
P0194|Fuel rail pressure sensor A intermittent|Sensore pressione rail A intermittente
P0200|Injector circuit open / fault|Circuito iniettori aperto o guasto
P0217|Engine over-temperature condition|Surriscaldamento motore
P0218|Transmission fluid over-temperature condition|Surriscaldamento olio cambio
P0219|Engine over-speed condition|Fuorigiri motore
P0220|Throttle/pedal position sensor B circuit|Circuito sensore posizione farfalla/pedale B
P0221|Throttle/pedal position sensor B range/performance|Sensore posizione farfalla/pedale B fuori campo/prestazioni
P0222|Throttle/pedal position sensor B circuit low|Circuito sensore posizione farfalla/pedale B basso
P0223|Throttle/pedal position sensor B circuit high|Circuito sensore posizione farfalla/pedale B alto
P0230|Fuel pump primary circuit|Circuito primario pompa carburante
P0231|Fuel pump secondary circuit low|Circuito secondario pompa carburante basso
P0232|Fuel pump secondary circuit high|Circuito secondario pompa carburante alto
P0234|Turbo/supercharger A overboost|Sovralimentazione A eccessiva (overboost)
P0235|Boost pressure sensor A circuit|Circuito sensore pressione sovralimentazione A
P0236|Boost pressure sensor A range/performance|Sensore pressione sovralimentazione A fuori campo/prestazioni
P0237|Boost pressure sensor A circuit low|Circuito sensore pressione sovralimentazione A basso
P0238|Boost pressure sensor A circuit high|Circuito sensore pressione sovralimentazione A alto
P0299|Turbo/supercharger A underboost|Sovralimentazione A insufficiente (underboost)
P0313|Misfire detected with low fuel|Mancate accensioni con livello carburante basso
P0314|Single cylinder misfire (cylinder not specified)|Mancata accensione su un cilindro (non specificato)
P0316|Misfire detected on start-up (first 1000 revolutions)|Mancate accensioni all'avvio (primi 1000 giri)
P0325|Knock sensor 1 circuit, bank 1|Circuito sensore battito 1, banco 1
P0326|Knock sensor 1 range/performance, bank 1|Sensore battito 1 fuori campo/prestazioni, banco 1
P0327|Knock sensor 1 circuit low, bank 1|Circuito sensore battito 1 basso, banco 1
P0328|Knock sensor 1 circuit high, bank 1|Circuito sensore battito 1 alto, banco 1
P0329|Knock sensor 1 circuit intermittent, bank 1|Circuito sensore battito 1 intermittente, banco 1
P0330|Knock sensor 2 circuit, bank 2|Circuito sensore battito 2, banco 2
P0331|Knock sensor 2 range/performance, bank 2|Sensore battito 2 fuori campo/prestazioni, banco 2
P0332|Knock sensor 2 circuit low, bank 2|Circuito sensore battito 2 basso, banco 2
P0333|Knock sensor 2 circuit high, bank 2|Circuito sensore battito 2 alto, banco 2
P0335|Crankshaft position sensor A circuit|Circuito sensore posizione albero motore A
P0336|Crankshaft position sensor A range/performance|Sensore posizione albero motore A fuori campo/prestazioni
P0337|Crankshaft position sensor A circuit low|Circuito sensore posizione albero motore A basso
P0338|Crankshaft position sensor A circuit high|Circuito sensore posizione albero motore A alto
P0339|Crankshaft position sensor A intermittent|Sensore posizione albero motore A intermittente
P0340|Camshaft position sensor A circuit, bank 1|Circuito sensore posizione albero a camme A, banco 1
P0341|Camshaft position sensor A range/performance, bank 1|Sensore albero a camme A fuori campo/prestazioni, banco 1
P0342|Camshaft position sensor A circuit low, bank 1|Circuito sensore albero a camme A basso, banco 1
P0343|Camshaft position sensor A circuit high, bank 1|Circuito sensore albero a camme A alto, banco 1
P0344|Camshaft position sensor A intermittent, bank 1|Sensore albero a camme A intermittente, banco 1
P0345|Camshaft position sensor A circuit, bank 2|Circuito sensore posizione albero a camme A, banco 2
P0346|Camshaft position sensor A range/performance, bank 2|Sensore albero a camme A fuori campo/prestazioni, banco 2
P0347|Camshaft position sensor A circuit low, bank 2|Circuito sensore albero a camme A basso, banco 2
P0348|Camshaft position sensor A circuit high, bank 2|Circuito sensore albero a camme A alto, banco 2
P0349|Camshaft position sensor A intermittent, bank 2|Sensore albero a camme A intermittente, banco 2
P0365|Camshaft position sensor B circuit, bank 1|Circuito sensore posizione albero a camme B, banco 1
P0366|Camshaft position sensor B range/performance, bank 1|Sensore albero a camme B fuori campo/prestazioni, banco 1
P0380|Glow plug / heater circuit A|Circuito candelette / riscaldatore A
P0381|Glow plug / heater indicator circuit|Circuito spia candelette
P0382|Glow plug / heater circuit B|Circuito candelette / riscaldatore B
P0390|Camshaft position sensor B circuit, bank 2|Circuito sensore posizione albero a camme B, banco 2
P0400|Exhaust gas recirculation (EGR) flow|Flusso ricircolo gas di scarico (EGR)
P0401|EGR flow insufficient|Flusso EGR insufficiente
P0402|EGR flow excessive|Flusso EGR eccessivo
P0403|EGR control circuit|Circuito comando EGR
P0404|EGR control circuit range/performance|Comando EGR fuori campo/prestazioni
P0405|EGR sensor A circuit low|Circuito sensore EGR A basso
P0406|EGR sensor A circuit high|Circuito sensore EGR A alto
P0407|EGR sensor B circuit low|Circuito sensore EGR B basso
P0408|EGR sensor B circuit high|Circuito sensore EGR B alto
P0409|EGR sensor A circuit|Circuito sensore EGR A
P0410|Secondary air injection system|Sistema iniezione aria secondaria
P0411|Secondary air injection incorrect flow|Flusso aria secondaria errato
P0412|Secondary air switching valve A circuit|Circuito valvola commutazione aria secondaria A
P0418|Secondary air pump relay A circuit|Circuito relè pompa aria secondaria A
P0420|Catalyst efficiency below threshold, bank 1|Efficienza catalizzatore sotto soglia, banco 1
P0421|Warm-up catalyst efficiency below threshold, bank 1|Efficienza pre-catalizzatore sotto soglia, banco 1
P0430|Catalyst efficiency below threshold, bank 2|Efficienza catalizzatore sotto soglia, banco 2
P0431|Warm-up catalyst efficiency below threshold, bank 2|Efficienza pre-catalizzatore sotto soglia, banco 2
P0440|Evaporative emission (EVAP) system|Sistema emissioni evaporative (EVAP)
P0441|EVAP incorrect purge flow|Flusso spurgo EVAP errato
P0442|EVAP small leak detected|Piccola perdita EVAP rilevata
P0443|EVAP purge control valve circuit|Circuito valvola spurgo EVAP
P0444|EVAP purge control valve circuit open|Circuito valvola spurgo EVAP aperto
P0445|EVAP purge control valve circuit shorted|Circuito valvola spurgo EVAP in corto
P0446|EVAP vent control circuit|Circuito comando sfiato EVAP
P0447|EVAP vent control circuit open|Circuito comando sfiato EVAP aperto
P0448|EVAP vent control circuit shorted|Circuito comando sfiato EVAP in corto
P0449|EVAP vent valve/solenoid circuit|Circuito valvola/solenoide sfiato EVAP
P0450|EVAP pressure sensor/switch|Sensore/interruttore pressione EVAP
P0451|EVAP pressure sensor range/performance|Sensore pressione EVAP fuori campo/prestazioni
P0452|EVAP pressure sensor low|Sensore pressione EVAP basso
P0453|EVAP pressure sensor high|Sensore pressione EVAP alto
P0454|EVAP pressure sensor intermittent|Sensore pressione EVAP intermittente
P0455|EVAP large leak detected|Grande perdita EVAP rilevata
P0456|EVAP very small leak detected|Perdita EVAP molto piccola rilevata
P0457|EVAP leak detected (fuel cap loose or missing)|Perdita EVAP rilevata (tappo carburante allentato o assente)
P0460|Fuel level sensor A circuit|Circuito sensore livello carburante A
P0461|Fuel level sensor A range/performance|Sensore livello carburante A fuori campo/prestazioni
P0462|Fuel level sensor A circuit low|Circuito sensore livello carburante A basso
P0463|Fuel level sensor A circuit high|Circuito sensore livello carburante A alto
P0464|Fuel level sensor A intermittent|Sensore livello carburante A intermittente
P0475|Exhaust pressure control valve|Valvola controllo pressione scarico
P0480|Cooling fan 1 control circuit|Circuito comando ventola raffreddamento 1
P0481|Cooling fan 2 control circuit|Circuito comando ventola raffreddamento 2
P0482|Cooling fan 3 control circuit|Circuito comando ventola raffreddamento 3
P0496|EVAP high purge flow|Flusso spurgo EVAP eccessivo
P0497|EVAP low purge flow|Flusso spurgo EVAP insufficiente
P0500|Vehicle speed sensor A|Sensore velocità veicolo A
P0501|Vehicle speed sensor A range/performance|Sensore velocità veicolo A fuori campo/prestazioni
P0502|Vehicle speed sensor A circuit low|Circuito sensore velocità veicolo A basso
P0503|Vehicle speed sensor A intermittent/erratic|Sensore velocità veicolo A intermittente/irregolare
P0505|Idle air control system|Sistema controllo minimo
P0506|Idle speed lower than expected|Regime minimo più basso del previsto
P0507|Idle speed higher than expected|Regime minimo più alto del previsto
P0520|Oil pressure sensor/switch circuit|Circuito sensore/interruttore pressione olio
P0521|Oil pressure sensor range/performance|Sensore pressione olio fuori campo/prestazioni
P0522|Oil pressure sensor circuit low|Circuito sensore pressione olio basso
P0523|Oil pressure sensor circuit high|Circuito sensore pressione olio alto
P0524|Engine oil pressure too low|Pressione olio motore troppo bassa
P0530|A/C refrigerant pressure sensor A circuit|Circuito sensore pressione refrigerante A/C A
P0532|A/C refrigerant pressure sensor A low|Sensore pressione refrigerante A/C A basso
P0533|A/C refrigerant pressure sensor A high|Sensore pressione refrigerante A/C A alto
P0544|Exhaust gas temperature sensor circuit, bank 1 sensor 1|Circuito sensore temperatura gas di scarico, banco 1 sensore 1
P0545|Exhaust gas temperature sensor circuit low, bank 1 sensor 1|Circuito sensore temperatura scarico basso, banco 1 sensore 1
P0546|Exhaust gas temperature sensor circuit high, bank 1 sensor 1|Circuito sensore temperatura scarico alto, banco 1 sensore 1
P0551|Power steering pressure sensor range/performance|Sensore pressione servosterzo fuori campo/prestazioni
P0560|System voltage|Tensione di sistema
P0561|System voltage unstable|Tensione di sistema instabile
P0562|System voltage low|Tensione di sistema bassa
P0563|System voltage high|Tensione di sistema alta
P0571|Brake switch A circuit|Circuito interruttore freno A
P0597|Thermostat heater control circuit open|Circuito comando riscaldatore termostato aperto
P0598|Thermostat heater control circuit low|Circuito comando riscaldatore termostato basso
P0599|Thermostat heater control circuit high|Circuito comando riscaldatore termostato alto
P0600|Serial communication link|Collegamento di comunicazione seriale
P0601|Control module memory checksum error|Errore checksum memoria centralina
P0602|Control module programming error|Errore di programmazione centralina
P0603|Control module keep-alive memory (KAM) error|Errore memoria permanente (KAM) centralina
P0604|Control module RAM error|Errore RAM centralina
P0605|Control module ROM error|Errore ROM centralina
P0606|Control module processor|Processore centralina
P0607|Control module performance|Prestazioni centralina
P0610|Control module vehicle options error|Errore opzioni veicolo in centralina
P0611|Fuel injector control module performance|Prestazioni modulo comando iniettori
P0620|Generator control circuit|Circuito comando alternatore
P0621|Generator lamp control circuit|Circuito comando spia alternatore
P0622|Generator field control circuit|Circuito comando campo alternatore
P0627|Fuel pump A control circuit open|Circuito comando pompa carburante A aperto
P0630|VIN not programmed or mismatch (engine control module)|VIN non programmato o non corrispondente (centralina motore)
P0638|Throttle actuator range/performance, bank 1|Attuatore farfalla fuori campo/prestazioni, banco 1
P0641|Sensor reference voltage A circuit open|Circuito tensione di riferimento sensori A aperto
P0642|Sensor reference voltage A circuit low|Circuito tensione di riferimento sensori A basso
P0643|Sensor reference voltage A circuit high|Circuito tensione di riferimento sensori A alto
P0645|A/C clutch relay control circuit|Circuito comando relè frizione compressore A/C
P0650|Malfunction indicator lamp (MIL) control circuit|Circuito comando spia avaria motore (MIL)
P0651|Sensor reference voltage B circuit open|Circuito tensione di riferimento sensori B aperto
P0670|Glow plug control module circuit|Circuito modulo comando candelette
P0685|Engine control module power relay circuit open|Circuito relè alimentazione centralina motore aperto
P0688|Engine control module power relay sense circuit open|Circuito rilevamento relè alimentazione centralina aperto
P0691|Cooling fan 1 control circuit low|Circuito comando ventola 1 basso
P0692|Cooling fan 1 control circuit high|Circuito comando ventola 1 alto
P0700|Transmission control system (MIL request)|Sistema di controllo cambio (richiesta spia MIL)
P0705|Transmission range sensor circuit (PRNDL)|Circuito sensore posizione selettore cambio (PRNDL)
P0706|Transmission range sensor range/performance|Sensore posizione selettore fuori campo/prestazioni
P0710|Transmission fluid temperature sensor A circuit|Circuito sensore temperatura olio cambio A
P0711|Transmission fluid temperature sensor A range/performance|Sensore temperatura olio cambio A fuori campo/prestazioni
P0715|Input/turbine speed sensor A circuit|Circuito sensore velocità ingresso/turbina A
P0716|Input/turbine speed sensor A range/performance|Sensore velocità ingresso/turbina A fuori campo/prestazioni
P0717|Input/turbine speed sensor A no signal|Sensore velocità ingresso/turbina A senza segnale
P0720|Output speed sensor circuit|Circuito sensore velocità uscita cambio
P0725|Engine speed input circuit|Circuito ingresso regime motore
P0730|Incorrect gear ratio|Rapporto marcia errato
P0731|Gear 1 incorrect ratio|Rapporto 1a marcia errato
P0732|Gear 2 incorrect ratio|Rapporto 2a marcia errato
P0733|Gear 3 incorrect ratio|Rapporto 3a marcia errato
P0734|Gear 4 incorrect ratio|Rapporto 4a marcia errato
P0735|Gear 5 incorrect ratio|Rapporto 5a marcia errato
P0736|Reverse incorrect ratio|Rapporto retromarcia errato
P0740|Torque converter clutch solenoid circuit|Circuito solenoide frizione convertitore di coppia
P0741|Torque converter clutch performance or stuck off|Frizione convertitore: prestazioni o bloccata disinserita
P0742|Torque converter clutch stuck on|Frizione convertitore bloccata inserita
P0743|Torque converter clutch solenoid electrical|Solenoide frizione convertitore: guasto elettrico
P0750|Shift solenoid A|Solenoide cambio marcia A
P0751|Shift solenoid A performance or stuck off|Solenoide cambio marcia A: prestazioni o bloccato disinserito
P0752|Shift solenoid A stuck on|Solenoide cambio marcia A bloccato inserito
P0753|Shift solenoid A electrical|Solenoide cambio marcia A: guasto elettrico
P0755|Shift solenoid B|Solenoide cambio marcia B
P0756|Shift solenoid B performance or stuck off|Solenoide cambio marcia B: prestazioni o bloccato disinserito
P0757|Shift solenoid B stuck on|Solenoide cambio marcia B bloccato inserito
P0758|Shift solenoid B electrical|Solenoide cambio marcia B: guasto elettrico
P0760|Shift solenoid C|Solenoide cambio marcia C
P0765|Shift solenoid D|Solenoide cambio marcia D
P0770|Shift solenoid E|Solenoide cambio marcia E
P0780|Shift error|Errore di cambiata
P0796|Pressure control solenoid C performance or stuck off|Solenoide controllo pressione C: prestazioni o bloccato disinserito
P0850|Park/neutral switch input circuit|Circuito ingresso interruttore P/N
P2002|Particulate filter efficiency below threshold, bank 1|Efficienza filtro antiparticolato sotto soglia, banco 1
P2004|Intake manifold runner control stuck open, bank 1|Comando condotti collettore bloccato aperto, banco 1
P2006|Intake manifold runner control stuck closed, bank 1|Comando condotti collettore bloccato chiuso, banco 1
P2008|Intake manifold runner control circuit open, bank 1|Circuito comando condotti collettore aperto, banco 1
P2015|Intake manifold runner position sensor range/performance, bank 1|Sensore posizione condotti collettore fuori campo/prestazioni, banco 1
P2031|Exhaust gas temperature sensor circuit, bank 1 sensor 2|Circuito sensore temperatura scarico, banco 1 sensore 2
P2032|Exhaust gas temperature sensor circuit low, bank 1 sensor 2|Circuito sensore temperatura scarico basso, banco 1 sensore 2
P2033|Exhaust gas temperature sensor circuit high, bank 1 sensor 2|Circuito sensore temperatura scarico alto, banco 1 sensore 2
P203F|Reductant (AdBlue/DEF) level too low|Livello riducente (AdBlue) troppo basso
P2047|Reductant injector circuit open, bank 1 unit 1|Circuito iniettore riducente aperto, banco 1 unità 1
P2080|Exhaust gas temperature sensor range/performance, bank 1 sensor 1|Sensore temperatura scarico fuori campo/prestazioni, banco 1 sensore 1
P2096|Post-catalyst fuel trim too lean, bank 1|Correzione post-catalizzatore troppo magra, banco 1
P2097|Post-catalyst fuel trim too rich, bank 1|Correzione post-catalizzatore troppo ricca, banco 1
P2098|Post-catalyst fuel trim too lean, bank 2|Correzione post-catalizzatore troppo magra, banco 2
P2099|Post-catalyst fuel trim too rich, bank 2|Correzione post-catalizzatore troppo ricca, banco 2
P20B9|Reductant heater A control circuit open|Circuito comando riscaldatore riducente A aperto
P20E8|Reductant pressure too low|Pressione riducente troppo bassa
P20EE|SCR NOx catalyst efficiency below threshold, bank 1|Efficienza catalizzatore SCR NOx sotto soglia, banco 1
P2100|Throttle actuator motor circuit open|Circuito motore attuatore farfalla aperto
P2101|Throttle actuator motor circuit range/performance|Motore attuatore farfalla fuori campo/prestazioni
P2104|Throttle actuator system: forced idle|Sistema farfalla: minimo forzato
P2105|Throttle actuator system: forced engine shutdown|Sistema farfalla: spegnimento motore forzato
P2106|Throttle actuator system: forced limited power|Sistema farfalla: potenza limitata forzata
P2110|Throttle actuator system: forced limited RPM|Sistema farfalla: regime limitato forzato
P2111|Throttle actuator system stuck open|Sistema farfalla bloccato aperto
P2112|Throttle actuator system stuck closed|Sistema farfalla bloccato chiuso
P2118|Throttle actuator motor current range/performance|Corrente motore farfalla fuori campo/prestazioni
P2119|Throttle actuator throttle body range/performance|Corpo farfallato fuori campo/prestazioni
P2122|Accelerator pedal position sensor D circuit low|Circuito sensore pedale acceleratore D basso
P2123|Accelerator pedal position sensor D circuit high|Circuito sensore pedale acceleratore D alto
P2127|Accelerator pedal position sensor E circuit low|Circuito sensore pedale acceleratore E basso
P2128|Accelerator pedal position sensor E circuit high|Circuito sensore pedale acceleratore E alto
P2135|Throttle position sensors A/B voltage correlation|Correlazione tensione sensori farfalla A/B
P2138|Accelerator pedal sensors D/E voltage correlation|Correlazione tensione sensori pedale D/E
P2177|System too lean off idle, bank 1|Miscela troppo magra fuori dal minimo, banco 1
P2178|System too rich off idle, bank 1|Miscela troppo ricca fuori dal minimo, banco 1
P2179|System too lean off idle, bank 2|Miscela troppo magra fuori dal minimo, banco 2
P2180|System too rich off idle, bank 2|Miscela troppo ricca fuori dal minimo, banco 2
P2187|System too lean at idle, bank 1|Miscela troppo magra al minimo, banco 1
P2188|System too rich at idle, bank 1|Miscela troppo ricca al minimo, banco 1
P2189|System too lean at idle, bank 2|Miscela troppo magra al minimo, banco 2
P2190|System too rich at idle, bank 2|Miscela troppo ricca al minimo, banco 2
P2195|O2 sensor signal stuck lean, bank 1 sensor 1|Segnale sonda lambda bloccato magro, banco 1 sensore 1
P2196|O2 sensor signal stuck rich, bank 1 sensor 1|Segnale sonda lambda bloccato ricco, banco 1 sensore 1
P2197|O2 sensor signal stuck lean, bank 2 sensor 1|Segnale sonda lambda bloccato magro, banco 2 sensore 1
P2198|O2 sensor signal stuck rich, bank 2 sensor 1|Segnale sonda lambda bloccato ricco, banco 2 sensore 1
P2200|NOx sensor circuit, bank 1|Circuito sensore NOx, banco 1
P2201|NOx sensor circuit range/performance, bank 1|Sensore NOx fuori campo/prestazioni, banco 1
P2227|Barometric pressure sensor range/performance|Sensore pressione barometrica fuori campo/prestazioni
P2228|Barometric pressure sensor circuit low|Circuito sensore pressione barometrica basso
P2229|Barometric pressure sensor circuit high|Circuito sensore pressione barometrica alto
P2263|Turbo/supercharger boost system performance|Prestazioni sistema di sovralimentazione
P2270|O2 sensor signal stuck lean, bank 1 sensor 2|Segnale sonda lambda bloccato magro, banco 1 sensore 2
P2271|O2 sensor signal stuck rich, bank 1 sensor 2|Segnale sonda lambda bloccato ricco, banco 1 sensore 2
P2279|Intake air system leak|Perdita nel sistema di aspirazione
P2293|Fuel pressure regulator 2 performance|Prestazioni regolatore pressione carburante 2
P2299|Brake pedal and accelerator pedal incompatible|Pedale freno e acceleratore incompatibili
P2413|EGR system performance|Prestazioni sistema EGR
P2425|EGR cooling valve control circuit open|Circuito comando valvola raffreddamento EGR aperto
P2452|Particulate filter pressure sensor A circuit|Circuito sensore pressione filtro antiparticolato A
P2453|Particulate filter pressure sensor A range/performance|Sensore pressione filtro antiparticolato A fuori campo/prestazioni
P2454|Particulate filter pressure sensor A circuit low|Circuito sensore pressione filtro antiparticolato A basso
P2455|Particulate filter pressure sensor A circuit high|Circuito sensore pressione filtro antiparticolato A alto
P2457|EGR cooling system performance|Prestazioni raffreddamento EGR
P2458|Particulate filter regeneration duration|Durata rigenerazione filtro antiparticolato
P2459|Particulate filter regeneration frequency|Frequenza rigenerazione filtro antiparticolato
P2463|Particulate filter soot accumulation|Accumulo fuliggine nel filtro antiparticolato
P2510|Engine control module power relay sense range/performance|Rilevamento relè alimentazione centralina fuori campo/prestazioni
P2563|Turbo boost control position sensor range/performance|Sensore posizione controllo turbo fuori campo/prestazioni
P2610|Control module internal engine-off timer performance|Prestazioni timer interno a motore spento della centralina
P2635|Fuel pump A low flow/performance|Pompa carburante A portata bassa/prestazioni
P2646|Rocker arm actuator A performance or stuck off, bank 1|Attuatore bilancieri A: prestazioni o bloccato disinserito, banco 1
P2647|Rocker arm actuator A stuck on, bank 1|Attuatore bilancieri A bloccato inserito, banco 1
P2A00|O2 sensor circuit range/performance, bank 1 sensor 1|Circuito sonda lambda fuori campo/prestazioni, banco 1 sensore 1
P2BAD|NOx exceedance, root cause unknown|Superamento NOx, causa sconosciuta
C0035|Left front wheel speed sensor circuit|Circuito sensore velocità ruota anteriore sinistra
C0040|Right front wheel speed sensor circuit|Circuito sensore velocità ruota anteriore destra
C0045|Left rear wheel speed sensor circuit|Circuito sensore velocità ruota posteriore sinistra
C0050|Right rear wheel speed sensor circuit|Circuito sensore velocità ruota posteriore destra
U0001|High-speed CAN communication bus|Bus di comunicazione CAN alta velocità
U0002|High-speed CAN communication bus performance|Prestazioni bus CAN alta velocità
U0010|Medium-speed CAN communication bus|Bus di comunicazione CAN media velocità
U0073|Control module communication bus A off|Bus di comunicazione A delle centraline spento
U0074|Control module communication bus B off|Bus di comunicazione B delle centraline spento
U0100|Lost communication with engine control module A|Comunicazione persa con la centralina motore A
U0101|Lost communication with transmission control module|Comunicazione persa con la centralina del cambio
U0102|Lost communication with transfer case control module|Comunicazione persa con la centralina del ripartitore
U0103|Lost communication with gear shift module|Comunicazione persa con il modulo selettore marce
U0104|Lost communication with cruise control module|Comunicazione persa con il modulo cruise control
U0105|Lost communication with fuel injector control module|Comunicazione persa con il modulo iniettori
U0106|Lost communication with glow plug control module|Comunicazione persa con il modulo candelette
U0107|Lost communication with throttle actuator control module|Comunicazione persa con il modulo farfalla
U0109|Lost communication with fuel pump control module|Comunicazione persa con il modulo pompa carburante
U0121|Lost communication with ABS control module|Comunicazione persa con la centralina ABS
U0122|Lost communication with vehicle dynamics control module|Comunicazione persa con il controllo dinamico del veicolo
U0126|Lost communication with steering angle sensor module|Comunicazione persa con il sensore angolo sterzo
U0128|Lost communication with park brake control module|Comunicazione persa con il freno di stazionamento
U0129|Lost communication with brake system control module|Comunicazione persa con la centralina freni
U0131|Lost communication with power steering control module|Comunicazione persa con il servosterzo
U0140|Lost communication with body control module|Comunicazione persa con la centralina carrozzeria (BCM)
U0151|Lost communication with restraints (airbag) control module|Comunicazione persa con la centralina airbag
U0155|Lost communication with instrument cluster|Comunicazione persa con il quadro strumenti
U0164|Lost communication with HVAC control module|Comunicazione persa con il climatizzatore
U0167|Lost communication with immobilizer control module|Comunicazione persa con l'immobilizzatore
U0168|Lost communication with vehicle security control module|Comunicazione persa con il modulo antifurto
U0184|Lost communication with radio|Comunicazione persa con la radio
U0199|Lost communication with door control module A|Comunicazione persa con il modulo porta A
U0300|Control module software incompatibility|Incompatibilità software tra centraline
U0401|Invalid data received from engine control module A|Dati non validi dalla centralina motore A
U0402|Invalid data received from transmission control module|Dati non validi dalla centralina del cambio
U0415|Invalid data received from ABS control module|Dati non validi dalla centralina ABS
U0416|Invalid data received from vehicle dynamics control module|Dati non validi dal controllo dinamico del veicolo
U0422|Invalid data received from body control module|Dati non validi dalla centralina carrozzeria
U0423|Invalid data received from instrument cluster|Dati non validi dal quadro strumenti
"""
}
