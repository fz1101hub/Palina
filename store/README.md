# Pubblicazione negli store

Testi pronti per Google Play (`android/`) e App Store (`ios/`), nelle sei lingue
dell'app, nel formato di [fastlane](https://docs.fastlane.tools) (`supply` per
Google Play, `deliver` per l'App Store): si possono anche copiare a mano nella
console.

| | Google Play | App Store |
|---|---|---|
| Lingue | it-IT, en-US, fr-FR, es-ES, de-DE, pt-BR | it, en-US, fr-FR, es-ES, de-DE, pt-BR |
| Nome | `title.txt` (max 30) | `name.txt` (max 30), `subtitle.txt` (max 30) |
| Descrizione | `short_description.txt` (max 80), `full_description.txt` | `description.txt`, `promotional_text.txt` (max 170), `keywords.txt` (max 100) |
| Novità | `changelogs/30.txt` (telefono) e `changelogs/1000030.txt` (orologio) | `release_notes.txt` |

- **Pacchetto Android**: `app-release.aab` (telefono) e `orologio-release.aab`
  (Wear OS, stesso applicationId `it.palinaroma`) nella release
  [ultima](https://github.com/fz1101hub/Palina/releases/tag/ultima), firmati con
  la chiave personale: su Google Play diventa la chiave di caricamento (Play App
  Signing).
- **iPhone**: l'IPA della release non è firmato; per l'App Store serve un account
  Apple Developer e la firma in Xcode (o un workflow con i certificati come
  segreti).
- **Privacy**: <https://fz1101hub.github.io/Palina/privacy.html> (serve GitHub
  Pages attivo sul ramo `gh-pages`).

## Sicurezza dei dati (Google Play) e privacy (App Store)

Risposte coerenti con `web/src/jsMain/resources/privacy.html`:

- Nessun account, nessuna pubblicità, nessuna analisi; nessun dato venduto.
- **Posizione** (approssimativa e precisa): usata per le fermate vicine sul
  dispositivo; inviata a Transitous solo per calcolare un tragitto da «La mia
  posizione» o cercare un indirizzo vicino. Funzionalità dell'app, facoltativa,
  non conservata, non collegata all'identità, trasmessa cifrata (HTTPS).
  L'ultima resta sul dispositivo per i widget e l'orologio (6 ore).
- **Posizione in sottofondo** (solo iPhone, `UIBackgroundModes: location`): per
  la revisione dell'App Store, serve durante «Guidami» e «Avvisami», avviati
  dalla persona, a tenere aggiornato il viaggio e a chiedere se è ancora alla
  fermata; permesso «Mentre usi l'app», indicatore blu visibile, si ferma da
  sola alla fine del viaggio e si spegne nelle Impostazioni.
- **«Svegliami alla fermata»**. Play (Android 14 e dopo): per
  `USE_FULL_SCREEN_INTENT` va compilata la dichiarazione sulle notifiche a
  schermo intero: è una sveglia, accesa dalla persona, che suona prima della sua
  fermata. Se Play non la concede la sveglia suona lo stesso, con la notifica in
  alto. App Store: `UIBackgroundModes: audio` serve solo a far suonare questa
  sveglia durante un viaggio avviato dalla persona (prima di iOS 26; da iOS 26 è
  una sveglia di AlarmKit, con il suo permesso).
- **«Inquadra la palina»** (`CAMERA`, `NSCameraUsageDescription`): la fotocamera
  si chiede aprendo quella schermata, legge il numero sul dispositivo e non salva
  immagini. Su Android usa ML Kit (Google Play Services), che manda a Google dati
  tecnici: nella «Sicurezza dei dati» di Play vanno dichiarati *Informazioni e
  prestazioni dell'app → Diagnostica* e *ID dispositivo o altri ID* (raccolti,
  non condivisi, per il funzionamento), come indica la
  [pagina di ML Kit](https://developers.google.com/ml-kit/android-data-disclosure).
- **«Arrivo dal vivo»** (nascosto finché il ponte non è acceso, poi spento
  finché non lo si accende; il permesso del servizio di tipo `location` è comunque
  nel manifesto, quindi Play chiede la dichiarazione anche senza ponte): durante un viaggio
  guidato la posizione precisa va al ponte su Cloudflare, cifrata sul telefono con
  una chiave che sta solo nel link. Il ponte non può leggerla e la cancella 20
  minuti dopo la fine, o dopo un'ora senza notizie (al massimo dopo 6 ore). Per Play: posizione precisa,
  condivisa per azione dell'utente, cifrata in transito, facoltativa. Il servizio in primo
  piano di tipo `location` (`FOREGROUND_SERVICE_LOCATION`) serve solo a questo e
  va dichiarato nella console, con un breve video: parte da un tocco della
  persona, con la notifica visibile, e finisce all'arrivo.
- **Guida a voce**: la sintesi vocale del sistema; niente microfono. **«Fin dove
  arrivo»**, **avvisi ricevuti** e **posteggi dei taxi**: tutto sul dispositivo.
- **Buongiorno, ZTL, nasoni e bagni, pagella**: niente di raccolto; il tragitto
  del buongiorno si chiede a Transitous come gli altri tragitti salvati.
- **Attività nell'app** («Di solito a quest'ora»): solo sul dispositivo, non
  raccolta. Con la posizione è esclusa dal backup di Android (`solo_qui.xml`).
- **Calendario** (facoltativo, si accende nelle Impostazioni): letto sul
  dispositivo; a Transitous va solo l'indirizzo di un appuntamento, per il
  tragitto. Non conservato, non collegato all'identità, trasmesso cifrato. Per
  Play: «Eventi del calendario», raccolti facoltativamente per la funzionalità
  dell'app. App Store: *Dati non collegati a te* → Altri contenuti dell'utente.
- **«La tua settimana»**, **suggerimenti alla fermata**, **cambi stretti** e
  **pulsanti della Home**: tutto sul dispositivo, niente di raccolto.
- **«Portami a casa» dal polso**: il telefono chiede il tragitto a Transitous
  dall'ultima posizione a casa, come quando lo si cerca dall'app.
- **«Ho un volo»** e **«Auto più metro»**: a Transitous vanno i due punti del
  tragitto (come per gli altri); l'ora del volo resta sul dispositivo.
- **L'abbonamento**, il viaggio guidato in corso e «Dove ci vediamo»: solo sul
  dispositivo, non raccolti.
- **Microfono nella ricerca (Android)**: apre il riconoscimento vocale del telefono
  (`RECOGNIZE_SPEECH`); Palina non chiede `RECORD_AUDIO` e non riceve l'audio.
- **«Il tuo treno»**: il treno scelto resta sul dispositivo; il controllo prima
  della partenza chiede i tempi di quella stazione come aprendola. Le **mappe**,
  **Roma da vedere**, i **punti vendita** e **«Ti conviene l'abbonamento?»**
  sono dentro l'app: niente di nuovo da dichiarare.
- **«Il tuo mese»** e il biglietto timbrato: solo sul dispositivo, non raccolti
  (il mese è escluso dal backup di Android e si cancella spegnendolo).
- **Backup e sincronizzazione**: i dati dell'utente (preferite, tragitti,
  promemoria…) vanno solo dove sceglie lui (backup del telefono, file esportato,
  il *suo* Google Drive con `drive.file`, il *suo* iCloud): lo sviluppatore non
  li riceve, quindi per Play non sono «raccolti» né «condivisi». Nella verifica
  dell'API di Google, `drive.file` non è un ambito sensibile: basta la schermata
  di consenso con il link alla privacy.
- App Store, «Privacy nutrition label»: *Dati non collegati a te* → Posizione
  (funzionalità dell'app). Nessun tracciamento.

## Da fare a mano

- Schermate: lanciando a mano il flusso «App iOS» (Actions → App iOS → Run
  workflow, ramo `ios`) il ramo `schermate-store` riceve, con le cartelle di
  questa: `ios/<lingua>/iphone69-1…4.png` e `ipad13-1…4.png` (iPhone 6,9″ e
  iPad 13″, barra di stato pulita) e
  `android/<lingua>/images/phoneScreenshots/1…5.png` (Pixel 7, allargate a 1:2
  come chiede Play). Le stesse fermate e linee in tutte le lingue.
- Questionario sui contenuti (PEGI 3 / 4+), categoria *Viaggi e info locali* /
  *Navigazione*, contatto dello sviluppatore.
