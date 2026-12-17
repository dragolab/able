# Able 0.9.4-beta: audit UI/UX

**Perimetro:** app Android `com.dragolabs.able` 0.9.4-beta (versionCode 13, APK release già installato), emulatore `Medium_Phone_API_36.1` (1080×2400, 420 dpi, quindi 48 dp = 126 px), UI in italiano (locale per app `it-IT`), colori dinamici attivi (sfondo blu dell'emulatore).
**Schermate esaminate:** Tour (1–3/7), Home (in alto e dopo lo scorrimento), Batteria (Stato, Monitor, Salute, Diagnosi), App (elenco, filtri, dettaglio pacchetto, pannello Background), hub Strumenti, Torcia, Blocco schermo, Interruttori di sistema, DNS privato, Test velocità, Hotspot, Downdetector, Fontanelle, Fake GPS, Spazio di archiviazione, RAM, Shell, Livella, Crea scorciatoie, Impostazioni (con Aggiornamenti), Ricerca, finestra di aiuto "?" e barra di navigazione flottante. Tema chiaro e scuro; scala caratteri 1.3 su Home, Torcia, Strumenti e App.
**Evidenze:** 55 screenshot con relativi dump uiautomator (`*.xml`, stesso nome) in questa cartella. Dimensioni dei target e content description lette dai dump; contrasto campionato sui pixel; letto il codice sorgente di `core/designsystem` (theme/*, Cards, Dialogs, Help, Scaffolds, Motion) e di `FloatingNavigationBar.kt`, `AbleApp.kt`, `TorchScreen.kt`, `WhatsNewDialog.kt`.
**Limiti:** il dialogo "Novità" non è stato catturato. Compare solo dopo un aggiornamento e le preferenze di una build release non si possono modificare, quindi è stato valutato dal sorgente e dalle stringhe. TalkBack non è stato provato in modo interattivo: le osservazioni sull'accessibilità vengono dall'albero semantico. Shizuku non era attivo, quindi i flussi che lo richiedono sono stati visti solo nello stato "manca Shizuku". Lo speed test non è stato eseguito. Nessuna prova con utenti: le gravità sono giudizi esperti (metodo ui-review) e vanno confermate con test.

Scala di gravità (Nielsen 0–4): **Critico** = 4 (blocca un compito o nasconde informazioni essenziali), **Alto** = 3 (compito importante ostacolato, esiste un aggiramento), **Medio** = 2, **Basso** = 1 (estetica, attrito locale).

---

## Executive summary: i 10 problemi principali

| # | Problema | Gravità | Evidenza |
|---|---|---|---|
| 1 | **"Memoria" mostra valori incompatibili tra Home e strumento.** Home: "3,9 GB liberi su 6,2 GB (37%)" (poi "842 MB liberi su 6,2 GB"). Strumento: "7,0 GB usati su 8,0 GB, 88%, 0,99 GB liberi". Inoltre "Memoria" indica sia lo spazio di archiviazione sia la RAM ("Memoria RAM e processi"). | Critico | `05_home_scrolled2_light`, `40_home_dark`, `31_storage_light`, `32_ram_light` |
| 2 | **Gli errori finiscono sotto la barra flottante.** In Fontanelle l'errore "Il server ha inviato una risposta inattesa…" è disegnato sotto la barra di navigazione e fuori dall'area visibile del bottom sheet. Nessuna fontanella viene caricata e l'utente vede solo una mappa vuota. | Critico | `28_fountains_after30s_light` |
| 3 | **Testo tagliato senza ellissi** nel gruppo di pulsanti Modalità della Torcia: "Lampe" a scala 1.0, "Mors"/"Lam" a 1.3 (WCAG 1.4.4 Ridimensionamento testo). | Alto | `17_torch_light`, `51_torch_fs13` |
| 4 | **La barra di navigazione è solo icone**, e lo stesso glifo a griglia vale sia per "App" sia per "Tutti gli strumenti". Mancano etichette visibili; la sezione attiva non cambia su Impostazioni/Ricerca (resta evidenziata Home o Batteria). | Alto | `03_home_light`, `33_settings_light`, `38_search_results_light` |
| 5 | **Gli stati "Serve Shizuku" sono vicoli ciechi incoerenti.** Background offre solo "Riprova"; Shell offre "Apri Shizuku" e "Controlla di nuovo"; nel dettaglio app 4 righe ripetono la stessa frase e sembrano attive. In nessun punto c'è un "Come configurare Shizuku". | Alto | `14_apps_background_light`, `30_shell_light`, `13_app_detail_scrolled_light` |
| 6 | **Interruttori e radio che non fanno ciò che dicono.** Gli switch "Debug USB/wireless" aprono Opzioni sviluppatore; le radio del DNS privato aprono le impostazioni di Android; i profili batteria "in questa versione non modificano alcuna app". | Alto | `20_systemtoggles_light`, `24_privatedns_light`, `06_battery_light`, `36_help_dialog_light` |
| 7 | **Colonna di testo stretta a circa 20 caratteri** nelle righe di Blocco schermo (icona, testo, "?" e switch dentro una card annidata in un'altra card), con paragrafi di 8–9 righe. | Alto | `19_screenlock_scrolled_light`, `09_battery_diagnosis_light` |
| 8 | **Testi obsoleti o copiati dopo lo spostamento del DNS in "Rete".** La tile Interruttori dice ancora "…debug, DNS privato"; il banner di DNS privato parla di "NFC, debug e DNS"; la Ricerca restituisce "DNS privato" due volte (una con il vecchio percorso). | Medio-Alto | `15_tools_light`, `24_privatedns_light`, `38_search_results_light` |
| 9 | **L'elenco App parte a metà schermo.** Titolo grande, segmented button, ricerca e due righe di chip scrollabili (la seconda nasconde "Altri filtri") occupano circa il 48% dell'altezza prima del primo risultato. | Medio | `10_apps_list_light`, `11_apps_filters_scrolled_light` |
| 10 | **Gerarchia piatta e ripetitiva.** Il titolo della schermata viene ripetuto in una card "hero" (Torcia, DNS privato, dettaglio app). L'azione principale è un FAB tonale in basso a destra, ammassato con la barra e il pulsante Cerca. Alcuni CTA primari ("Avvia monitor") hanno un contenitore con contrasto 1,05:1 rispetto alla card. | Medio | `17_torch_light`, `12_app_detail_light`, `07_battery_monitor_light`, `21_speedtest_light` |

---

## Risultati per area

### 1. Navigazione e architettura dell'informazione

**Alto: navigazione principale solo icone, con icona ambigua**
- Dove: barra flottante (`FloatingNavigationBar.kt`, `FloatingNavigationBarDefaults`: "Icon-only items").
- Evidenza: `03_home_light`, `10_apps_list_light`. "App" usa la griglia `Apps` e anche la tile "Tutti gli strumenti" in Home (`03_home_light`) usa la stessa griglia, ma porta a Strumenti. Le icone Batteria e Strumenti sono riconoscibili, App no.
- Perché conta: Material 3 raccomanda di mostrare le etichette nella barra di navigazione con 3–5 destinazioni. Riconoscere è meglio che ricordare (Nielsen #6). Le icone senza testo aumentano gli errori per chi è nuovo o usa l'app di rado.
- Fix: aggiungere un'etichetta `labelSmall` sotto l'icona in `FloatingBarItem` (altezza da 56 a 64 dp; aggiornare `FloatingNavigationBarDefaults.Reserved`), oppure mostrarla almeno sulla voce selezionata (pill orizzontale icona + testo, stile `ShortNavigationBarItem` orizzontale). Cambiare l'icona della tile "Tutti gli strumenti" in `Icons.Rounded.Handyman`/`Construction`, uguale a quella della tab Strumenti. *Nota: la barra persistente è una richiesta del proprietario (23/11); la modifica riguarda solo le etichette.*

**Alto: la posizione corrente non viene comunicata su Impostazioni, Ricerca e strumenti aperti dalla Home**
- Evidenza: `33_settings_light` (Impostazioni con Home attiva), `38_search_results_light` (Ricerca con Batteria attiva), `51_torch_fs13` (Torcia aperta dalla Home con Home attiva; dagli Strumenti risulta attivo Strumenti).
- Perché conta: Nielsen #1 (visibilità dello stato). Lo stesso strumento "vive" in due sezioni diverse a seconda del percorso, e Indietro/riselezione della tab si comportano in modo diverso.
- Fix: per Impostazioni e Ricerca non evidenziare nessuna destinazione (`isSelected` = false) oppure nascondere la barra (decisione di prodotto). Per gli strumenti, documentare in `docs/ux` che lo strumento appartiene sempre a Strumenti, oppure accettare la doppia appartenenza in modo esplicito.

**Alto: Shizuku richiesto senza un percorso di configurazione**
- Evidenza: `14_apps_background_light` (solo "Riprova"), `30_shell_light` ("Apri Shizuku", "Controlla di nuovo"), `22_hotspot_light` ("Apri Shizuku", "Aggiorna"), `32_ram_light`, `13_app_detail_scrolled_light` (4 azioni con lo stesso sottotitolo "Richiede Shizuku…").
- Perché conta: chi non conosce Shizuku arriva a un vicolo cieco (ux-navigation "lasciare un vicolo cieco in sicurezza"; Nielsen #9 e #10). "Riprova" non cambia nulla finché l'utente non agisce fuori dall'app.
- Fix: un unico componente `ShizukuRequiredState` in `core/designsystem/component/States.kt` con titolo, una frase sul perché, primario "Configura Shizuku" (guida passo-passo o pagina Impostazioni → Accessi) e secondario "Controlla di nuovo". Nel dettaglio app sostituire le 4 righe ripetute con un banner unico sopra il gruppo Azioni e righe disabilitate visivamente (`enabled = false`, `onSurface.copy(alpha = .38f)`).

**Medio: la Ricerca non mette il focus sul campo e ha risultati duplicati**
- Evidenza: `37_search_empty_light` (aprendo Cerca la tastiera non compare; l'input digitato è andato perso), `38_search_results_light` ("DNS privato" due volte: Strumenti e "Strumenti › Interruttori di sistema").
- Fix: `FocusRequester` + `LaunchedEffect(Unit) { requestFocus() }` sul `SearchBar`. Rimuovere dall'indice di ricerca la voce DNS sotto Interruttori.

**Medio: termini diversi per la stessa cosa**
- Evidenza: "Blocca schermo" (tile Home) / "Blocco schermo" (Strumenti); "Test velocità" (UI) / "Speedtest" (Novità); "trigger" (Batteria) / "attivazioni" (tour pag. 3, `62_tour3`); "Fake GPS" (titolo) / "posizione fittizia" (aiuto); "Memoria RAM e processi" (tile) / "RAM" (titolo, `32_ram_light`).
- Perché conta: Nielsen #4 (coerenza e standard). Le etichette di navigazione devono coincidere con i titoli di destinazione (ux-navigation).
- Fix: glossario in `docs/ux/terminology.md`; un'unica stringa sorgente per titolo tile e titolo schermata.

**Basso: "Stato accessi" in Home dice "Gestiscili da Impostazioni" ma le righe non sono cliccabili** (`04_home_scrolled_light`). Rendere ogni riga un `ListItem` cliccabile che porta alla voce corrispondente di Impostazioni → Accessi.

### 2. Layout e gerarchia

**Alto: righe con colonna di testo troppo stretta (Blocco schermo, Diagnosi)**
- Evidenza: `19_screenlock_scrolled_light`: testo largo 418 px (circa 160 dp, circa 20 caratteri per riga), "Schermata Home senza widget" su 9 righe. `09_battery_diagnosis_light`: 466 px tra checkbox e "Apri".
- Perché conta: lunghezza di riga consigliata 40–80 caratteri (ui-type-color, RUI 45–75). Le righe corte spezzano la lettura e allungano la pagina.
- Fix: eliminare l'annidamento card dentro card (la card esterna `Outlined` + `ExpandableRow` interne). Spostare "?" e lo switch su una riga di intestazione e il testo a tutta larghezza sotto (pattern già documentato in `AbleCard`: "subtitle… full width below the header row"). Per Diagnosi mettere "Apri/Monitor" sotto il testo come `TextButton`, oppure rendere cliccabile tutta la riga.

**Medio: titolo duplicato nella card "hero"**
- Evidenza: `17_torch_light` ("Torcia" nell'app bar e "Torcia" nella card), `12_app_detail_light` (nome app in app bar + header card), `24_privatedns_light` (titolo + SectionHeader "DNS privato").
- Perché conta: spreca la prima schermata e abbassa la densità informativa (ui-layout: valore principale nella prima schermata).
- Fix: nella hero mostrare lo stato ("Spenta · Livello 3") e un controllo diretto (grande `FilledIconToggleButton` acceso/spento). Rimuovere il titolo ripetuto; nel dettaglio app usare il `MediumFlexibleTopAppBar` con icona e titolo e togliere il duplicato.

**Medio: header dell'elenco App troppo alto**
- Evidenza: `10_apps_list_light`: il primo elemento inizia a y=1201/2400. Due righe di chip, entrambe con "Tutte", senza etichetta di gruppo; "Altri filtri" è fuori schermo (`11_apps_filters_scrolled_light`). "260 pacchetti" (sottotitolo) e "260 di 260" ripetono lo stesso dato.
- Fix: una sola riga di `FilterChip` con chip-menu ("Stato: Tutte ▾", "Tipo: Tutte ▾", "Filtri") oppure un `ModalBottomSheet` per i filtri. Far comprimere la ricerca nella top app bar allo scorrimento (`SearchBar` in `TopAppBar` con `enterAlwaysScrollBehavior`). Mostrare il conteggio solo quando un filtro è attivo.

**Medio: griglia di tile con altezze irregolari e molto scorrimento**
- Evidenza: `03_home_light` ("Interruttori di sistema" va su 2 righe e la tile diventa più alta della vicina); `50_home_fs13` (a 1.3 la riga 1 ha tile di 304 e 375 px). Hub Strumenti: 20 tile da 435 px su 2 colonne, cioè circa 5 schermate (`15_tools_light`…`16_tools_scroll4_light`).
- Fix: `Modifier.height(IntrinsicSize.Max)` sulla `Row` della griglia + `fillMaxHeight()` sulle tile, oppure `LazyVerticalGrid` con altezza uniforme per riga. Per l'hub usare una lista compatta (`ListItem` 72 dp con icona, titolo e sottotitolo) o tile senza la descrizione a 2 righe, così una categoria sta in una schermata. In alternativa un campo filtro in cima.

**Medio: la mappa e i bottom sheet competono con la barra flottante**
- Evidenza: `27_fountains_loaded_light`, `28_fountains_after30s_light`, `29_fakegps_light`: lo sheet si apre a y≈1620; nella parte visibile restano titolo e 2 chip filtro, ciascuno su una riga intera. La barra copre il resto (il selettore "Modalità" di Fake GPS e l'errore di Fontanelle). La mappa resta visibile sotto la barra, sotto lo sheet.
- Fix: nei `BottomSheetScaffold` impostare `sheetPeekHeight = contenutoMinimo + LocalAbleBottomBarPadding.current` e applicare il padding *dentro* lo sheet, non sullo scaffold. Mettere i chip filtro in una `Row`/`FlowRow` sulla stessa riga. Mostrare l'errore come stato dello sheet ("Impossibile caricare le fontanelle · Riprova") sopra la piega.

**Basso: tre elementi flottanti nell'angolo in basso a destra** (FAB "Accendi"/"Avvia test", pulsante Cerca, fine della barra), `17_torch_light`, `21_speedtest_light`. Il FAB copre il testo ("La posizione del server appare q…"). Fix: azione primaria a tutta larghezza in fondo al contenuto o nella hero; in alternativa `floatingActionButtonPosition = FabPosition.Center` sopra la barra.

### 3. Tipografia e colore

**Medio: la palette del brand scompare con i colori dinamici**
- Evidenza: tutti gli screenshot usano il blu dello sfondo (dynamic color, `Theme.kt`), il mint Pulse resta solo nel logo. Nel tema chiaro i contenitori `secondaryContainer` sulle tile `surfaceContainerHigh` hanno contrasto **1,05:1** (`15_tools_light`), mentre in Home sono identici allo sfondo (**1,0:1**, `03_home_light`): la "forma espressiva" dell'icona non si vede.
- Perché conta: WCAG 1.4.11 non è violata (l'icona ha contrasto proprio), ma la forma decorativa non porta valore e il brand perde riconoscibilità.
- Fix: per le icone delle tile usare `primaryContainer`/`onPrimaryContainer` (oppure `tertiaryContainer` per categoria), oppure togliere il contenitore. Valutare il default `dynamicColor = false` (palette Pulse) lasciando l'opzione in Impostazioni (decisione di prodotto, ADR-004).

**Medio: colore di avviso usato per stati neutri**
- Evidenza: "⚠ Si avvia solo a mano" in giallo warning (`06_battery_light`) per una condizione normale; "⚠ Esperti" in giallo su molti pacchetti (`10_apps_list_light`).
- Perché conta: abusare dei colori di stato ne riduce il segnale (ui-type-color: ruoli di stato).
- Fix: `StatusPill` neutra (`surfaceContainerHighest` + icona `Info`) per "solo manuale"; warning solo dove c'è rischio reale.

**Medio: palette categoriale del grafico non distinguibile**
- Evidenza: `31_storage_light`: App, Video e "Sistema e altro" hanno tutti toni blu-grigio scuri simili; Documenti e Altri download sono pastello quasi uguali.
- Fix: palette categoriale con differenze di tonalità e luminosità (per esempio primary, tertiary, secondary, error-tone, più due neutri) e ordinare le voci per dimensione; nascondere o raggruppare le categorie a 0 B ("Altro: 0 B").

**Basso: numeri a spaziatura fissa con separatore staccato** (`45_level_dark`: "85 , 3°"). Usare `fontFeatureSettings = "tnum"` su Google Sans Flex invece di un font monospace.

**Basso: "Non registrato" in stile valore** (`07_battery_monitor_light`): uno stato vuoto in `titleLarge`/display va su 2 righe e domina la card. Usare "—" nel valore e il testo in `bodySmall` come supporto.

**Basso: tracciato del tachimetro idle quasi invisibile**: contrasto **1,4:1** sulla hero (`21_speedtest_light`), tacche senza etichette di scala. Usare `onPrimaryContainer.copy(alpha = .24f)` come minimo e aggiungere 0 / 50 / 100 / 500 Mbps (scala logaritmica).

### 4. Accessibilità (WCAG 2.2 AA)

**Critico: errore non percepibile (WCAG 1.3.2 / 4.1.3 Messaggi di stato)**
- Evidenza: `28_fountains_after30s_light`: l'errore è sotto la barra e non compare nel dump visibile; nessun annuncio live.
- Fix: card di errore dentro l'area peek dello sheet con `Modifier.semantics { liveRegion = LiveRegionMode.Polite }`, oppure uno `Snackbar` sopra la barra (gli scaffold lo sollevano già, vedi `LocalAbleBottomBarPadding`).

**Alto: testo troncato con il ridimensionamento (1.4.4)**
- Evidenza: `17_torch_light` "Lampe"; `51_torch_fs13` "Mors", "Lam". Causa: `TorchScreen.kt` riga 207 `Text(..., maxLines = 1)` senza overflow, in 4 pulsanti connessi a larghezza fissa.
- Fix: `FlowRow` di `ToggleButton` che va a capo, oppure 2×2, oppure `Text(autoSize = TextAutoSize.StepBased(minFontSize = 12.sp))`; come minimo `overflow = TextOverflow.Ellipsis` + `contentDescription` completa.
- Altri troncamenti: sottotitolo Strumenti "Utilità che usano solo ciò che questo dispositivo…" (`15_tools_light`, `maxLines = 1` in `AbleTopLevelScaffold`); descrizione Downdetector "se un serv…" (`15_tools_light`). Il sottotitolo va accorciato ("Utilità per questo dispositivo") o spostato nel contenuto.

**Medio: nomi accessibili sbagliati o mancanti (4.1.2)**
- Evidenza dai dump: pulsante refresh di Fontanelle senza `contentDescription` (`27_fountains_loaded_light.xml`, nodo `[902,442][1028,568]`); "Informazioni su **Informazioni su** Downdetector" e "Informazioni su Informazioni sul test velocità" (doppio prefisso, `25_downdetector_light.xml`, `21_speedtest_light.xml`); il "?" di "Connettività" ha nome "Modalità avanzata NFC" (`20_systemtoggles_light.xml`); 4 pulsanti con lo stesso nome "Informazioni su Perché Shizuku?" nel dettaglio app.
- Fix: `HelpButton(title = …)` costruisce già "Informazioni su %s": passare titoli senza il prefisso. Dare `contentDescription = "Aggiorna fontanelle"` all'`IconButton`. Usare titoli univoci ("Perché Shizuku per Arresta").

**Medio: i SectionHeader non sono intestazioni**
- `SectionHeader` (`Scaffolds.kt`) è un `Text` senza `semantics { heading() }`: con TalkBack non si naviga per titoli (1.3.1). Aggiungere `Modifier.semantics { heading() }`. Vale anche per i titoli di `AbleCard`.

**Medio: movimento non sempre ridotto (2.3.3, consigliato; ui-motion)**
- `ValueAnimator.areAnimatorsEnabled()` viene controllato solo per le transizioni del NavHost (`AbleApp.kt` 527/553). `LinearWavyProgressIndicator` (Home Memoria, Batteria, Tour), il container transform di `Motion.kt` e l'indicatore della barra si animano anche con "Rimuovi animazioni". Fix: un `LocalAbleReducedMotion` letto una volta nel tema; con motion ridotto usare `LinearProgressIndicator` piatto e `snap()` per gli spring.

**Basso: target al limite.** "?" in Batteria 125×126 px (≈47,6 dp, `06_battery_light.xml`): di fatto conforme (2.5.8 richiede ≥24 dp). Tutti gli altri target misurati sono ≥48 dp. Va bene.

**Positivo:** content description presenti su quasi tutte le icone; `stateDescription` su `ExpandableRow`; focus ring per tastiera/D-pad; i dialoghi "?" ora scorrono (`ScrollableDialogText`, `36_help_dialog_light`); tema scuro coerente (`40_home_dark`, `42_battery_dark`).

### 5. Motion

- **Medio:** gli indicatori ondulati (`LinearWavyProgressIndicator`) usati per **valori statici** (spazio usato, livello batteria) comunicano "operazione in corso" (`05_home_scrolled2_light`, `40_home_dark`). Material 3 Expressive riserva la variante wavy al progresso attivo. Fix: `LinearProgressIndicator` (piatto) per misure, wavy solo per download/scansioni.
- **Medio:** il loader di Fontanelle prende il posto di un pulsante nella colonna dei controlli della mappa (`26_fountains_light`, cerchio scuro in `[902,442]`) e poi diventa il refresh. Muoverlo nello sheet ("Cerco fontanelle…" + `LoadingIndicator` inline) e lasciare fisso il controllo refresh.
- **Basso:** il container transform card → schermata (`Motion.kt`) è ben costruito (testo non scalato, fallback fade). Va però testato con il back predittivo su liste lunghe (Strumenti), dove la tile di origine può essere fuori schermo.

### 6. Copy

- **Alto: log azioni in inglese nella UI italiana:** "Fake location stopped, 3 test providers removed", "(providers: gps, network, fused)" (`05_home_scrolled2_light`). Fix: salvare nel log un codice evento + parametri e localizzare al momento del rendering. Arrotondare le coordinate (privacy) e usare la data relativa ("oggi, 22:40").
- **Alto: promesse non mantenute o interazioni fuorvianti:** profili batteria "Solo indicativo… non modificano alcuna app" (`06_battery_light`) mentre la UI è quella di una funzione completa (editor, "Nuovo profilo", trigger). Switch che "Apre Opzioni sviluppatore" (`20_systemtoggles_light`). Radio DNS che aprono Android (`24_privatedns_light`). Fix: senza controllo diretto sostituire switch/radio con `ListItem` + chevron e trailing "Apri"; con Shizuku usare i controlli veri. Per i profili mettere un badge "Anteprima" sulla sezione e disabilitare "Nuovo profilo" oppure etichettarlo "Prova la configurazione" (decisione di prodotto; regola AGENTS.md "non dichiarare risparmi").
- **Medio: testi rimasti dopo lo spostamento del DNS:** tile "NFC, luminosità, debug, DNS privato" (`15_tools_light`), banner "Collega Shizuku per cambiare NFC, debug e DNS privato" copiato in DNS privato (`24_privatedns_light`). Fix: il banner di DNS privato deve parlare solo di DNS.
- **Medio: testi densi o tecnici.** Aiuto Profili (`36_help_dialog_light`): 4 paragrafi con "trigger", "più restrittiva (Osserva, poi Limita…)". Descrizione pacchetto con URL grezzo e note di terze parti in inglese/italiano misti (`12_app_detail_light`). Novità: "come NoMoreBackground", "ultimo strumento di Misure e posizione" (`strings_whatsnew.xml`). Fix: frasi sotto le 20 parole, formato "Cosa fa / Rischi / Come annullare" con sottotitoli in grassetto; URL come link "Pagina sul Play Store"; descrizioni UAD in un blocco "Nota della community" comprimibile.
- **Basso:** stato contraddittorio in Blocco schermo: switch disattivato ma testo "Attivo: doppio tocco sullo spazio vuoto… Ultimo doppio tocco: schermo spento" (`19_screenlock_scrolled_light`). Mostrare "Disponibile dopo il passo 1" quando il servizio è spento.
- **Basso:** "Cicli di carica 10 / API Android" (`08_battery_health_light`): l'etichetta della fonte sembra un valore. Usare "Fonte: API Android" in `bodySmall`.

### 7. Visualizzazione dati

- **Critico (fiducia): Memoria incoerente**, vedi il problema 1 del sommario. Home (`HomeCards.kt`) e `storage/StorageScreen.kt` calcolano totale e libero da sorgenti diverse (probabilmente `StatFs(/data)` contro `StorageStatsManager`). Fix: un solo repository `StorageSummary` condiviso, la stessa formula e la stessa unità (GB decimali), e l'etichetta "Spazio di archiviazione" ovunque. Il dato cambia anche fra due letture (3,9 GB → 842 MB liberi) senza un "aggiornato alle…".
- **Medio:** consumo "900 mA · 4,50 W (stima)" mostrato mentre lo stato è "Collegato, non in carica" (`07_battery_monitor_light`): manca il segno (in entrata o in uscita) e la fonte. Mostrare "+/−", "in carica/da batteria" e nascondere il valore se la sorgente non è affidabile (regola "riportare onestamente").
- **Medio:** l'elenco Background senza Shizuku mostra 259 righe "Sconosciuto" (`14_apps_background_light`): una lista piena di "non so" non aiuta. Mostrare la lista solo quando lo stato è leggibile, altrimenti solo l'empty state.
- **Basso:** l'elenco App mostra il pacchetto troncato al centro della riga (`…navbar.twobu…`): troncare all'inizio (`TextOverflow.StartEllipsis`) dove conta la parte finale, oppure lasciare 2 righe.

### 8. Ergonomia mobile

- **Alto:** su schermate con mappa o sheet la barra persistente sottrae circa 130 dp proprio dove vanno i controlli primari (vedi Layout). Pollice: le azioni primarie dei form (Downdetector "Apri pagina di stato", DNS "Apri impostazioni Android") finiscono sotto la barra e richiedono scorrimento (`24_privatedns_light`, `25_downdetector_light`).
- **Medio:** in Downdetector l'ordine dei controlli è inverso al compito. Il CTA "Apri downdetector.com" viene prima della scelta di Paese e Servizio (`25_downdetector_light`). Ordine consigliato: Servizio (campo) → Paese → "Apri pagina di stato" (primario), con il link alla home come secondario.
- **Basso:** il tour usa una barra di navigazione di sistema nera opaca (`60_tour1`), non edge-to-edge come il resto dell'app; c'è molto spazio vuoto sotto il testo. Applicare `enableEdgeToEdge` + `WindowInsets.navigationBars` e allineare il CTA in basso.

### 9. Coerenza e design system

- **Medio: troppi pattern per la sotto-navigazione:** `PrimaryTabRow` con icone (Batteria), `SingleChoiceSegmentedButtonRow` (App), `ConnectedButtonGroup` (Torcia, Feedback aptico), `FilterChip` (App, Fontanelle), radio in card (Tema, DNS). Regola da documentare: tab = viste parallele della stessa sezione; segmented/connected = selezione di modalità a 2–4 opzioni corte; chip = filtri.
- **Medio: forme espressive casuali:** l'header di ogni card usa una forma diversa (Cookie9, Clover, Pentagon, quadrato arrotondato, Flower: `03`/`04`/`05_home`). Senza un significato la varietà diventa rumore. Fix: mappare la forma alla categoria (Batteria = Cookie, Strumenti = Clover…) in un `AbleIconShapes` object.
- **Medio: card annidate** (card Outlined → `ExpandableRow` su `surfaceContainerLow`, card Hero → `MetricTile`; `19_screenlock`, `09_battery_diagnosis`, `07_battery_monitor`): doppio padding (16 + 16 dp) e colonne strette. Regola: un solo livello di contenitore; le sezioni interne si separano con divider o spaziatura `AbleSpacing.lg`.
- **Basso:** `AbleSpacing` è definito (4 dp), ma nel codice compaiono valori fuori scala (`2.dp` in `MetricTile`, `6.dp` in `ExpandableRow`, `10.dp` `SearchGap`). Portarli a `xs`/`sm`.
- **Basso:** nei token tipografici manca un ruolo "valore numerico" (display + tnum). Ogni schermata sceglie la propria dimensione (100% hero, 900 mA, 88%). Aggiungere `AbleTypography.metric` e usarlo in `MetricTile` e nelle hero.
- **Positivo:** design system centralizzato (`AbleCard`, `ActionTile`, `HelpButton`, `ExpandableRow`, scaffold con padding della barra), stati di stato sempre con icona e testo (mai solo colore), dialoghi scrollabili, haptics coerenti, tema scuro corretto.

---

## Quick win e interventi più grandi

### Quick win (≤ 1 giorno ciascuno, circa 4–5 giorni in totale)
1. Torcia: modalità senza troncamento (FlowRow/autoSize) e test a font 1.3/2.0. *(0,5 g)*
2. Correggere le stringhe obsolete DNS (tile Interruttori, banner DNS) e l'indice di ricerca duplicato. *(0,25 g)*
3. Correggere le content description: doppio "Informazioni su", "?" Connettività, refresh Fontanelle; `heading()` su `SectionHeader`. *(0,5 g)*
4. Errore Fontanelle visibile nell'area peek + live region; peek height che tiene conto della barra. *(0,5 g)*
5. Autofocus sul campo di Ricerca. *(0,1 g)*
6. Localizzare il log "Azioni recenti". *(0,5 g)*
7. Pill "Si avvia solo a mano" neutra; `LinearProgressIndicator` piatto per i valori statici. *(0,25 g)*
8. Icona di "Tutti gli strumenti" uguale alla tab Strumenti; uniformare "Blocco/Blocca schermo", "Test velocità/Speedtest", "RAM". *(0,25 g)*
9. Sottotitolo Strumenti più corto; descrizioni tile non troncate. *(0,1 g)*
10. Downdetector: riordinare Servizio → Paese → CTA. *(0,5 g)*
11. Griglie con `IntrinsicSize.Max` per righe di tile della stessa altezza. *(0,25 g)*

### Interventi più grandi (redesign)
1. **Fonte dati unica per lo spazio di archiviazione e la RAM** + terminologia "Spazio"/"RAM". *(1–2 g, include test su 2 dispositivi)*
2. **Etichette nella barra di navigazione e stato di "posizione" corretto** per Impostazioni, Ricerca e strumenti aperti dalla Home; regola su quando nascondere la barra (mappe). Richiede decisione di prodotto. *(2–3 g)*
3. **Pattern unico "Richiede Shizuku"** con guida di configurazione, applicato a Background, Shell, Hotspot, RAM, Interruttori e Dettaglio app. *(3–4 g + copy)*
4. **Controlli onesti**: switch e radio solo quando l'azione è diretta, altrimenti righe "Apri…"; stato "Anteprima" per i profili batteria. *(2–3 g)*
5. **Header dell'elenco App compatto** (filtri in sheet/menu, ricerca nella top bar). *(2–3 g)*
6. **Hub Strumenti più denso** (lista o tile compatte, eventuale filtro) e rimozione delle card annidate in Blocco schermo, Diagnosi e Monitor. *(3–5 g)*
7. **Hero "di controllo"** (Torcia, Speedtest, DNS): stato + controllo principale nella hero, senza titolo duplicato né FAB nell'angolo. *(2–3 g)*
8. **Motion ridotto** centralizzato (`LocalAbleReducedMotion`). *(1 g)*
9. **Linee guida del design system** (`docs/ux/design-system.md`): sotto-navigazione, forme per categoria, un solo livello di contenitore, ruolo tipografico "metric", palette categoriale per i grafici. *(1–2 g)*

**Stima complessiva:** quick win circa 4–5 giorni/persona; redesign circa 17–26 giorni/persona. Totale circa **4–6 settimane** per una persona, escluse le prove con utenti (consigliate 5 partecipanti su: trovare e attivare uno strumento, capire lo stato Shizuku, leggere lo spazio libero).

## Validazione
- Ripetere i dump uiautomator a scala caratteri 1.0, 1.3 e 2.0: nessun testo troncato senza ellissi e nessun nodo cliccabile senza nome.
- TalkBack: navigazione per titoli in Batteria/Strumenti; annuncio dell'errore in Fontanelle.
- Confrontare "spazio libero" in Home, nello strumento e in Impostazioni Android sullo stesso dispositivo (deve coincidere ±1%).
- Test rapido con 5 utenti sui 3 compiti sopra; registrare esitazioni sulla barra di navigazione senza etichette.
