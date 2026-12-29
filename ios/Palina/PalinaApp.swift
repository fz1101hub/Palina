import BackgroundTasks
import GoogleSignIn
import SwiftUI
import UIKit
import Motore

@main
struct PalinaApp: App {
    @StateObject private var archivio = Archivio()
    @StateObject private var posizione = Posizione()
    @StateObject private var preferiti = Preferiti()
    @StateObject private var tragitti = Tragitti()
    @StateObject private var seguito = Seguito.condiviso
    @ObservedObject private var sveglia = Sveglia.condivisa
    @StateObject private var salvati = Salvati()
    @StateObject private var promemorie = Promemorie.condivisi
    @UIApplicationDelegateAdaptor(DelegatoApp.self) private var delegato
    @Environment(\.scenePhase) private var fase
    @AppStorage("aspetto") private var aspetto = "AUTOMATICO"
    /** La lingua scelta in Palina ("" come il telefono): cambiandola si ridisegna tutto. */
    @AppStorage("lingua") private var lingua = ""

    init() {
        // si guarda prima che qualcuno scriva: e' la prima volta che si apre Palina?
        _ = AllApertura.primaVolta
        // i pulsanti del Centro di Controllo
        Task { @MainActor in Comandi.apri = { Richieste.condivise.apri = $0 } }
        // la lingua dei testi del motore: quella del telefono o quella scelta in Palina
        LinguaApp.imposta()
        // la rete del motore; il contatto e' l'indirizzo del progetto, mai una email
        let versione = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0"
        MotoreSchermateKt.preparaMotore(agenteUtente: "PalinaRoma-iOS/\(versione)")
        // senza gradini e linee evitate: anche per la Home, i widget e i promemoria (in sottofondo)
        let memoria = UserDefaults.standard
        MotoreTragittiKt.impostaOpzioniTragitti(
            senzaGradini: memoria.bool(forKey: "tragitti_senza_gradini"),
            evitate: memoria.string(forKey: "tragitti_linee_evitate")
        )
        OpzioniTragitti.shared.conPioggia = memoria.object(forKey: "tragitti_pioggia") as? Bool ?? true
        // i suggerimenti alla fermata: anche per l'orologio
        Task { @MainActor in _ = ScelteHome.condivise }
        // prove: piove (o no) sempre
        if let piove = Prova.piove { Meteo.shared.prova(piove: KotlinBoolean(bool: piove)) }
        // prove: Transitous non risponde
        if Prova.senzaRete { Transitous.shared.prova(spento: true) }
    }

    var body: some Scene {
        WindowGroup {
            Principale()
                .environmentObject(archivio)
                .environmentObject(posizione)
                .environmentObject(preferiti)
                .environmentObject(tragitti)
                .environmentObject(seguito)
                .environmentObject(salvati)
                .environmentObject(promemorie)
                .tint(Tavolozza.accento)
                .onAppear {
                    // se Palina si chiude per un errore, alla riapertura si propone di segnalarlo
                    Segnalazioni.condivise.prepara()
                    // backup e sincronizzazione: la prima volta i dati di oggi diventano voci
                    Sincronia.condivisa.avvia()
                    if let giorni = Prova.ztl { Ztl.shared.prova(tra: KotlinInt(int: Int32(giorni)), adessoMs: Int64(Date().timeIntervalSince1970 * 1000)) }
                    if Prova.pagella { Pagella.shared.prova(si: true) }
                    if Prova.sveglia { Sveglia.condivisa.prova() }
                    if Prova.backup { Sincronia.condivisa.provaEsportaReinstallaImporta() }
                    // l'Apple Watch chiede il tabellone all'iPhone
                    PonteWatch.condiviso.avvia(archivio: archivio, preferiti: preferiti, posizione: posizione)
                    posizione.avvia()
                }
                .task(id: archivio.versione) {
                    guard let orario = archivio.orario else { return }
                    let primo = tragitti.motore == nil
                    tragitti.prepara(orario: orario)
                    seguito.prepara(orario: orario)
                    Servizi.condivisi.prepara(orario: orario)
                    if primo, let fermata = Prova.tragittoVerso { tragitti.versoFermata(fermata) }
                    // dopo: "Come arrivare" toglie la sosta di prima
                    if primo, Prova.sosta {
                        tragitti.impostaSosta(Luogo(nome: "Piazza Navona", dettaglio: "Roma", lat: 41.8992, lon: 12.4731, tipo: .luogo), minuti: 10)
                    }
                    // prove: -provaSalvato YES salva il tragitto da piazza Venezia a Termini
                    if primo, Prova.salvato, let t = tragitti.stato, let da = t.da, let a = t.a { salvati.salva(da: da, a: a, nome: "") }
                    // i widget e le scorciatoie dell'icona
                    DatiWidgetIphone.condiviso.prepara(orario: orario, preferiti: preferiti, posizione: posizione, salvati: salvati)
                    DatiWidgetIphone.condiviso.chiedi(forza: false)
                    Scorciatoie.aggiorna(salvati: salvati.elenco)
                    // promemoria ricorrenti (si riprogrammano a ogni apertura) e avvisi di servizio
                    promemorie.prepara(orario: orario, preferiti: preferiti, salvati: salvati)
                    await promemorie.programma()
                    await Servizi.condivisi.programma()
                    await AvvisiLinee.controlla(orario: orario, preferiti: preferiti, salvati: salvati, promemorie: promemorie)
                    await Servizi.condivisi.leggiCalendario()
                    await Mattina.condivisa.programma(orario: orario)
                    await MieiTreni.condivisi.programma(orario: orario)
                    await Settimana.condivisa.programma(orario: orario)
                }
                .onChange(of: preferiti.fermate) { DatiWidgetIphone.condiviso.chiedi(forza: true) }
                .onChange(of: preferiti.fissate) { DatiWidgetIphone.condiviso.chiedi(forza: true) }
                .onChange(of: fase) { _, nuova in
                    // l'ultimo mezzo per casa e gli appuntamenti da dove sei adesso
                    if nuova != .inactive, archivio.orario != nil {
                        if let qui = posizione.recente { PosizioneRicordata.salva(qui.lat, qui.lon, qui.rilevata) }
                        if nuova == .background {
                            Servizi.condivisi.aggiornaUscendo()
                        } else {
                            // la prima posizione nuova rifa' i conti: quella di prima puo' essere di stamattina
                            Servizi.condivisi.tornata()
                            posizione.rinnova()
                            Task {
                                await Servizi.condivisi.aggiornaStatoMetroSeVecchio()
                                await Servizi.condivisi.aggiorna()
                                await Mattina.condivisa.programma(orario: archivio.orario)
                                await MieiTreni.condivisi.programma(orario: archivio.orario)
                                await Settimana.condivisa.programma(orario: archivio.orario)
                            }
                        }
                    }
                    if nuova == .background {
                        DatiWidgetIphone.condiviso.chiedi(forza: false)
                        PalinaApp.programmaWidget()
                    }
                    // tornando nell'app i promemoria si riprogrammano (al massimo ogni 6 ore): ne
                    // sono programmati solo i prossimi, e senza riaprirla finirebbero
                    if nuova == .active, archivio.orario != nil,
                       Date().timeIntervalSince(promemorie.programmatoAlle) > 6 * 3600 {
                        Task { await promemorie.programma() }
                    }
                    // iOS tiene viva l'app per giorni: l'orario nuovo si cerca anche tornando qui (al massimo una volta al giorno)
                    if nuova == .active, archivio.orario != nil { Task { await archivio.controlla(automatico: true) } }
                    // la metro si e' fermata mentre l'app era chiusa?
                    if nuova == .active, let orario = archivio.orario {
                        Task { await AvvisiLinee.subito(orario: orario, preferiti: preferiti, salvati: salvati, promemorie: promemorie) }
                    }
                }
                .task { await seguito.ciclo() }
                // "E' uscita Palina 0.30": al massimo un controllo al giorno
                .task(id: fase) { if fase == .active { await NuovaVersione.condivisa.controlla() } }
                // Google Drive (se collegato): all'apertura, al ritorno in Palina e ogni minuto
                // (si controlla solo l'elenco dei file: si scarica e si scrive solo cio' che cambia)
                .task(id: fase) {
                    guard fase == .active else { return }
                    while !Task.isCancelled {
                        await Sincronia.condivisa.sincronizzaGoogle()
                        try? await Task.sleep(nanoseconds: 60_000_000_000)
                    }
                }
                .alert(tx("Segui"), isPresented: Binding(get: { seguito.messaggio != nil }, set: { if !$0 { seguito.messaggio = nil } })) {
                    Button("OK", role: .cancel) { seguito.messaggio = nil }
                } message: {
                    Text(seguito.messaggio ?? "")
                }
                .preferredColorScheme(aspetto == "CHIARO" ? .light : aspetto == "SCURO" ? .dark : nil)
                .id(lingua)
                .onChange(of: lingua) {
                    LinguaApp.imposta()
                    tragitti.aggiorna()
                    Scorciatoie.aggiorna(salvati: salvati.elenco)
                    DatiWidgetIphone.condiviso.chiedi(forza: true)
                    // le notifiche gia' programmate hanno i testi nella lingua di prima
                    Promemorie.registraCategoria()
                    Task {
                        await promemorie.programma()
                        await Servizi.condivisi.aggiorna()
                        await Servizi.condivisi.aggiornaStatoMetro()
                        await Mattina.condivisa.programma(orario: archivio.orario, forza: true)
                        await MieiTreni.condivisi.programma(orario: archivio.orario, daCapo: true)
                        await Settimana.condivisa.programma(orario: archivio.orario, forza: true)
                    }
                }
                // "Svegliami alla fermata": sopra a tutto (anche a una scheda aperta) finche' non si tocca "Sono sveglio"
                .onChange(of: sveglia.suona != nil, initial: true) { _, suona in FinestraSveglia.condivisa.mostra(suona) }
        }
        // i widget si aggiornano anche con Palina chiusa, quando iOS lo permette
        .backgroundTask(.appRefresh(PalinaApp.idWidget)) {
            // il prossimo subito: se iOS ferma questo prima della fine, il giro dopo c'e' comunque
            PalinaApp.programmaWidget()
            // iOS da' circa 30 secondi, poi chiude l'app (e la sveglia meno spesso): le richieste del motore non
            // si fermano a meta', quindi a 25 si finisce comunque. Prima le cose piu' importanti
            await PalinaApp.entro(secondi: 25) {
                await Seguito.chiudiSeFinito()
                guard !Task.isCancelled else { return }
                await DatiWidgetIphone.condiviso.calcolaInSfondo()
                guard !Task.isCancelled else { return }
                await DatiWidgetIphone.condiviso.avvisiInSfondo()
                guard !Task.isCancelled else { return }
                await MieiTreni.condivisi.inSottofondo()
                guard !Task.isCancelled else { return }
                await Mattina.condivisa.inSottofondo()
                guard !Task.isCancelled else { return }
                await Settimana.condivisa.inSottofondo()
                guard !Task.isCancelled else { return }
                await Sincronia.condivisa.sincronizzaGoogle()
            }
        }
    }

    /** Torna quando [lavoro] ha finito, o dopo [secondi]: quello che resta si annulla. */
    nonisolated private static func entro(secondi: Double, _ lavoro: @escaping @Sendable () async -> Void) async {
        let tutto = Task { await lavoro() }
        let fine = UnaVolta()
        await withTaskCancellationHandler {
            await withCheckedContinuation { (continua: CheckedContinuation<Void, Never>) in
                Task {
                    await tutto.value
                    if await fine.prima() { continua.resume() }
                }
                Task {
                    try? await Task.sleep(nanoseconds: UInt64(secondi * 1_000_000_000))
                    guard await fine.prima() else { return }
                    tutto.cancel()
                    continua.resume()
                }
            }
        } onCancel: {
            tutto.cancel()
        }
    }

    nonisolated static let idWidget = "it.palinaroma.widget"

    /** Il prossimo aggiornamento dei widget in sottofondo, tra un quarto d'ora o quando iOS decide. */
    nonisolated static func programmaWidget() {
        let richiesta = BGAppRefreshTaskRequest(identifier: idWidget)
        richiesta.earliestBeginDate = Date(timeIntervalSinceNow: 15 * 60)
        try? BGTaskScheduler.shared.submit(richiesta)
    }
}

/** Vero solo la prima volta che lo si chiede. */
private actor UnaVolta {
    private var usata = false
    func prima() -> Bool {
        defer { usata = true }
        return !usata
    }
}

/** Le scorciatoie dell'icona arrivano qui (all'avvio o con l'app gia' aperta). */
final class DelegatoApp: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, willFinishLaunchingWithOptions opzioni: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        // le notifiche toccate ad app chiusa arrivano subito al delegato (prima della fine dell'avvio)
        DelegatoNotifiche.prepara()
        return true
    }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions opzioni: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        // l'Apple Watch puo' far partire l'iPhone in sottofondo, senza finestra: la sessione va attivata qui
        Task { @MainActor in PonteWatch.condiviso.attiva() }
        return true
    }

    func application(
        _ application: UIApplication,
        configurationForConnecting sessione: UISceneSession,
        options: UIScene.ConnectionOptions
    ) -> UISceneConfiguration {
        if let azione = options.shortcutItem {
            Task { @MainActor in Richieste.condivise.apri = azione.type }
        }
        let configurazione = UISceneConfiguration(name: nil, sessionRole: sessione.role)
        configurazione.delegateClass = DelegatoScena.self
        return configurazione
    }
}

final class DelegatoScena: NSObject, UIWindowSceneDelegate {
    func windowScene(_ windowScene: UIWindowScene, performActionFor shortcutItem: UIApplicationShortcutItem, completionHandler: @escaping (Bool) -> Void) {
        Task { @MainActor in Richieste.condivise.apri = shortcutItem.type }
        completionHandler(true)
    }
}

/**
 * Cosa aprire: da una scorciatoia ("vicina", "palina", "tragitto:<id>"), da
 * un widget o dalla Live Activity (palina://...).
 */
@MainActor
final class Richieste: ObservableObject {
    static let condivise = Richieste()
    @Published var apri: String?

    func da(_ url: URL) {
        guard url.scheme == "palina", let host = url.host else { return }
        let resto = url.pathComponents.filter { $0 != "/" }.joined(separator: "/")
        let cosa = resto.isEmpty ? host : host + ":" + resto
        // "avvisami:" fa partire un avviso: da un link (anche di un'altra app) si apre solo la
        // fermata, come su Android; l'avviso parte dalle notifiche dei promemoria di Palina
        if let parti = PromemoriaKt.leggiRichiestaAvvisami(testo: cosa), let fermata = parti.first {
            apri = "fermata:" + fermata
            return
        }
        // "pianob:" toglie delle linee dai tragitti: anche quello solo dalle notifiche di Palina
        if cosa.hasPrefix(PianoBKt.PIANO_B) {
            apri = "tragitto"
            return
        }
        apri = cosa
    }
}

/** Dove si puo' andare dalla Home: fermate, linee, treni, tragitti e impostazioni. */
enum Destinazione: Hashable {
    case fermata(String)
    case linea(RichiestaLinea)
    /** L'orario delle partenze di una linea dal capolinea (id della linea e direzione). */
    case partenze(String, Int)
    /** Un treno con tutte le sue fermate (la richiesta in JSON, dal motore). */
    case corsa(String)
    case tragitti
    /** La scelta della partenza ("da") o dell'arrivo ("a"), con un testo gia' scritto. */
    case luogo(campo: String, testo: String)
    /** Un tragitto dell'elenco (-1 = tutto a piedi). */
    case dettaglioTragitto(Int)
    case impostazioni
    /** Una sezione delle impostazioni, e la voce da mostrare ("": dall'inizio). */
    case sezione(String, String)
    /** Gli avvisi ricevuti, la fotocamera sulla palina, fin dove si arriva. */
    case storico
    case inquadra
    case raggio
    /** Le novita' dopo la build indicata (0: tutte), e i tre passi del primo avvio. */
    case novita(Int32)
    case primoAvvio
    /** Backup e sincronizzazione (dalle impostazioni). */
    case backup
    /** Dove scendi (da "Avvisami"). */
    case scendi
    /** Il numero della palina (dalla scorciatoia). */
    case cercaPalina
    /** Lo stato della metro e "Il tuo mese". */
    case stato
    case mese
    /** Il viaggio guidato con tutti i passi, e il percorso facile della modalita' semplice. */
    case viaggio
    case percorsoSemplice
    /** La mappa dal vivo, "Dove ci vediamo", il volo, auto piu' metro. */
    case mappa
    case incontro
    case volo
    case auto
    /** Nasoni e bagni (da te, o da una fermata), le ZTL. */
    case acqua(PostoAcqua?)
    case taxi
    case biglietti
    case ztl
    /** La mappa della metro, "Roma da vedere", "Ti conviene l'abbonamento?". */
    case rete
    case vedere
    case conviene
    /** Prova: la Live Activity della schermata di blocco, misurata (vedi ProvaBlocco.swift). */
    case provaBlocco
    /** "La tua settimana", e quali pulsanti stanno in Home. */
    case settimana
    case pulsantiHome
}

/** Una linea da aprire: la direzione e, se si arriva da una fermata, la corsa da evidenziare. */
struct RichiestaLinea: Hashable {
    let lineaId: String
    var direzione: Int = -1
    var corsa: String? = nil
    var fermata: String? = nil
}

/** Le schermate aperte sopra la Home (per aprirne una da codice, come nelle prove). */
@MainActor
final class Navigazione: ObservableObject {
    @Published var percorso: [Destinazione] = AllApertura.primaVolta ? [.primoAvvio] : Prova.daAprire
}

/** La navigazione: la Home e, sopra, fermate, linee e treni aperti. */
struct Principale: View {
    @StateObject private var navigazione = Navigazione()
    @ObservedObject private var richieste = Richieste.condivise
    @EnvironmentObject private var seguito: Seguito
    @EnvironmentObject private var salvati: Salvati
    @EnvironmentObject private var tragitti: Tragitti
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var posizione: Posizione
    @ObservedObject private var servizi = Servizi.condivisi

    var body: some View {
        NavigationStack(path: $navigazione.percorso) {
            // la modalita' semplice: pochi pulsanti grandi al posto della Home
            Group { if servizi.semplice { HomeSempliceVista() } else { HomeVista() } }
                .navigationDestination(for: Destinazione.self) { destinazione in
                    switch destinazione {
                    case .fermata(let id): FermataVista(fermataId: id)
                    case .linea(let richiesta): LineaVista(richiesta: richiesta)
                    case .partenze(let linea, let direzione): PartenzeVista(lineaId: linea, direzione: Int32(direzione))
                    case .corsa(let treno): CorsaVista(treno: treno)
                    case .tragitti: TragittiVista()
                    case .luogo(let campo, let testo): SceltaLuogoVista(campo: campo, testo: testo)
                    case .dettaglioTragitto(let indice): DettaglioTragittoVista(indice: indice)
                    case .impostazioni: ImpostazioniVista()
                    case .sezione(let quale, let voce): SezioneImpostazioniVista(sezione: quale, ancora: voce)
                    case .storico: StoricoVista()
                    case .inquadra: InquadraVista()
                    case .raggio: FinDoveVista()
                    case .novita(let vista): NovitaVista(vista: vista)
                    case .primoAvvio: PrimoAvvioVista()
                    case .backup: BackupVista()
                    case .scendi: ScendiVista()
                    case .cercaPalina: CercaPalinaVista()
                    case .stato: StatoMetroVista()
                    case .mese: MeseVista()
                    case .viaggio: ViaggioVista()
                    case .percorsoSemplice: PercorsoSempliceVista()
                    case .mappa: MappaDalVivoVista()
                    case .incontro: IncontroVista()
                    case .volo: VoloVista()
                    case .auto: AutoMetroVista()
                    case .acqua(let da): AcquaVista(da: da)
                    case .taxi: AcquaVista(da: nil, inizio: "taxi")
                    case .biglietti: AcquaVista(da: nil, inizio: "biglietti")
                    case .ztl: ZtlVista()
                    case .rete: MappaReteVista()
                    case .vedere: DaVedereVista()
                    case .conviene: ConvieneVista()
                    case .provaBlocco: ProvaBloccoVista()
                    case .settimana: SettimanaVista()
                    case .pulsantiHome: PulsantiHomeVista()
                    }
                }
        }
        .environmentObject(navigazione)
        .onOpenURL { url in
            // il ritorno dall'accesso a Google
            if url.scheme?.hasPrefix("com.googleusercontent.apps") == true {
                _ = GIDSignIn.sharedInstance.handle(url)
            } else if AzioneSegui.da(url) != nil {
                seguito.apri(url)
            } else {
                richieste.da(url)
            }
        }
        .onChange(of: seguito.apriScendi) { _, apri in
            if apri {
                seguito.apriScendi = false
                navigazione.percorso = [.scendi]
            }
        }
        // la richiesta si prende e si toglie subito; il lavoro va avanti in un suo Task (con
        // .task(id: richieste.apri) togliendola si cancellava da solo alla prima attesa)
        .onAppear { prendiRichiesta() }
        .onChange(of: richieste.apri) { prendiRichiesta() }
        // usciti dal primo avvio, in qualunque modo: da qui la posizione si chiede come sempre
        .onChange(of: navigazione.percorso) { _, percorso in
            guard AllApertura.primaVolta, !percorso.contains(.primoAvvio) else { return }
            AllApertura.primaVolta = false
            posizione.avvia()
        }
        .task { await novita() }
    }

    /** Dopo un aggiornamento, una volta sola: cosa c'e' di nuovo. */
    private func novita() async {
        guard !AllApertura.inProva, !AllApertura.primaVolta else { return }
        guard AllApertura.cosa() == .novita else {
            if AllApertura.cosa() == .niente { AllApertura.segnaViste() }
            return
        }
        // da una notifica o da un widget si va dove si e' chiesto; la prossima apertura le mostra
        try? await Task.sleep(nanoseconds: 700_000_000)
        guard !Task.isCancelled, navigazione.percorso.isEmpty, richieste.apri == nil else { return }
        navigazione.percorso = [.novita(AllApertura.viste)]
    }

    private func prendiRichiesta() {
        guard let cosa = richieste.apri else { return }
        richieste.apri = nil
        Task { await esegui(cosa) }
    }

    private static let schermate: [String: Destinazione] = [
        "ztl": .ztl, "acqua": .acqua(nil), "acqua:taxi": .taxi, "acqua:biglietti": .biglietti, "rete": .rete, "vedere": .vedere, "conviene": .conviene, "settimana": .settimana, "mappa": .mappa, "incontro": .incontro, "mese": .mese,
        "storico": .storico, "inquadra": .inquadra, "raggio": .raggio, "novita": .novita(0), "backup": .backup,
    ]

    /** Aspetta (al massimo 15 secondi) che [pronto] sia vero: ad app appena aperta orario e motori arrivano dopo. */
    private func aspetta(_ pronto: () -> Bool) async {
        for _ in 0..<30 where !pronto() { try? await Task.sleep(nanoseconds: 500_000_000) }
    }

    /** Apre quello che chiede una scorciatoia o un widget. */
    private func esegui(_ cosa: String) async {
        if cosa == "home" {
            navigazione.percorso = []
        } else if cosa == "palina" {
            navigazione.percorso = [.cercaPalina]
        } else if cosa == "tragitto" {
            navigazione.percorso = [.tragitti]
        } else if cosa == "stato" {
            navigazione.percorso = [.stato]
        } else if let schermata = Self.schermate[cosa] {
            // dalla notifica del blocco del traffico, da una novita', da un pulsante rapido
            navigazione.percorso = [schermata]
        } else if cosa == "volo" {
            SceltaVolo.condivisa.apri()
            navigazione.percorso = [.volo]
        } else if cosa == "impostazioni" || cosa.hasPrefix("impostazioni:") {
            // "impostazioni", "impostazioni:viaggio", "impostazioni:viaggio:voce"
            let parti = cosa.split(separator: ":").map(String.init)
            navigazione.percorso = parti.count < 2 ? [.impostazioni] : [.impostazioni, .sezione(parti[1], parti.count > 2 ? parti[2] : "")]
        } else if cosa == "casa" {
            // "Portami a casa": il percorso piu' facile da qui, poi "Comincia"
            if let casa = servizi.ultimoMezzo.casa {
                SceltaSemplice.condivisa.meta = casa
                SceltaSemplice.condivisa.volta += 1
                navigazione.percorso = [.percorsoSemplice]
            } else {
                navigazione.percorso = [.sezione("notifiche", "ultimo-mezzo"), .luogo(campo: "casa", testo: "")]
            }
        } else if cosa == "viaggio" {
            // dalla notifica o dalla Live Activity del viaggio guidato
            navigazione.percorso = [.viaggio]
        } else if let v = UltimoMezzoKt.leggiVai(testo: cosa) {
            // dall'ultimo mezzo per casa o da un appuntamento: il tragitto fin li'
            await aspetta { tragitti.motore != nil }
            tragitti.vai(v)
            navigazione.percorso = [.tragitti]
        } else if let piano = PianoBKt.leggiPianoB(testo: cosa) {
            // dalla notifica della metro ferma: il tragitto salvato, gia' senza quella linea
            await aspetta { tragitti.motore != nil }
            if let t = salvati.elenco.first(where: { $0.id == piano.tragittoId }) { tragitti.pianoB(t, evitate: piano.evitate) }
            navigazione.percorso = [.tragitti]
        } else if cosa.hasPrefix("tragitto:") {
            let id = String(cosa.dropFirst("tragitto:".count))
            // ad app chiusa il motore dei tragitti si prepara dopo l'orario: la scelta va fatta dopo
            await aspetta { tragitti.motore != nil }
            if let t = salvati.elenco.first(where: { $0.id == id }) { tragitti.scegliSalvato(t) }
            navigazione.percorso = [.tragitti]
        } else if cosa.hasPrefix("fermata:") {
            navigazione.percorso = [.fermata(String(cosa.dropFirst("fermata:".count)))]
        } else if cosa.hasPrefix("linea:") {
            navigazione.percorso = [.linea(RichiestaLinea(lineaId: String(cosa.dropFirst("linea:".count))))]
        } else if let parti = PromemoriaKt.leggiRichiestaAvvisami(testo: cosa), parti.count == 4 {
            // dal promemoria: "Avvisami" per il prossimo passaggio, con il conto alla rovescia
            navigazione.percorso = []
            await aspetta { seguito.pronto }
            let qui: (Double, Double)? = posizione.lat.flatMap { lat in posizione.lon.map { (lat, $0) } }
            await seguito.avvisami(fermataId: parti[0], lineaId: parti[1], capolinea: parti[2], quando: parti[3], scendi: false, blocco: true, posizione: qui)
            if seguito.stato == nil { navigazione.percorso = [.fermata(parti[0])] }
        } else if cosa == "vicina" {
            posizione.avvia()
            // la posizione e l'orario arrivano tra poco
            await aspetta { archivio.home != nil && posizione.lat != nil && posizione.lon != nil }
            if let home = archivio.home, let lat = posizione.lat, let lon = posizione.lon,
               let prima = home.vicine(lat: lat, lon: lon).first {
                navigazione.percorso = [.fermata(prima.id)]
            }
        }
    }
}

/** Il numero della palina (dalla scorciatoia): la ricerca con la tastiera dei numeri. */
struct CercaPalinaVista: View {
    @EnvironmentObject private var archivio: Archivio
    @State private var testo = ""
    @FocusState private var fuoco: Bool

    var body: some View {
        List {
            Section {
                TextField(tx("Numero della palina"), text: $testo)
                    .keyboardType(.numberPad)
                    .focused($fuoco)
                    .font(.title2.monospacedDigit())
            } footer: {
                Text(tx("Il numero è sul cartello della fermata, per esempio 70078."))
            }
            let trovate = testo.count >= 2 ? (archivio.home?.cerca(testo: testo) ?? []) : []
            ForEach(trovate, id: \.id) { voce in
                NavigationLink(value: Destinazione.fermata(voce.id)) { RigaFermata(voce: voce) }
            }
        }
        .navigationTitle(tx("Numero della palina"))
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { fuoco = true }
    }
}

/**
 * Per le prove sul simulatore (compilazione su GitHub): `-apri fermata:70078`
 * o `-apri linea:64 -direzione 0` apre una schermata, `-posizione 41.8958,12.4826` finge
 * di essere li', `-provaPreferiti 70078,F:12345` mette delle preferite.
 */
enum Prova {
    static var daAprire: [Destinazione] {
        guard let apri = UserDefaults.standard.string(forKey: "apri") else { return [] }
        let parti = apri.split(separator: ":", maxSplits: 1).map(String.init)
        guard parti.count == 2 else { return [] }
        switch parti[0] {
        case "fermata": return [.fermata(parti[1])]
        case "tragitto": return [.tragitti]
        case "luogo": return [.tragitti, .luogo(campo: "a", testo: parti[1])]
        case "impostazioni":
            // "impostazioni:1", "impostazioni:viaggio", "impostazioni:viaggio:voce"
            let resto = parti[1].split(separator: ":").map(String.init)
            return resto.first == "1" || resto.isEmpty ? [.impostazioni] : [.impostazioni, .sezione(resto[0], resto.count > 1 ? resto[1] : "")]
        case "storico": return [.storico]
        case "inquadra": return [.inquadra]
        case "raggio": return [.raggio]
        case "novita": return [.novita(Int32(parti[1]) ?? 0)]
        case "inizio": return [.primoAvvio]
        case "taxi": return [.taxi]
        case "biglietti": return [.biglietti]
        case "rete": return [.rete]
        case "vedere": return [.vedere]
        case "conviene": return [.conviene]
        case "blocco": return [.provaBlocco]
        case "settimana": return [.settimana]
        case "pulsanti": return [.pulsantiHome]
        case "viaggio": return [.viaggio]
        case "backup": return [.impostazioni, .backup]
        case "palina": return [.cercaPalina]
        case "stato": return [.stato]
        case "mese": return [.mese]
        case "mappa": return [.mappa]
        case "incontro": return [.incontro]
        case "volo": return [.volo]
        case "acqua": return [.acqua(nil)]
        case "ztl": return [.ztl]
        case "semplice": return [.percorsoSemplice]
        case "linea":
            // la direzione a parte (-direzione 0): gli id Cotral hanno gia' i due punti ("C:12")
            let dir = UserDefaults.standard.object(forKey: "direzione") != nil ? UserDefaults.standard.integer(forKey: "direzione") : -1
            return [.linea(RichiestaLinea(lineaId: parti[1], direzione: dir))]
        case "partenze":
            let dir = UserDefaults.standard.integer(forKey: "direzione")
            return [.linea(RichiestaLinea(lineaId: parti[1], direzione: dir)), .partenze(parti[1], dir)]
        default: return []
        }
    }

    static var posizione: (Double, Double)? {
        guard let testo = UserDefaults.standard.string(forKey: "posizione") else { return nil }
        let parti = testo.split(separator: ",").compactMap { Double($0.trimmingCharacters(in: .whitespaces)) }
        return parti.count == 2 ? (parti[0], parti[1]) : nil
    }

    /** `-apriPrimoTreno YES`: nella fermata aperta, apre il primo treno appena arrivano i tempi. */
    static var apriPrimoTreno: Bool { UserDefaults.standard.bool(forKey: "apriPrimoTreno") }

    /** `-apri tragitto:70078`: i tragitti verso quella fermata. */
    static var tragittoVerso: String? {
        guard let apri = UserDefaults.standard.string(forKey: "apri"), apri.hasPrefix("tragitto:") else { return nil }
        return String(apri.dropFirst("tragitto:".count))
    }

    /** `-provaAggiorna YES`: nelle impostazioni cerca subito un orario nuovo nella release. */
    static var aggiorna: Bool { UserDefaults.standard.bool(forKey: "provaAggiorna") }

    /** `-provaSegui YES`: nella fermata aperta segue la prima linea (senza chiedere le notifiche). */
    static var segui: Bool { UserDefaults.standard.bool(forKey: "provaSegui") }

    /** `-provaSalvato YES`: salva il tragitto aperto con `-apri tragitto:...` (Home e widget). */
    static var salvato: Bool { UserDefaults.standard.bool(forKey: "provaSalvato") }

    /** `-provaAvvisami YES`: nella fermata aperta apre "Avvisami" per la prima linea. */
    static var avvisami: Bool { UserDefaults.standard.bool(forKey: "provaAvvisami") }

    /** `-provaAvvisi YES`: tutta la metro accesa e la Metro A ferma, con notizie finte. */
    static var avvisi: Bool { UserDefaults.standard.bool(forKey: "provaAvvisi") }

    /** `-provaServizi YES`: biglietto, appuntamento, ultimo mezzo e mese di esempio (vedi Servizi.prova). */
    static var servizi: Bool { UserDefaults.standard.bool(forKey: "provaServizi") }

    /** `-provaPioggia YES`: piove (o no) sempre. */
    static var piove: Bool? { UserDefaults.standard.object(forKey: "provaPioggia") == nil ? nil : UserDefaults.standard.bool(forKey: "provaPioggia") }

    /** `-provaSenzaRete YES`: Transitous non risponde, i tragitti li calcola l'iPhone. */
    static var senzaRete: Bool { UserDefaults.standard.bool(forKey: "provaSenzaRete") }

    /** `-provaGuida YES`: nel tragitto aperto parte il viaggio guidato (senza chiedere le notifiche). */
    static var guida: Bool { UserDefaults.standard.bool(forKey: "provaGuida") }

    /** `-provaSveglia YES`: "Svegliami alla fermata" acceso, e la sveglia suona subito. */
    static var sveglia: Bool { UserDefaults.standard.bool(forKey: "provaSveglia") }

    /** `-provaBuongiorno YES`: nelle impostazioni, il buongiorno. */
    static var buongiorno: Bool { UserDefaults.standard.bool(forKey: "provaBuongiorno") }

    /** `-provaQuando YES`: tra i risultati di un tragitto, "Prima o dopo?" gia' aperto. */
    static var quando: Bool { UserDefaults.standard.bool(forKey: "provaQuando") }

    /** `-provaTreno YES`: un treno seguito ogni giorno, che parte tra mezz'ora. */
    static var treno: Bool { UserDefaults.standard.bool(forKey: "provaTreno") }

    /** `-provaSuggerimenti YES`: alla fermata, "Fai prima a piedi" e "aspetta il prossimo" finti. */
    static var suggerimenti: Bool { UserDefaults.standard.bool(forKey: "provaSuggerimenti") }

    /** `-provaStorico YES`: due avvisi ricevuti di esempio. */
    static var storico: Bool { UserDefaults.standard.bool(forKey: "provaStorico") }

    /** `-provaPasso 2`: il passo del primo avvio (con `-apri inizio:1`), con la casa gia' scelta. */
    static var passo: Int32? { UserDefaults.standard.object(forKey: "provaPasso") == nil ? nil : Int32(UserDefaults.standard.integer(forKey: "provaPasso")) }

    /** `-provaCerca sciop`: la ricerca nelle impostazioni, gia' scritta. */
    static var cerca: String? { UserDefaults.standard.string(forKey: "provaCerca") }

    /** `-provaPagella YES`: una pagella finta, gia' aperta. */
    static var pagella: Bool { UserDefaults.standard.bool(forKey: "provaPagella") }

    /** `-provaZtl 1`: niente rete, e una domenica ecologica tra tanti giorni. */
    static var ztl: Int? { UserDefaults.standard.object(forKey: "provaZtl") == nil ? nil : UserDefaults.standard.integer(forKey: "provaZtl") }

    /** `-provaBagni YES`: in "Acqua e bagni" si vedono i bagni. `-provaInfondo YES`: la schermata scorre fino in fondo. */
    static var bagni: Bool { UserDefaults.standard.bool(forKey: "provaBagni") }
    static var infondo: Bool { UserDefaults.standard.bool(forKey: "provaInfondo") }

    /** Una prova qualunque: nessuno risponderebbe alle domande di iOS. */
    static let attive: Bool = UserDefaults.standard.dictionaryRepresentation().keys.contains { $0.hasPrefix("prova") || $0 == "apri" }

    /** Nella prova del viaggio: quando gira il ciclo, e se Palina e' dietro (per vedere che non si addormenta). */
    @MainActor
    static func segna(viaggio: Bool) {
        let riga = "\(Int(Date().timeIntervalSince1970)) \(UIApplication.shared.applicationState == .background ? "dietro" : "davanti") viaggio=\(viaggio) veglia=\(Veglia.condivisa.attiva)\n"
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("giri.txt")
        if let f = try? FileHandle(forWritingTo: file) {
            _ = try? f.seekToEnd()
            try? f.write(contentsOf: Data(riga.utf8))
            try? f.close()
        } else {
            try? riga.write(to: file, atomically: true, encoding: .utf8)
        }
    }

    /** `-provaIncontro YES`: in "Dove ci vediamo" l'altra persona parte dall'EUR. */
    static var incontro: Bool { UserDefaults.standard.bool(forKey: "provaIncontro") }

    /** `-provaAbbonamento YES`: un abbonamento annuale che scade domani. */
    static var abbonamento: Bool { UserDefaults.standard.bool(forKey: "provaAbbonamento") }

    /** `-provaAuto YES`: dai tragitti si apre "Auto piu' metro". */
    static var auto: Bool { UserDefaults.standard.bool(forKey: "provaAuto") }

    /** `-provaSemplice YES`: la modalita' semplice, con casa a Cipro. */
    static var semplice: Bool { UserDefaults.standard.bool(forKey: "provaSemplice") }

    /** `-provaSosta YES`: nei tragitti passa per piazza Navona, dieci minuti. */
    static var sosta: Bool { UserDefaults.standard.bool(forKey: "provaSosta") }

    /** `-provaBackup YES`: esporta due preferite, cancella tutto come una reinstallazione e reimporta. */
    static var backup: Bool { UserDefaults.standard.bool(forKey: "provaBackup") }

    /** `-provaAbituale 70078`: "Di solito a quest'ora" con quella fermata. */
    static var abituale: String? { UserDefaults.standard.string(forKey: "provaAbituale") }

    /** `-apriPrimoTragitto YES`: apre il primo tragitto appena c'e'. */
    static var apriPrimoTragitto: Bool { UserDefaults.standard.bool(forKey: "apriPrimoTragitto") }

    static var preferiti: [String]? {
        UserDefaults.standard.string(forKey: "provaPreferiti")?.split(separator: ",").map(String.init)
    }

    /** `-provaNomi 70078=Lavoro`: i nomi dati alle fermate (Home e widget come nel disegno). */
    static var nomi: [String: String]? {
        guard let testo = UserDefaults.standard.string(forKey: "provaNomi") else { return nil }
        var nomi: [String: String] = [:]
        for coppia in testo.split(separator: ",") {
            let parti = coppia.split(separator: "=", maxSplits: 1).map(String.init)
            if parti.count == 2 { nomi[parti[0]] = parti[1] }
        }
        return nomi
    }
}
