# Analisi Funzionalità Candidate e Blueprint di Integrazione AI per Able

**Stato:** Proposta / Ricerca prodotto (non ancora in scope v1 finché non approvata)  
**Data analisi:** 19 dicembre 2026  
**Progetto target:** Able Android Toolbox (`com.dragolabs.able`) — Kotlin, Jetpack Compose, Material 3, Android 13+, GPLv3, Local-First, Google Play + Sideload.

Questo documento analizza **18 proposte** (17 app open-source da F-Droid / IzzyOnDroid + 1 funzione GPS custom), valuta il loro senso strategico e tecnico all'interno di **Able**, verifica licenze e vincoli Google Play, e fornisce **specifiche tecniche e prompt pronti per l'implementazione assistita da AI**.

> **Nota legale sulle licenze:** Able adotta **GPLv3** per il codice sorgente.  
> - **MIT / Apache-2.0 / BSD:** compatibili con GPLv3 (ispirazione o riutilizzo con attribuzione).  
> - **GPL-3.0 / GPL-3.0-or-later:** compatibili con GPLv3 (con attribuzione e mantenimento licenza).  
> - **AGPL-3.0:** più restrittiva della GPLv3; **non copiare codice sorgente** da repository AGPL-3.0 in Able — usare esclusivamente come ispirazione funzionale (implementazione clean-room in Kotlin).

---

## 1. Matrice Decisionale Sintetica

| # | App / Funzione | Package ID | Licenza | Verdetto per Able | Impatto APK / Play Store |
| :-: | --- | --- | --- | --- | --- |
| 1 | **TagMacro** | `dev.tagmacro` | GPL-3.0+ | **CONSIGLIATA (Priorità Alta)** | Basso / Sicuro |
| 2 | **Barcode Scanner (Atharok)** | `com.atharok.barcodescanner` | GPL-3.0+ (ZXing Apache 2.0) | **CONSIGLIATA (Priorità Alta)** | Basso / Sicuro |
| 3 | **Percorsi tracciati con GPS** | *(Custom)* | — | **CONSIGLIATA (Priorità Alta)** | Basso / Sicuro (`FGS location`) |
| 4 | **NetLens** *(suite rete)* | `com.ventouxlabs.netlens` | AGPL-3.0 *(solo ispirazione!)* | **CONSIGLIATA (Priorità Alta — Clean-room)** | Basso / Sicuro |
| 5 | **Android IP Scanner** | `com.victorb.androidnetworkscanner` | MIT | **ACCORPARE IN NETLENS** | Nullo / Sicuro |
| 6 | **Nudge** | `dev.astraedus.nudge` | GPL-3.0 | **CONSIGLIATA (Priorità Media)** | Basso / Attenzione Play Accessibility |
| 7 | **Tapbar** | `com.earendel.tapbar` | MIT | **CONSIGLIATA (Priorità Media)** | Basso / Attenzione Play Accessibility |
| 8 | **OSS Card Wallet** | `com.akylas.cardwallet` | MIT | **OPZIONALE (Solo versione leggera)** | Basso (senza OpenCV/OCR) / Sicuro |
| 9 | **Smart Edge: Sidebar** | `com.imi.smartedge.sidebar.panel` | MIT | **OPZIONALE (Opt-in v2)** | Medio / Overlay + batteria |
| 10 | **Shellwave** | `io.github.lordofpolls.shellwave` | GPL-3.0 | **OPZIONALE (Solo WoL + Quick SSH)** | Medio / Sicuro |
| 11 | **NFC Archiver** | `com.nfcarchiver.nfc_archiver` | MIT | **OPZIONALE (Sotto-funzione NFC Tools)** | Basso / Sicuro |
| 12 | **DNSNet** | `dev.clombardo.dnsnet` | GPL-3.0 | **VALUTARE PER V2 (Conflitto VPN)** | Basso / Occupa slot `VpnService` |
| 13 | **CameraFileCopy (Cimbar)** | `org.cimbar.camerafilecopy` | MIT + MPL-2.0 | **SCONSIGLIATA** | Alto (C++ NDK + OpenCV) / Nicchia |
| 14 | **Metrodroid (FareBot)** | `au.id.micolous.farebot` | GPL-3.0+ | **SCONSIGLIATA** | Alto (manutenzione parser trasporti) |
| 15 | **Seal** | `com.junkfood.seal` | GPL-3.0 | **SCONSIGLIATA (Rischio Ban Play)** | Altissimo (Python/yt-dlp/FFmpeg) / Viola policy Play |
| 16 | **Omnitext** | `app.omnitext` | MIT | **SCONSIGLIATA** | Alto (PWA/WebView office suite) / Fuori tema |
| 17 | **Mesh+ (Meshtastic)** | `com.borodutch.meshplus` | MIT | **SCONSIGLIATA** | Medio / Richiede radio LoRa esterna |
| 18 | **CableSnap** | `com.persoack.cablesnap` | AGPL-3.0+ | **SCONSIGLIATA** | Fuori tema (fitness palestra, React Native) |

---

## 2. Schede Dettagliate: Funzioni CONSIGLIATE (Alto valore per Able)

### 2.1 TagMacro — Automazione e Gestione Tag NFC
- **Package ID:** `dev.tagmacro`
- **Store:** https://f-droid.org/packages/dev.tagmacro/
- **Source Code:** https://github.com/Unpiloted0852/TagMacro
- **Licenza:** GPL-3.0-or-later (compatibile con Able)
- **Funzioni dell'app:**
  - Trigger di automazioni al tocco di un tag NFC (toggle impostazioni, volume, avvio app, timer, invio messaggi/chiamate).
  - Lettura dettagli tecnici del chip NFC (UID, tipo tag, capacità, record NDEF).
  - Scrittura di record standard su tag NFC (credenziali Wi-Fi, URL, testo, contatti).
  - Formattazione e cancellazione tag NFC.
  - Zero permessi internet, basata solo su Android Framework + Kotlin.
- **Ha senso in Able? SÌ (Priorità Alta).**  
  Able ha già il tile NFC (`SYS-001`), il Catalogo Azioni Universale (`CUST-001`) e i Profili Batteria (`BAT-001`). Poter avvicinare il telefono a un tag NFC per attivare il profilo *Notte*, accendere l'*Hotspot*, salvare un *Punto GPS* o cambiare *DNS Privato* è una sinergia perfetta, 100% offline e leggerissima.
- **Blueprint Tecnico per AI:**
  - **Requisiti proposti:** `NFC-001` (Lettura/Scrittura/Formattazione tag NDEF), `NFC-002` (Associazione UID tag NFC a qualsiasi `AbleAction`).
  - **Moduli target:** `:core:capability` (`NfcTagManager`), `:core:database` (`NfcMacroEntity`, `NfcMacroDao`), `:feature:tools` (`NfcToolsScreen`).
  - **API Android:** `android.nfc.NfcAdapter`, `Ndef`, `NdefMessage`, `NdefRecord`, `NdefFormatable`, foreground dispatch + `TECH_DISCOVERED` intent filter opzionale.
  - **Capability gating:** Nascondi o mostra stato "Hardware NFC non presente" (es. Android TV) tramite `PackageManager.FEATURE_NFC`.

### 2.2 Barcode Scanner (Atharok) — Scanner e Generatore QR / Barcode
- **Package ID:** `com.atharok.barcodescanner`
- **Store:** https://f-droid.org/packages/com.atharok.barcodescanner/
- **Source Code:** https://gitlab.com/Atharok/BarcodeScanner
- **Licenza:** GPL-3.0-or-later (dipendenza `ZXing` sotto Apache-2.0)
- **Funzioni dell'app:**
  - Scansione fotocamera e da immagine in galleria di QR Code, Data Matrix, Aztec, PDF417, EAN-8/13, UPC-A/E, Code 128/39.
  - Riconoscimento intelligente del contenuto (URL, Wi-Fi, vCard, Geo, Email, SMS, testo) con azioni contestuali sicure.
  - Generazione di QR Code e codici a barre personalizzati con condivisione/salvataggio immagine.
  - Cronologia scansioni locale con ricerca e preferiti.
- **Ha senso in Able? SÌ (Priorità Alta).**  
  È uno degli strumenti più usati in un toolbox quotidiano, non richiede server né Google Play Services, e si collega direttamente a Hotspot QR (`HOT-001`) e GPS (`GPS-002` — esportazione posizione come QR `geo:`).
- **Blueprint Tecnico per AI:**
  - **Requisiti proposti:** `QR-001` (Scanner fotocamera/galleria offline), `QR-002` (Generatore QR/Barcode + cronologia locale).
  - **Moduli target:** `:feature:tools` (`BarcodeScannerScreen`, `BarcodeGeneratorScreen`), `:core:database` (`ScanHistoryEntity`, `ScanHistoryDao`).
  - **Librerie:** `androidx.camera:camera-camera2`, `camera-lifecycle`, `camera-view` + `com.google.zxing:core` (Apache 2.0, zero GMS).
  - **Permessi:** `CAMERA` richiesto solo all'apertura dello scanner (mai all'avvio).

### 2.3 Percorsi Tracciati con GPS (GPS Track Recorder & GPX)
- **Package ID:** *(Nuova funzione nativa Able — estensione di `GPS-001/002`)*
- **Riferimento architetturale:** Open-source GPX standard (XML GPX 1.1) + Android `FusedLocationProviderClient` / `LocationManager`.
- **Funzioni proposte:**
  - Avvio/Pausa/Stop esplicito della registrazione di un percorso GPS con notifica persistente (`ForegroundService` di tipo `location`).
  - Statistiche live: distanza percorsa (km), durata, velocità attuale/media, altitudine e dislivello positivo/negativo.
  - Inserimento di waypoint/punti di interesse lungo il tracciato (integrati con il catalogo `GPS-001/002`).
  - Visualizzazione traccia su mappa/canvas locale e lista percorsi salvati offline in Room.
  - Esportazione e importazione standard **GPX 1.1** tramite Android Storage Access Framework (SAF) e condivisione rapida.
- **Ha senso in Able? SÌ (Priorità Alta).**  
  Completa in modo naturale il modulo GPS già implementato in Able, mantenendo la filosofia local-first (nessun account, nessun tracking silenzioso, controllo esplicito su batteria e intervallo di campionamento).
- **Blueprint Tecnico per AI:**
  - **Requisiti proposti:** `GPS-004` (Registrazione percorso GPS esplicita con FGS e statistiche), `GPS-005` (Archivio percorsi offline ed export/import GPX via SAF).
  - **Moduli target:** `:core:model` (`GpsTrack`, `GpsTrackPoint`), `:core:database` (`GpsTrackEntity`, `GpsTrackPointEntity`, `GpsTrackDao`), `:core:capability` (`GpsTrackRecorderService`), `:feature:tools` (`GpsTracksScreen`).
  - **Permessi Android 13+/14+:** `ACCESS_FINE_LOCATION`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS` (tutti richiesti solo al tap su "Avvia registrazione").
  - **Vincoli batteria:** Intervallo campionamento configurabile (es. Alta precisione 2s / Bilanciata 5s / Risparmio 15s) per evitare consumo eccessivo.

### 2.4 NetLens + Android IP Scanner — Suite Diagnostica di Rete (Clean-Room)
- **NetLens:**
  - **Package ID:** `com.ventouxlabs.netlens`
  - **Store:** https://f-droid.org/packages/com.ventouxlabs.netlens/
  - **Source Code:** https://github.com/bearyjd/netlens-android
  - **Licenza:** **AGPL-3.0** *(NON copiare codice; usare solo come specifica funzionale)*
- **Android IP Scanner:**
  - **Package ID:** `com.victorb.androidnetworkscanner`
  - **Store:** https://apt.izzysoft.de/fdroid/index/apk/com.victorb.androidnetworkscanner
  - **Source Code:** https://github.com/marie-bnl/android-ip-scanner
  - **Licenza:** **MIT** (compatibile con GPLv3)
- **Funzioni combinate rilevanti:**
  - **Info Rete:** IP locale/pubblico, gateway, subnet, DNS attivo, SSID/BSSID, frequenza Wi-Fi (2.4/5/6 GHz), potenza segnale (dBm).
  - **Test Connettività:** Ping ICMP/TCP con latenza min/avg/max, DNS Lookup (`A`, `AAAA`, `MX`, `TXT`), Traceroute base.
  - **Scansione LAN (da Android IP Scanner + NetLens):** Scoperta dispositivi attivi nella sottorete locale con IP, hostname (reverse DNS / mDNS) e porte comuni aperte (TCP connect scan).
  - **Utilità:** **Wake-on-LAN (WoL)** con elenco dispositivi salvati (MAC address + porta) collegabile ai Quick Settings Tile / Widget di Able.
- **Ha senso in Able? SÌ (Priorità Alta).**  
  Accorpare le funzioni essenziali di NetLens e Android IP Scanner in un unico strumento **"Diagnostica di Rete"** in Able è una scelta eccellente: si integra con Hotspot (`HOT-001`) e Private DNS (`SYS-004`), usa solo socket Java/Kotlin standard (zero librerie native pesanti) e funziona anche su **Android TV**!
- **Blueprint Tecnico per AI:**
  - **Requisiti proposti:** `NET-001` (Info rete & Wi-Fi), `NET-002` (Ping & DNS Lookup), `NET-003` (Scanner LAN & mDNS), `NET-004` (Wake-on-LAN con preset e azione nel catalogo).
  - **Moduli target:** `:core:capability` (`NetworkDiagnosticsAdapter`, `LanScanner`, `WakeOnLanSender`), `:core:database` (`WolDeviceEntity`), `:feature:tools` (`NetworkToolsScreen`).
  - **Permessi:** `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` (e `ACCESS_FINE_LOCATION` solo se si richiede l'SSID Wi-Fi).

### 2.5 Nudge — Focus e Benessere Digitale Anti-Distrazione
- **Package ID:** `dev.astraedus.nudge`
- **Store:** https://f-droid.org/packages/dev.astraedus.nudge/
- **Source Code:** https://github.com/astraedus/nudge
- **Licenza:** GPL-3.0 (compatibile con Able)
- **Funzioni dell'app:**
  - **Delay-to-Open:** pausa configurabile (es. 5–15 secondi con respirazione o conto alla rovescia) prima di aprire app selezionate.
  - **Blocco sezioni in-app:** blocco di loop specifici (es. YouTube Shorts, Instagram Reels) senza bloccare l'intera app.
  - **Budget temporali e fasce orarie:** limiti giornalieri per app e blocchi programmati (es. orario lavorativo).
  - Zero permessi internet, 100% locale.
- **Ha senso in Able? SÌ (Priorità Media).**  
  Able ha già la gestione app, i profili orari (`Notte`, `Pausa app`), `UsageStats` e `AccessibilityService`. Integrare "Focus / Pausa Consapevole" riutilizza i permessi già documentati e offre un valore concreto enorme senza aggiungere dipendenze esterne.  
  *Nota Play Store:* Richiede trasparenza nella dichiarazione `AccessibilityService` (già tracciata in `R-022` / `R-023`).
- **Blueprint Tecnico per AI:**
  - **Requisiti proposti:** `FOC-001` (Pausa consapevole pre-apertura app), `FOC-002` (Budget giornaliero e fasce orarie per app).
  - **Moduli target:** `:core:database` (`FocusRuleEntity`), `:feature:tools` o `:feature:apps` (`FocusModeScreen`), `:app` (integrazione in `AbleAccessibilityService`).

### 2.6 Tapbar — Zone di Tocco Rapide su Schermo
- **Package ID:** `com.earendel.tapbar`
- **Store:** https://f-droid.org/packages/com.earendel.tapbar/
- **Source Code:** https://github.com/Earendel-lab/Tapbar
- **Licenza:** MIT (compatibile con GPLv3)
- **Funzioni dell'app:**
  - Creazione di zone di tocco invisibili posizionabili (es. barra di stato / orologio).
  - Supporto a tap singolo, doppio, triplo, pressione prolungata e swipe (es. controllo volume o luminosità).
  - Avvio app, azioni di sistema (blocco schermo, torcia, screenshot) e automazioni.
- **Ha senso in Able? SÌ (Priorità Media — Estensione di `LOCK-001`).**  
  Able prevede già il doppio tap per bloccare lo schermo (`LOCK-001`). Integrare zone di tocco configurabili collegate al Catalogo Azioni di Able rende il blocco schermo e le azioni rapide affidabili su qualsiasi launcher senza dover dipendere da hack sul launcher stesso.
- **Blueprint Tecnico per AI:**
  - **Requisiti proposti:** `GEST-001` (Zone di tocco personalizzabili su barra di stato/bordi associate a `AbleAction`).
  - **API Android:** `AccessibilityService` con finestra `TYPE_ACCESSIBILITY_OVERLAY` (più affidabile e sicura di `SYSTEM_ALERT_WINDOW` su barra di stato). Disattivato di default.

---

## 3. Schede Dettagliate: Funzioni OPZIONALI (Integrazione Parziale o v2)

### 3.1 OSS Card Wallet — Portafoglio Tessere Fedeltà (Solo Versione Leggera)
- **Package ID:** `com.akylas.cardwallet`
- **Store:** https://apt.izzysoft.de/fdroid/index/apk/com.akylas.cardwallet
- **Source Code:** https://github.com/ossappscollective/OSS-DocumentScanner (repository condiviso)
- **Licenza:** MIT (compatibile con GPLv3)
- **Funzioni dell'app:** Digitalizzazione tessere fedeltà/associative, scansione barcode, ritaglio automatico immagini (OpenCV), OCR (Tesseract), import `.pkpass`.
- **Ha senso in Able? PARZIALE.**  
  - **SÌ** a una versione leggera **"Tessere & Pass"** in puro Kotlin/Compose: memorizza codice a barre/QR della tessera (usando lo stesso motore ZXing del punto 2.2), nome negozio, colore e luminosità massima automatica alla visualizzazione + importazione base di `.pkpass` (che sono semplici archivi ZIP + `pass.json`).
  - **NO** a OpenCV + Tesseract OCR (gonfierebbero l'APK di 30–50 MB per una funzione marginale).

### 3.2 Smart Edge: Sidebar & Gestures — Barra Laterale Rapida
- **Package ID:** `com.imi.smartedge.sidebar.panel`
- **Store:** https://f-droid.org/packages/com.imi.smartedge.sidebar.panel/
- **Source Code:** https://github.com/Imtiaz-Official/Smart-Edge
- **Licenza:** MIT (compatibile con GPLv3)
- **Funzioni dell'app:** Pannello laterale a comparsa con swipe dal bordo, app rapide, strumenti, drag-to-split screen, temi Material You e blur.
- **Ha senso in Able? OPZIONALE (v2).**  
  Utile come superficie aggiuntiva del Catalogo Azioni di Able, ma può entrare in conflitto con la gesture "Indietro" di Android 13+ sui bordi laterali e richiede un overlay permanente. Meglio implementarla solo come modulo opt-in in v2 dopo aver consolidato Tile e Widget.

### 3.3 Shellwave — Client SSH & Automazione Remota
- **Package ID:** `io.github.lordofpolls.shellwave`
- **Store:** https://f-droid.org/packages/io.github.lordofpolls.shellwave/
- **Source Code:** https://github.com/LordOfPolls/Shellwave
- **Licenza:** GPL-3.0 (compatibile con Able)
- **Funzioni dell'app:** Client SSH/SFTP completo, Android Keystore + biometria, riconnessione resiliente, tmux, port forwarding, ProxyJump, esecuzione script rapidi da Tile/Widget, Wake-on-LAN.
- **Ha senso in Able? PARZIALE.**  
  Un emulatore terminale completo è un'app a sé stante. Ha invece molto senso estrarre due funzioni per Able:
  1. **Wake-on-LAN** (già accorpabile in *Diagnostica di Rete*).
  2. **Quick SSH Commands** (v2): inviare uno script/comando predefinito a un server domestico/NAS con un tap da Home/Tile/Widget usando chiavi salvate in Android Keystore.

### 3.4 NFC Archiver — Archiviazione Dati su Tag NFC
- **Package ID:** `com.nfcarchiver.nfc_archiver`
- **Store:** https://f-droid.org/packages/com.nfcarchiver.nfc_archiver/
- **Source Code:** https://github.com/mezinster/nfcarchiver
- **Licenza:** MIT (compatibile con GPLv3)
- **Funzioni dell'app:** Suddivisione di testi/file/foto compressi (GZIP) e cifrati (AES-256-GCM + PBKDF2) su più tag NFC (NTAG213/215/216) e ricostruzione in qualsiasi ordine; supporto Chameleon Ultra.
- **Ha senso in Able? OPZIONALE (Sotto-funzione di `NFC Tools`).**  
  Da sola è troppo di nicchia, ma la capacità di scrivere una **"Nota cifrata (AES-256) su tag NFC"** è un'ottima scheda avanzata dentro lo strumento NFC Tools (punto 2.1), senza includere la compressione foto multi-tag né il supporto hardware Chameleon Ultra.

### 3.5 DNSNet — Filtro DNS Locale via VpnService
- **Package ID:** `dev.clombardo.dnsnet`
- **Store:** https://f-droid.org/packages/dev.clombardo.dnsnet/
- **Source Code:** https://github.com/t895/DNSNet
- **Licenza:** GPL-3.0 (compatibile con Able)
- **Funzioni dell'app:** Blocco pubblicità/tracker/malware tramite `VpnService` locale, liste hosts, DNS personalizzati (DoH/DoH3), whitelist per singola app.
- **Ha senso in Able? VALUTARE PER V2.**  
  Able ha già il cambio rapido **Private DNS (DoT)** (`SYS-004`), che permette di usare AdGuard/NextDNS **senza occupare lo slot VPN di Android** e senza consumo di un servizio in background. DNSNet avrebbe senso in v2 solo come modalità "Filtro DNS Avanzato (senza Shizuku)" per utenti che vogliono liste hosts locali e whitelist per app, accettando il limite dell'unico slot VPN Android.

---

## 4. Schede Dettagliate: Funzioni SCONSIGLIATE (Fuori Scope / Rischi)

| App | Package ID | Source Code | Licenza | Perché NON includerla in Able |
| --- | --- | --- | --- | --- |
| **Seal** | `com.junkfood.seal` | https://github.com/JunkFood02/Seal | GPL-3.0 | **Rischio blocco Google Play:** violazione policy download YouTube/media. Inoltre richiede Python embedded (`yt-dlp`), `ffmpeg` e `aria2c`, aumentando l'APK di ~50–80 MB. |
| **CameraFileCopy (Cimbar)** | `org.cimbar.camerafilecopy` | https://github.com/sz3/cfc | MIT + MPL-2.0 | **Complessità NDK / Nicchia estrema:** richiede compilazione nativa C++ (`libcimbar` + OpenCV) per trasferimento ottico air-gapped. Enorme costo di build/peso APK per pochissimi utenti. |
| **Metrodroid (FareBot)** | `au.id.micolous.farebot` | https://github.com/metrodroid/metrodroid | GPL-3.0+ | **Manutenzione sproporzionata:** contiene decine di parser specifici per tessere trasporti mondiali, chiavi e loghi dedicati. In Able basta un lettore generico UID/NDEF (da TagMacro). |
| **Omnitext** | `app.omnitext` | https://github.com/hikashop-nicolas/omnitext | MIT | **Fuori dominio & stack:** suite office/editor multi-formato basata su PWA/WebView. Snatura il concetto di toolbox Android nativo Compose. |
| **Mesh+ (Meshtastic)** | `com.borodutch.meshplus` | https://github.com/backmeupplz/meshtastic-plus | MIT | **Hardware dedicato:** client di messaggistica per radio LoRa Meshtastic. Inutile per il 99% degli utenti senza hardware radio esterno. |
| **CableSnap** | `com.persoack.cablesnap` | https://github.com/alankyshum/cablesnap | AGPL-3.0+ | **Completamente fuori tema:** app fitness per esercizi ai cavi in palestra (React Native/Expo, AGPL-3.0). |

---

## 5. Prompt Pronti per Implementazione con AI (per Cluster)

Per integrare le nuove funzioni in Able in modo ordinato e coerente con `AGENTS.md` (aggiornando prima documentazione/requisiti, poi database/capability/UI), usa uno di questi prompt alla volta in una nuova sessione o passo successivo:

### Cluster A — NFC Tools & Automazioni (Ispirato a TagMacro + NFC Archiver)
```text
Voglio integrare in Able il modulo "NFC Tools & Automazioni" (ispirato a TagMacro, GPL-3.0).
Prima aggiorna docs/product/ABLE_PRODUCT_SPECIFICATION.md, use-cases.md, user-stories.md, traceability-matrix.md e source-register.md aggiungendo i requisiti NFC-001 (lettura/scrittura/formattazione tag NDEF: URL, Wi-Fi, testo, nota cifrata AES-256 opzionale) e NFC-002 (associazione UID di un tag NFC a qualsiasi AbleAction del Catalogo Azioni Universale).
Poi implementa in modo 100% nativo Kotlin + Jetpack Compose Material 3:
1. :core:capability -> NfcTagManager (foreground dispatch, lettura UID/tech/NDEF, scrittura NDEF Wi-Fi/URL/testo, format). Capability-gated con PackageManager.FEATURE_NFC.
2. :core:database -> NfcMacroEntity e NfcMacroDao per mappare tagUid -> actionId + label + enabled.
3. :feature:tools -> NfcToolsScreen con 3 tab: "Leggi", "Scrivi", "Automazioni Tag".
4. Includi le macro NFC nell'export/import .ablebackup (senza password Wi-Fi in chiaro se non esplicitamente confermato).
```

### Cluster B — Scanner/Generatore QR & Tessere Leggere (Ispirato a Atharok Barcode Scanner + OSS Card Wallet Light)
```text
Voglio integrare in Able il modulo "QR & Barcode Scanner + Tessere Fedeltà" (ispirato ad Atharok Barcode Scanner e alla parte leggera di OSS Card Wallet, senza OpenCV/OCR).
Prima aggiorna la documentazione sotto docs/ con i requisiti QR-001 (scanner offline CameraX + ZXing), QR-002 (generatore QR/Barcode + cronologia locale) e WALLET-001 (portafoglio tessere fedeltà offline con codice a barre, colore e boost luminosità alla visualizzazione).
Poi implementa in Kotlin + Compose Material 3:
1. Aggiungi CameraX e com.google.zxing:core in gradle/libs.versions.toml (zero Google Play Services).
2. :core:database -> ScanHistoryEntity e LoyaltyCardEntity con relativi DAO.
3. :feature:tools -> BarcodeScannerScreen (richiede permesso CAMERA solo in contesto), BarcodeGeneratorScreen e CardWalletScreen.
4. Integra un'azione "Condividi come QR" nei punti GPS salvati (GPS-002).
```

### Cluster C — Percorsi GPS & Export GPX (Estensione di GPS-001/002)
```text
Voglio estendere il modulo GPS di Able aggiungendo la registrazione di percorsi tracciati (requisiti GPS-004 e GPS-005).
Prima aggiorna i documenti sotto docs/ rispettando i principi di Able (nessun tracking silenzioso, avvio/arresto esplicito, foreground service type=location con notifica e pulsante Stop).
Poi implementa:
1. :core:model & :core:database -> GpsTrackEntity e GpsTrackPointEntity (lat, lon, alt, speed, accuracy, timestamp) + GpsTrackDao.
2. :core:capability -> GpsTrackRecorderService (ForegroundService con intervallo configurabile 2s/5s/15s, calcolo distanza Haversine e dislivello).
3. :feature:tools -> GpsTracksScreen (registrazione live con pausa/stop, inserimento waypoint, lista percorsi salvati, grafico profilo altimetrico e anteprima tracciato su Canvas, export/import GPX 1.1 via SAF).
```

### Cluster D — Suite Diagnostica di Rete & Wake-on-LAN (Clean-Room ispirato a NetLens + Android IP Scanner + Shellwave WoL)
```text
Voglio integrare in Able una "Suite Diagnostica di Rete" in puro Kotlin (implementazione clean-room ispirata a NetLens e Android IP Scanner, senza copiare codice AGPL).
Prima aggiorna docs/ con i requisiti NET-001 (Info Rete/Wi-Fi), NET-002 (Ping & DNS Lookup), NET-003 (Scanner LAN & mDNS), NET-004 (Wake-on-LAN con preset e azione nel Catalogo Azioni / Quick Settings Tile).
Poi implementa:
1. :core:capability -> NetworkDiagnosticsAdapter (IP/Gateway/DNS/Wi-Fi dBm, Ping, DNS Lookup), LanScanner (scansione concorrente su Coroutines), WakeOnLanSender (magic packet UDP porta 9).
2. :core:database -> WolDeviceEntity (nome, MAC, broadcast IP, porta).
3. :feature:tools -> NetworkToolsScreen con layout adattivo anche per Android TV (navigabile con D-pad).
```

### Cluster E — Focus Mode & Zone di Tocco Rapide (Ispirato a Nudge + Tapbar)
```text
Voglio integrare in Able due funzioni basate su AccessibilityService (strettamente opt-in e disattivate di default, con disclosure esplicita per policy Google Play R-022/R-023):
1. Focus Mode (FOC-001/002, ispirato a Nudge): pausa consapevole pre-apertura (5-15s) e limiti giornalieri per app selezionate, riusando UsageStats e la lista app esistente.
2. Zone di Tocco Rapide (GEST-001, ispirato a Tapbar): zone configurabili via TYPE_ACCESSIBILITY_OVERLAY associate a qualsiasi AbleAction (es. doppio tap barra di stato -> blocco schermo / torcia).
Aggiorna prima la documentazione sotto docs/ (incluso risk-register.md per Play Accessibility) e poi implementa il flusso completo con test e fallback trasparenti.
```
