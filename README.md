# Palina Roma (Android)

App personale per i mezzi pubblici di Roma, con l'aspetto di un tabellone delle paline elettroniche
(tema scuro e chiaro, cifre a punti, porpora e oro di Roma):

- **Home con i minuti**: in cima la fermata preferita a cui sei vicino, poi le altre preferite e le fermate vicine, già con i prossimi passaggi;
- **tempi d'attesa in tempo reale** alle fermate, con la direzione di ogni corsa e le linee che usi fissate in cima;
- **anche Cotral e Trenitalia**: fermate dei bus e stazioni dei treni Cotral e le stazioni Trenitalia del Lazio, con le partenze di Transitous (in tempo reale per bus Cotral e treni Trenitalia), i bus Cotral visti dal GPS (BusOne) alla fermata e sulla mappa della linea e, per Metromare e Roma–Viterbo, ritardi e soppressioni dal servizio orari di ASTRAL;
- **dettaglio dei treni**: toccando un treno (Trenitalia, Metromare, Roma Nord, Roma–Viterbo) si vedono tutte le sue fermate, solo quelle dove ferma davvero (un Regionale Veloce non mostra le stazioni che salta), con orari, ritardo e binario; per i treni Cotral il ritardo di ASTRAL portato alle stazioni successive;
- **stazioni di scambio unite**: Piramide/Porta San Paolo, Basilica San Paolo ed EUR Magliana (Metro B e Metromare) e Flaminio (Metro A e Roma Nord) sono un solo risultato, con gli orari della metro e dei treni insieme;
- **se Roma Mobilità non pubblica il tempo reale** (il suo flusso a volte resta vuoto anche se le paline mostrano i bus) l'app lo dice, invece di mostrare l'orario senza spiegazioni;
- **linee**: tracciato sulla mappa, fermate e mezzi in movimento;
- **tragitti da A a B** con bus, tram, metro e treni: cambi, tratti a piedi con le indicazioni, ritardi in tempo reale e mappa del percorso; i risultati dicono «parti tra», si ordinano per meno cambi o meno strada a piedi e si condividono;
- **tragitti salvati** («Lavoro → Casa», con la stella in «Come arrivo»): in Home con «esci tra», nel widget e tra le scorciatoie, con il ritorno a un tocco;
- **Avvisami** (la campanella accanto a una linea): l'app conta i minuti a piedi fino alla fermata e avvisa all'ora di uscire, o quando il mezzo è a 5 o a 2 minuti; se il prossimo non lo prendi in tempo propone il successivo. Sulla schermata di blocco c'è il conto alla rovescia con «Sto uscendo» e «Prendo il successivo»; a bordo si sceglie dove scendere e arriva «Scendi alla prossima»;
- **widget**: la preferita a cui sei vicino con le sole linee fissate, la fermata più vicina, «esci tra» per il tragitto salvato. I tempi si ridisegnano ogni minuto a schermo acceso senza rete; i dati si chiedono al massimo ogni quarto d'ora, toccando «aggiorna» e uscendo da Palina;
- **scorciatoie** tenendo premuta l'icona: fermata più vicina, i tragitti salvati, numero della palina;
- **avvisi di Roma Mobilità** sulla linea, sulla fermata e sul tragitto che riguardano: deviazioni, lavori e fermate spostate dei bus (dal feed degli avvisi); linee interrotte e stazioni chiuse di metro, ferrovie e tram, e gli scioperi annunciati (dalle notizie di «Oggi a Roma», che nel feed non ci sono);
- **notifiche con gli avvisi**, anche ad app chiusa, con gli interruttori nelle Impostazioni: le tue linee e fermate (fissate, tragitti salvati, promemoria, preferite), le linee che usi spesso (in almeno tre giorni in quattro settimane, ricordate solo sul telefono), tutta la metro e le ferrovie, gli scioperi il giorno prima, gli **avvisi per domani** (cortei, lavori e deviazioni già annunciati), tutti e due all'ora che scegli, e **solo in certi orari** (i giorni e due fasce, andata e ritorno). La **campanella** nella schermata di una linea la aggiunge o la toglie. Quando il servizio riprende la notifica «servizio interrotto» diventa «servizio ripreso»; le chiusure di adesso sono anche in cima alla Home e al tabellone degli orologi;
- **piano B**: se si ferma la metro di un tragitto salvato, nella notifica e in Home c'è già come andarci lo stesso («70 → 23 · 48 min, arrivi 14 min dopo»); toccandola il tragitto si apre senza quella linea, che torna da sola dopo tre ore;
- **tragitti senza rete**: se Transitous non risponde, «Come arrivo» li calcola sul telefono con l'orario programmato (bus, tram, metro, Metromare e Roma Nord; senza ritardi, deviazioni e treni di Trenitalia), e lo dice;
- **stato della metro**: Metro A, B, B1 e C, Metromare e Roma Nord in una schermata (dalla Home) e in un widget: regolari, interrotte, con stazioni chiuse, o chiuse fino a che ora, dalle notizie di Roma Mobilità e dall'orario;
- **l'ultimo mezzo per casa** (spento finché non lo accendi nelle Impostazioni): la sera una notifica dice entro quando uscire prima che restino solo i bus notturni, e cosa c'è dopo. Si calcola sul telefono, dall'ultima posizione;
- **biglietto**: «Ho timbrato» fa partire il conto alla rovescia (BIT, 24/48/72 ore, CIS) con l'avviso prima che scada; nel dettaglio di un tragitto si legge se basta un BIT;
- **viaggio guidato** («Guidami» su un tragitto): passo per passo, quando uscire, dove scendere e cosa prendere dopo, con le notifiche e i passi sullo schermo. I tempi si correggono con quelli veri; se una coincidenza si perde (o tocchi «L'ho perso») Palina cerca un altro percorso dalla fermata in cui sei. Su iPhone, per aggiornarsi anche a schermo spento, Palina usa la posizione finché il viaggio dura, come un navigatore (si spegne nelle Impostazioni);
- **«Svegliami alla fermata»** (nel viaggio e nelle Impostazioni): prima di ogni discesa suona e vibra finché non tocchi «Sono sveglio», anche col telefono in silenzioso; alla fermata prima, due fermate prima o 5 minuti prima. Su Android si apre sopra al blocco schermo; da iOS 26 è una sveglia di sistema (AlarmKit), prima suona Palina se il viaggio la tiene sveglia, altrimenti arrivano tre notifiche con lo stesso suono;
- **il viaggio sull'orologio** (Wear OS e Apple Watch): il passo di adesso col conto alla rovescia, i passi dopo, «Sto uscendo» e «L'ho perso», e il polso che vibra quando c'è da uscire, scendere o cambiare;
- **buongiorno** (acceso; si spegne nelle Impostazioni o dalla notifica): al mattino, nei giorni e all'ora che scegli, se il tuo tragitto è regolare, a che ora uscire (anche per arrivare entro un'ora), se piove, se c'è sciopero o un blocco del traffico. L'iPhone la prepara prima e la corregge quando può: se è vecchia lo dice;
- **pagella della linea**: ora per ora, nei feriali, di sabato e nei festivi, quante corse sono in orario e quante hanno posti a sedere, con un voto e il momento migliore. I conti li fa ogni ora `strumenti/affidabilita.py` dal tempo reale di Roma Mobilità (ultime 5 settimane);
- **a che ora, lo scegli tu**: ogni notifica che ha un momento preciso si regola nelle Impostazioni. L'ora di buongiorno, scioperi, avvisi per domani, domenica ecologica, abbonamento e promemoria; quanto prima per appuntamenti, volo, biglietto, ultimo mezzo per casa e «Svegliami alla fermata» (anche 10 o 15 minuti); «Avvisami» anche a 10 minuti. Android fa il controllo all'ora scelta; l'iPhone, che non sveglia le app a un'ora precisa, prepara la notifica prima e la rifà quando può;
- **ZTL e blocchi del traffico**: quali ZTL sono attive adesso e quando ripartono, sulla mappa coi confini ufficiali, se ci sei dentro, le domeniche ecologiche (con un avviso il giorno prima, all'ora che scegli, se lo accendi) e, in «Auto più metro», se l'arrivo è in una ZTL. Gli orari si leggono ogni volta dalla pagina di Roma Mobilità, perché nelle feste cambiano; se non si legge valgono quelli abituali, e l'app lo dice. Fa fede il pannello al varco;
- **guida a voce** (di partenza solo con le cuffie; si spegne nelle Impostazioni e nel viaggio): durante «Guidami» e «Avvisami» Palina dice quando uscire, cosa prendere, «Scendi alla prossima» e il cambio, abbassando la musica mentre parla;
- **«Inquadra la palina»**: la fotocamera legge il numero di cinque cifre (o il QR) e apre i tempi; se il numero è di una fermata lontana chiede prima. Le immagini restano sul telefono (ML Kit su Android, VisionKit sull'iPhone);
- **«Fin dove arrivo»**: la mappa delle zone che si raggiungono in 15, 30 e 45 minuti da te o da un punto qualsiasi, e le stazioni in ogni fascia, calcolate sul telefono con l'orario programmato (anche sul sito);
- **taxi**: i posteggi più vicini (OpenStreetMap, confrontati con l'elenco di Roma Capitale) e il numero unico 060609;
- **arrivo dal vivo** (spento finché non lo accendi): durante un viaggio guidato, un link con cui chi ti aspetta vede dove sei finché non arrivi. Passa dal ponte su Cloudflare, cifrato sul telefono: la chiave sta solo nel link. Serve il ponte acceso (vedi sotto): finché non c'è la funzione non si vede;
- **pulsanti rapidi**: «Portami a casa» e «Fermata più vicina» tra le impostazioni rapide di Android e nel Centro di Controllo (da iOS 18);
- **mappa della metro**: uno schema disegnato per Palina (`strumenti/mappa/`, non ricalcato da quello di ATAC) con le metro, Metromare, Roma Nord, FL1–FL8, tutti i tram e la Termini–Centocelle; si ingrandisce, si tocca una stazione per i tempi, e quello che adesso non passa è tratteggiato, con la targa rossa; funziona senza rete. Un pulsante apre quella ufficiale sul sito di ATAC;
- **il tuo treno**: da un treno, «Seguilo ogni giorno»; prima della partenza Palina controlla se è in ritardo, soppresso, cambia binario o non è in orario, e lo dice con una notifica (quanto prima e in quali giorni si sceglie). Sull'iPhone, dove iOS decide quando far lavorare l'app, la notifica diventa un invito a guardare se il controllo non è riuscito in tempo;
- **il tuo treno anche nel widget e al polso**: se è in orario, in ritardo o soppresso, con l'ora in cui Palina lo ha guardato;
- **pulsanti della Home** (Impostazioni → Aspetto e lingua): quali si vedono e in che ordine; gli altri stanno in «Altro»;
- **suggerimenti alla fermata** (si spengono nelle Impostazioni): **«Fai prima a piedi»**, quando l'attesa è lunga e a pochi minuti c'è una linea che va dalla stessa parte e arriva almeno cinque minuti prima (tempo reale per i bus, orario per la metro), e «il prossimo è più vuoto» quando questo è pieno e quello dopo è vicino (dove Roma Mobilità dice quanto è pieno);
- **cambi stretti**: nei tragitti, un segno sui cambi che un ritardo può far perdere, calcolato dai ritardi tipici delle due linee o dal tempo reale, e a che ora passa la corsa dopo. La metro non conta: ne passa subito un'altra;
- **la tua settimana**: scioperi, chiusure, lavori e deviazioni annunciati sulle tue linee, festivi e domeniche ecologiche, giorno per giorno; se l'accendi arriva da sola nel giorno e all'ora che scegli (di partenza la domenica alle 19);
- **«Portami a casa» dal polso** (Wear OS e Apple Watch): l'orologio chiede al telefono i primi viaggi da dove sei, ne tocchi uno e il telefono ti guida, con il polso che vibra a ogni passo;
- **prima o dopo?**: tra i risultati di un tragitto, quanto dura lo stesso viaggio partendo un po' prima o un po' dopo, con l'orario programmato;
- **quale uscita**: scendendo dalla metro, su quale strada uscire per andare dove vai (uscite di OpenStreetMap), quando fa differenza;
- **biglietti**: dove comprarli vicino a te (macchinette, biglietterie, tabaccai, edicole) e **«Ti conviene l'abbonamento?»**, il confronto tra biglietti, mensile e annuale con i viaggi che fai;
- **Roma da vedere**: 33 luoghi con due righe e la fermata più comoda;
- **«Portami a casa» a voce**: con Siri («Portami a casa con Palina») e, su Android, col microfono nella ricerca, che capisce anche «Quanto manca a Lavoro» e «Come arrivo al Colosseo» (Google Assistant non c'è più sui telefoni, e Gemini non apre le funzioni delle app); e tenendo premuta l'icona;
- **avvisi ricevuti**: le notifiche delle ultime due settimane, per rileggerle; solo sul dispositivo;
- **primo avvio** in tre passi (casa e lavoro, notifiche, posizione), **«Cosa c'è di nuovo»** dopo ogni aggiornamento, con «Provala», e **Impostazioni** divise per argomento, con la ricerca;
- **acqua e bagni**: nasoni, fontanelle, case dell'acqua e bagni pubblici più vicini a te o a una fermata, con distanza, accessibilità e se si paga; stanno dentro l'app, funziona senza rete (© OpenStreetMap contributors, ODbL);
- **mappa dal vivo** (dalla Home; si spegne nelle Impostazioni): tutti i bus e i tram col GPS che si muovono intorno a te, con il filtro per linea; i dati si leggono ogni 15 secondi e solo mentre la si guarda;
- **abbonamento Metrebus** (Impostazioni): tipo e ultimo giorno. Finché vale, niente biglietti nei tragitti; una notifica tre giorni prima e una l'ultimo giorno;
- **auto più metro**: dai tragitti, in macchina fino a uno dei 29 parcheggi di scambio e poi coi mezzi, confrontato con i soli mezzi. Il tempo in auto è di Transitous senza traffico, allungato nelle ore di punta; posti liberi e tariffe li dice ATAC. Posizioni dei parcheggi © OpenStreetMap;
- **«Ho un volo»**: quando uscire per Fiumicino o Ciampino, confrontando Leonardo Express, FL1 e bus, e una notifica mezz'ora prima di uscire;
- **«Dove ci vediamo»**: due punti di partenza e le fermate comode per tutti e due, calcolate sul telefono con l'orario programmato, con il messaggio da mandare;
- **modalità semplice** (Impostazioni): pochi pulsanti grandi al posto della Home («Portami a casa», i bus qui vicino, i posti salvati), il percorso con meno cambi e meno strada, e poi il viaggio guidato;
- **«Passa per…»**: una sosta lungo il tragitto (la farmacia, la scuola), con quanto ti fermi;
- **dal calendario** (se lo accendi): per gli appuntamenti con un indirizzo, a che ora uscire; il titolo e le note restano sul telefono;
- **se piove** i tragitti con meno strada a piedi vengono per primi (previsioni di [Open-Meteo](https://open-meteo.com/), CC BY 4.0, per il centro di Roma);
- **il tuo mese**: le linee più usate, i viaggi seguiti e i minuti di attesa, solo sul telefono; si può spegnere, e si cancella;
- **fermate saltate**: nel percorso di una linea deviata e nella schermata della fermata, con la più vicina dove salire;
- **quanto si ferma la metro**: nella schermata di metro, ferrovie e tram le interruzioni e le stazioni chiuse degli ultimi 30 giorni, una per una, e in quanto tempo di solito riprende (dalle notizie di Roma Mobilità);
- **«Di solito a quest'ora»**: la fermata che apri sempre a quell'ora (in almeno tre giorni dello stesso tipo nelle ultime quattro settimane) compare in cima alla Home; le aperture restano solo sul telefono;
- **quanto è pieno il bus** (dal GPS di Roma Mobilità) e **ritardo tipico** della linea a quell'ora, nel tabellone e nei tragitti;
- **condividi il tuo arrivo** mentre segui un bus: «Prendo il 64 delle 18:31…», poi «Sono sul 64: arrivo verso le…»;
- **tragitti senza gradini** (profilo per sedia a rotelle di Transitous), scelta che resta;
- **la notte**: avviso quando la metro chiude e poi i bus notturni;
- **«Evita una linea o una fermata» nei tragitti**: qualsiasi linea (Metro A, B, B1, C, una singola FL, Metromare, Roma–Viterbo, bus ATAC e Cotral) si esclude per 24 ore; Palina toglie i tragitti che la usano, cerca senza quel tipo di mezzo e «via» fermate di altre linee dello stesso tipo che fanno lo stesso pezzo di strada (il 40 o l'H invece del 64, il 70 o il 590 invece della Metro A). Anche una fermata o stazione chiusa: spariscono i tragitti che ci fanno salire, scendere o cambiare e si cerca scendendo o salendo alla fermata accanto. Se all'ora del viaggio gli avvisi di Roma Mobilità dicono sospesa una linea o saltata una fermata dei risultati, compare in cima con «Evitala»; nei giorni di sciopero ci sono anche le fasce garantite. Le scelte valgono anche per i tragitti salvati in Home, nei widget e nei promemoria («senza Metro A»). I regionali di Trenitalia diventano FL1…FL8 dalle stazioni che sono solo loro (controllate ogni settimana con le corse vere);
- **«Partenze dal capolinea»** dalla schermata della linea: l'orario programmato di tutte le partenze di oggi o domani, ora per ora; anche sugli orologi, toccando la riga di un bus, tram o metro;
- **arrivo stimato dal GPS**: se un bus è visto dal GPS ma la fonte non dà la previsione (corse di Roma Mobilità senza previsione, bus Cotral di BusOne), il tempo si stima dalla sua posizione lungo le fermate della linea («stimato dal GPS»);
- **ascensori, scale mobili e accessi chiusi** nelle stazioni della metro, dalla pagina di ATAC sull'accessibilità, in cima alla stazione;
- **«Di solito a quest'ora» anche nel widget** della fermata (se non ne hai scelta una) e sugli orologi, con quanto è pieno il bus e l'avviso della notte;
- **avviso delle nuove versioni** (APK installato a mano, AltStore: c'è anche la sorgente `altstore.json` nella release «ultima») e **segnalazione degli errori**: se Palina si chiude per un errore, alla riapertura propone di segnalarlo su GitHub o di condividerlo, senza mandare niente da sola;
- **backup e sincronizzazione senza server** (Impostazioni → Backup e sincronizzazione): una copia di sicurezza al giorno per 7 giorni, «Esporta in un file» e «Importa», il backup del telefono e, se lo colleghi, Google Drive (cartella «Palina», permesso `drive.file`), anche tra Android e iPhone. Si allineano preferite, nomi delle fermate, linee fissate, tragitti salvati, luoghi recenti, promemoria e «senza gradini»; il resto (aspetto, lingua, abitudini, posizione) resta sul dispositivo. Le modifiche si uniscono voce per voce: vince la più recente, una cancellazione vince sulle modifiche fatte prima.

## Installare l'app

Ogni modifica su `main` viene compilata da GitHub Actions (`.github/workflows/compila.yml`).
L'APK pronto si trova nella release **Ultima versione** del repository: aprila dal telefono,
scarica `app-release.apk` e installalo (Android chiede di consentire l'installazione da quella app).
Gli aggiornamenti si installano sopra la versione precedente solo se la firma è attiva (vedi sotto);
altrimenti va prima disinstallata quella vecchia.

L'APK contiene già l'orario di Roma Mobilità, preparato durante la compilazione: l'app funziona
dal primo avvio. Quando l'orario ha più di una settimana l'app lo riscarica da sola in Wi-Fi
(circa 50 MB); con i dati mobili si aggiorna a mano da *Impostazioni*. GitHub ricompila l'APK
ogni lunedì, così chi lo installa parte sempre da un orario recente. GitHub sospende le
compilazioni programmate dei repository fermi da 60 giorni: l'ultimo passo del flusso di lavoro
lo riattiva a ogni esecuzione; se si fermasse lo stesso, basta riabilitarlo dalla scheda *Actions*.

### Firma

`app/firma.p12` è la chiave che firma l'APK, cifrata con AES-256. La password è solo nel segreto
`FIRMA_PASSWORD` del repository (Settings → Secrets and variables → Actions), e nel flusso di
lavoro arriva solo al passo che compila. Senza il segreto
l'APK pubblicato è una versione di prova, firmata con una chiave temporanea diversa a ogni
compilazione: per installare un aggiornamento bisogna prima disinstallare la versione precedente
(si perdono i preferiti). Aggiungendo il segreto gli aggiornamenti si installano
sopra, ma solo a partire dalla prima versione firmata con la chiave.

L'esito di ogni compilazione (errori, avvisi, test, ultime righe del log) viene salvato nel ramo `esito`,
con l'impronta SHA-1 del certificato dell'APK.

### Google Drive

La sincronizzazione con Google Drive usa un progetto Google Cloud (uno solo per tutti: ognuno
salva nel proprio Drive) con l'API di Drive, la schermata di consenso «In produzione» con il solo
permesso `drive.file`, un client OAuth **Android** (pacchetto `it.palinaroma` e SHA-1 di
`firma.p12`, scritto nel ramo `esito`; per Google Play anche lo SHA-1 della firma di Play) e un
client **iOS** (bundle `it.palinaroma`), la cui parte prima di `.apps.googleusercontent.com` va in
`PALINA_GOOGLE_ID` in `ios/project.yml`. Le versioni di prova (senza il segreto `FIRMA_PASSWORD`)
mostrano «Non disponibile in questa versione». Le chiamate a Drive sono nel motore
(`GoogleDrive.kt`); le app danno solo il permesso (AuthorizationClient su Android, GoogleSignIn
sull'iPhone).

### Prova su telefoni simulati

Dopo la compilazione GitHub avvia due telefoni Android simulati (emulatori): Android 8, la
versione minima, e Android 17. Su ognuno `ProvaSchermate` (in `app/src/androidTest`) usa l'app
come una persona: schermata principale con l'orario incluso, fermate vicine (il telefono
simulato è in piazza Venezia), ricerca di una fermata con i tempi d'attesa e i preferiti, linea
sulla mappa con le vetture e il "sei qui", tragitto fino al Colosseo, *Orario e dati*. Esito,
registro dell'app e una schermata per ogni passaggio finiscono nel ramo `prova-emulatore`.
L'APK viene pubblicato nella release solo se la prova va bene (la compilazione settimanale del
lunedì salta la prova e pubblica direttamente). Lo script è `strumenti/prova-emulatore.sh`.

## Orologio Wear OS

Per gli orologi con **Wear OS 5 o successivo** c'è `orologio-release.apk`, nella stessa release.
Sull'orologio mostra le fermate preferite (dalla più vicina) e qualche fermata vicina con i
prossimi passaggi, in oro quelli in tempo reale; c'è anche un **riquadro** (scorrendo dal
quadrante) con la prima fermata e una **complicazione** per il quadrante con la linea e il conto
alla rovescia del prossimo passaggio. Le notifiche *Avvisami* del telefono arrivano già
sull'orologio da sole.

- **Una linea**: toccandola si vedono i prossimi passaggi e la si può **seguire**: il conto
  alla rovescia resta sul quadrante (da Wear OS 7 come *Live Update*, prima come attività in
  corso), segue il tempo reale se il mezzo ritarda e l'orologio vibra 2 minuti prima.
  Si smette da soli quando il mezzo è passato (o dopo due ore).
- **Un treno**: per Trenitalia, Metromare, Roma Nord e Roma–Viterbo ogni passaggio apre tutte le
  fermate di quel treno, con orari, ritardo e binario, come sul telefono (le calcola il telefono).
- **Widget di Wear OS 7**: sugli orologi che li hanno (piccolo 2×1 e grande 2×2) il widget prende
  il posto del riquadro; altrove resta il riquadro. È fatto con Jetpack Glance e Remote Compose,
  librerie ancora in prova (alpha).
- **APK leggero**: l'APK per l'orologio è ridotto da R8 (codice e risorse inutilizzati).

L'orologio non scarica i dati: li calcola il telefono (`ServizioOrologio`, con le stesse fonti
della Home) quando l'orologio li chiede, e glieli manda come dato condiviso di Wear OS. Per
questo serve Palina anche sul telefono, e le due app devono avere la stessa firma: vanno
installate insieme, dalla **stessa** compilazione.

Per installarla sull'orologio (non è sul Play Store):

1. sull'orologio: *Impostazioni → Sistema → Informazioni → Versioni*, tocca 7 volte *Numero
   build*; poi in *Opzioni sviluppatore* attiva *Debug ADB* e *Debug wireless*;
2. dal computer, nella stessa rete Wi-Fi: `adb pair IP:porta` con il codice mostrato
   dall'orologio, poi `adb connect IP:porta` e `adb install orologio-release.apk`.
   Senza computer si può fare con un'app per il telefono che installa APK sull'orologio
   via debug wireless.

Come per il telefono, nella versione di prova per aggiornare va prima disinstallata l'app vecchia.
Dopo la compilazione GitHub prova l'app anche su due orologi simulati, Wear OS 5 e Wear OS 7
(`ProvaOrologio`, in `orologio/src/androidTest`).

## iPhone e Apple Watch

Nella stessa release c'è `PalinaRoma-iOS.ipa`, con dentro anche l'app per Apple Watch. Non è
firmato: si installa dal computer con [AltStore](https://altstore.io) o
[Sideloadly](https://sideloadly.io) e un Apple ID (con un account gratuito va reinstallato ogni
7 giorni). In AltStore si può aggiungere la sorgente
`https://github.com/fz1101hub/Palina/releases/download/ultima/altstore.json`: avvisa delle
versioni nuove e le installa. Le schermate sono in SwiftUI, ma dati, calcoli e testi vengono dallo stesso motore
Kotlin dell'app Android (`motore/`): una modifica lì vale per tutte e due.

- **iPhone**: fermate vicine e preferite, ricerca di fermate e linee, tabellone con le linee fissate, mappa delle linee con le
  vetture, treni Cotral e Trenitalia, tragitti con Transitous, impostazioni. L'orario si aggiorna da
  solo in Wi-Fi: ogni settimana la compilazione pubblica nella release `orario.db` e `reti.db`
  compressi (circa 8 MB).
- **Avvisami e Segui**: scorrendo una riga del tabellone (o tenendola premuta) si apre «Avvisami»,
  come su Android; il conto alla rovescia («Esci ora», poi «Scendi alla prossima») va sulla
  schermata di blocco, nella Dynamic Island e nello Smart Stack dell'Apple Watch. I tempi si
  aggiornano mentre Palina è aperta; chiusa, il conto alla rovescia continua sull'ultimo tempo
  letto e gli avvisi restano programmati.
- **Widget, scorciatoie, tragitti salvati e avvisi di Roma Mobilità** come su Android. I widget
  (schermata Home e di blocco) li prepara l'app, minuto per minuto per un'ora, nel gruppo
  condiviso: si aggiornano quando apri Palina e, quando iOS lo permette, in sottofondo. Con un
  Apple ID gratuito il gruppo condiviso potrebbe non esserci: allora i widget dicono di aprire Palina.
- **Apple Watch**: tabellone delle fermate preferite e vicine calcolato dall'iPhone, dettaglio dei
  treni, complicazioni e widget nello Smart Stack con la prossima linea.

GitHub prova l'app sul simulatore di iPhone e di Apple Watch a ogni modifica (`.github/workflows/ios.yml`).

## Sul web

Palina c'è anche come sito, da aprire nel browser o da installare sul telefono come app (PWA):
**https://fz1101hub.github.io/Palina/**. È lo stesso motore Kotlin compilato per il browser
(`motore/src/jsMain`), con l'interfaccia scritta in Kotlin sul DOM (`web/`):

- Home con la preferita a cui sei vicino, «di solito a quest'ora», le altre preferite (con i nomi) e le fermate vicine;
- ricerca per nome o numero di palina, e delle linee;
- fermata con il tabellone, le linee fissate con la puntina, «ultima corsa» e le linee che ci passano;
- linea con la mappa (Leaflet e OpenStreetMap), le fermate, le vetture col GPS e la pagella;
- acqua e bagni vicini e le ZTL attive adesso, con la mappa;
- tragitti con partenza e arrivo, quando partire, senza gradini e il dettaglio con la mappa;
- impostazioni con la lingua, i promemoria (notifiche Web Push) e la [privacy](https://fz1101hub.github.io/Palina/privacy.html).

L'orario è lo stesso che scarica l'iPhone (circa 9 MB la prima volta), aperto con
[sql.js](https://sql.js.org): poi resta nel browser e Palina si apre anche senza rete. Preferite,
nomi e linee fissate restano nel browser. Il browser legge da solo le fonti che lo permettono
(Transitous, che comprende il tempo reale di Roma, BusOne e Bird); per le altre (tempo reale e
avvisi di Roma Mobilità, Cooltra, ASTRAL) e per i promemoria c'è il **ponte** (`ponte/worker.js`,
un Cloudflare Worker): legge solo quelle fonti, solo per il sito, e manda le notifiche dei
promemoria; tiene anche, cifrato, il link di «Arrivo dal vivo» delle app (`ponte/arrivo.js`). Si pubblica da solo (`.github/workflows/ponte.yml`) quando nel repository ci sono i
segreti `CLOUDFLARE_API_TOKEN` (modello «Edit Cloudflare Workers») e `CLOUDFLARE_ACCOUNT_ID`;
senza, il sito funziona come prima. Il sito si compila e si prova in Chromium a ogni modifica e si
pubblica da `main` (`.github/workflows/web.yml`); ogni martedì e venerdì si ripubblica con l'orario nuovo.
La prima volta va attivato GitHub Pages: Settings → Pages → Deploy from a branch → `gh-pages`.

I testi per Google Play e l'App Store, nelle sei lingue, sono in `store/`.

## Lingue

Palina parla italiano, inglese, francese, spagnolo, tedesco e portoghese: segue la lingua del
telefono (inglese se non è tra queste) e nelle impostazioni si può sceglierne un'altra. I testi
sono scritti in italiano nel codice, dentro `tx("...")` e `txn("...", "...", n)`, e le traduzioni
stanno in `motore/traduzioni.tsv`, una riga per testo: valgono per Android, Wear OS, iPhone e
Apple Watch. Dopo aver aggiunto o cambiato un testo:

```
python3 strumenti/traduzioni.py mancanti   # aggiunge al TSV le righe da tradurre
python3 strumenti/traduzioni.py genera     # cataloghi del motore e risorse di sistema
```

La compilazione si ferma se un testo non è tradotto in tutte le lingue. Restano in italiano i
dati delle fonti: nomi delle fermate, capolinea, avvisi.

## Come funziona

- **Orario statico** (`rome_static_gtfs.zip`): `CostruttoreOrario` legge linee, fermate, corse,
  percorso tipico di ogni linea per direzione e tracciati, e `ScrittoreDb` li salva in SQLite.
  Durante la compilazione lo stesso codice gira sul server (`GeneraOrarioIncluso`, poi
  `strumenti/crea_orario.py`) e il database finisce tra gli asset dell'APK; se il sito di Roma
  Mobilità non risponde si usa la copia del [Mobility Database](https://mobilitydatabase.org/feeds/gtfs/mdb-1294).
- **Tempo reale**: i feed GTFS-Realtime (corse e posizione dei mezzi) sono letti da
  `FeedTempoReale`, un piccolo decodificatore protobuf senza librerie esterne, solo mentre
  una fermata o una linea è aperta. `FeedInMemoria` li tiene per pochi secondi, chiede al
  server se sono cambiati prima di riscaricarli (ETag / Last-Modified) e li decodifica fuori
  dal thread dell'interfaccia. Alle fermate si aggiungono le partenze programmate di Transitous.
  Un flusso letto ma senza nessuna corsa, o prodotto più di 10 minuti prima, vale come
  «Roma Mobilità non pubblica» (`senzaTempoReale`).
- **Avvisi di servizio**: `FeedAvvisi` legge il feed GTFS-Realtime «service alerts» di Roma
  Mobilità (tenuto 5 minuti); `AvvisiServizio.kt` li collega a linee e fermate e sceglie la
  lingua del testo, se il feed ce l'ha.
- **Bus Cotral col GPS**: `BusOne` legge posizioni e tempi da
  [BusOne](https://proxy.busone.app/cotral/readme), con gli stessi codici dell'orario ufficiale
  Cotral (nell'app con il prefisso `C:`), dichiarando app e uso personale come chiedono le sue
  condizioni. La direzione dei bus si ricava dalle fermate della loro corsa (`conDirezione`).
- **Tragitti**: `Transitous` interroga [Transitous](https://transitous.org) (motore MOTIS),
  che include ATAC, Roma TPL, Cotral e Trenitalia con il tempo reale e calcola i tratti a piedi
  su OpenStreetMap. Le risposte JSON sono lette da `Json`, senza librerie esterne.
- **Posizione**: subito l'ultima nota, poi quella da Wi-Fi e rete dei servizi di localizzazione
  di Google e infine il GPS; sui telefoni senza servizi Google si usano rete e GPS di Android.
  Resta sul telefono, tranne quando si calcola un tragitto da o verso la propria posizione
  (le coordinate vanno a Transitous; per i tragitti salvati da «Qui», il volo, il buongiorno e
  gli appuntamenti succede da solo, anche ad app chiusa), nella ricerca di indirizzi (solo la
  zona, arrotondata a circa un chilometro) e con «Arrivo dal vivo», che la manda cifrata. L'ultima posizione, le fermate aperte, le linee usate e i dati dei widget stanno in un file
  a parte, escluso dal backup di Android.
- **Mappe**: OpenStreetMap tramite osmdroid, senza chiavi da registrare.
- **Strumenti**: Kotlin 2.4, plugin Android 9.5 (che compila anche il Kotlin), Gradle 9.9,
  Compose (BOM 2026.09), OkHttp 5; l'app gira da Android 8 (API 26) ed è compilata per
  Android 17 (API 37).

## Struttura

```
app/src/main/java/it/palinaroma/
  dati/   TempoRealeFeed, TempoReale, CostruttoreOrario, Schema, Database, Archivio, Testo,
          Posizione, Transitous, Json
  ui/     Home, FermataSchermo, LineaSchermo, OrarioSchermo, Tragitto, DettaglioTragitto,
          MiaPosizione, Vetture, Tema
app/src/test/   test del decodificatore, dell'orario, dei testi e del client Transitous;
                GeneraOrarioIncluso prepara l'orario da includere nell'APK
app/src/androidTest/   ProvaSchermate: prova dell'app intera sull'emulatore
app/src/main/java/it/palinaroma/PerOrologio.kt   i tabelloni per l'orologio (ServizioOrologio)
motore/         il motore condiviso (Kotlin Multiplatform) per Android, iPhone, Apple Watch e web:
                dati, fonti, orario, tempo reale, tragitti, testi delle impostazioni e
                cosa mostrano le schermate; in ponte/ cosa si scambiano telefono e
                orologio (TabelloneOrologio, in JSON), "Segui" e il contenuto di
                widget e complicazioni
web/            Palina sul web (PWA): Home, ricerca e fermata in Kotlin sul DOM, con
                pagina, stile, service worker e icone in src/jsMain/resources
ios/            le app per iPhone e Apple Watch (SwiftUI) sopra il motore:
  Palina/            l'app per iPhone (Home, fermate, linee, treni, tragitti, impostazioni,
                     "Segui"); l'orario si aggiorna da solo dalla release "ultima"
  PalinaWidget/      la Live Activity di "Segui" (schermata di blocco, Dynamic Island)
  PalinaWatch/       l'app per Apple Watch (tabellone calcolato dall'iPhone)
  PalinaWatchWidget/ complicazioni e Smart Stack dell'Apple Watch
  Condiviso/         i pezzi comuni tra app ed estensioni
orologio/       l'app Wear OS: Principale (fermate, linea, treno), Riquadro (tile e
                complicazione), Widget (widget di Wear OS 7), Segui (linea seguita e
                Live Update), ArchivioOrologio (dati ricevuti e richieste al telefono)
strumenti/      crea_orario.py: dalle istruzioni SQL al database incluso nell'APK;
                orari_iphone.py: lo stesso orario compresso per l'aggiornamento dell'iPhone;
                prova-emulatore.sh: avvia l'emulatore e prova l'app
```

## Fonti e licenza

Dati open data di Roma Servizi per la Mobilità (licenza CC BY 3.0 IT), inclusi nell'APK
con attribuzione. Tragitti calcolati da
[Transitous](https://transitous.org/sources/) (uso non commerciale, con attribuzione).
Mappe, nasoni, bagni, taxi, punti vendita e uscite della metro © OpenStreetMap contributors (ODbL); confini delle ZTL di Roma Servizi per
la Mobilità (CC BY 3.0 IT). I confini, i nasoni e i bagni si rifanno prima di una versione nuova col
workflow «Dati fissi» (`strumenti/dati_fissi.py`), che li mette sul ramo `dati-fissi`. App personale, non affiliata ad ATAC, a Roma Servizi per la
Mobilità né a Transitous.

Codice rilasciato con licenza MIT (vedi `LICENSE`).
