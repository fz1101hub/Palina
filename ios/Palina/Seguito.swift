import ActivityKit
import CoreLocation
import Foundation
import UIKit
import UserNotifications
import Motore

/**
 * "Segui" e "Avvisami" una linea a una fermata, come su Android (stesso
 * calcolo nel motore): una Live Activity sulla schermata di blocco, nella
 * Dynamic Island e nello Smart Stack dell'Apple Watch ("Esci ora", il
 * conto alla rovescia, "Scendi alla prossima"), e gli avvisi all'ora giusta.
 * Mentre Palina e' aperta i tempi si aggiornano ogni 30 secondi; chiusa, il
 * conto alla rovescia continua sull'ultimo tempo letto e gli avvisi restano
 * programmati.
 */
@MainActor
final class Seguito: NSObject, ObservableObject {
    /** Uno solo: lo usano le schermate e, con Palina chiusa, i pulsanti toccati sull'Apple Watch. */
    static let condiviso = Seguito()

    @Published private(set) var stato: StatoSegui?
    /** Da mostrare una volta (nessun passaggio, Live Activity spente...). */
    @Published var messaggio: String?
    /** "Scegli dove scendi" dalla Live Activity: la Home apre la scelta. */
    @Published var apriScendi = false

    private var motore: MotoreSegui?
    private var orario: Orario?
    /**
     * Quando sono stati programmati (o dati) i due avvisi: salvati, perche' riaprendo
     * l'app dopo che iOS li ha gia' mostrati non si ripetano.
     */
    private var avvisoProgrammato: Int64 = Int64(UserDefaults.standard.double(forKey: "segui_avviso")) {
        didSet { UserDefaults.standard.set(Double(avvisoProgrammato), forKey: "segui_avviso") }
    }
    private var discesaProgrammata: Int64 = Int64(UserDefaults.standard.double(forKey: "segui_discesa")) {
        didSet { UserDefaults.standard.set(Double(discesaProgrammata), forKey: "segui_discesa") }
    }
    private var ultimoMostrato: SeguiAttributi.ContentState?
    private let memoria = UserDefaults.standard
    private static let idAvviso = "segui-arrivo"
    private static let idDiscesa = "segui-discesa"
    /** Gli avvisi di un viaggio guidato: uno per ogni discesa, piu' "Esci ora". */
    private static let prefissoViaggio = "segui-viaggio-"
    /** Quelli gia' programmati: per ognuno l'ora e il testo ("alle|testo"), salvati come i due qui sopra. */
    private var viaggioProgrammato: [String: String] = UserDefaults.standard.dictionary(forKey: "segui_viaggio") as? [String: String] ?? [:] {
        didSet { UserDefaults.standard.set(viaggioProgrammato, forKey: "segui_viaggio") }
    }

    private override init() {
        super.init()
        // di solito gia' fatto all'avvio (DelegatoApp); qui per sicurezza
        DelegatoNotifiche.prepara()
        Veglia.condivisa.nuova = { [weak self] p in
            guard p.horizontalAccuracy >= 0, abs(p.timestamp.timeIntervalSinceNow) < 60 else { return }
            ArrivoVivo.condiviso.posizione(p)
            self?.doveSono(lat: p.coordinate.latitude, lon: p.coordinate.longitude, precisione: p.horizontalAccuracy)
        }
        // "Svegliami alla fermata" acceso, spento o spostato: vale subito, anche a viaggio cominciato
        Sveglia.condivisa.cambiata = { [weak self] in
            guard let self, let motore = self.motore else { return }
            motore.impostaSveglia(codice: Sveglia.condivisa.scelta)
            guard self.stato != nil, let nuovo = motore.stato() else { return }
            self.stato = nuovo
            Sveglia.condivisa.programma(nuovo.sveglia)
        }
    }

    /** Un pulsante del viaggio toccato sull'orologio: finisce quando e' tutto salvato e programmato. */
    func dalPolso(_ cosa: String) async {
        switch cosa {
        case "uscito":
            guard let nuovo = segnaUscito() else { return }
            await mostra(nuovo)
        case "successivo": await prendiSuccessivo()
        case "sveglio":
            Sveglia.condivisa.ferma()
            return
        case "fine":
            finisci()
            await chiudi()
            return
        default: return
        }
        // con Palina chiusa il giro che manda i passi all'orologio non c'e'
        if stato != nil { PonteWatch.condiviso.viaggio(stato, avvisi: []) }
    }

    func prepara(orario: Orario) {
        guard self.orario !== orario else { return }
        self.orario = orario
        let motore = MotoreSegui(orario: orario)
        self.motore = motore
        motore.impostaSveglia(codice: Sveglia.condivisa.scelta)
        // un seguimento di prima (l'app era stata chiusa): si riprende, o si chiude se e' finito
        if let salvato = memoria.string(forKey: "seguito"), let ripreso = motore.riprendi(json: salvato) {
            stato = ripreso
            // con quello che vale quando tocca a lui: un «Fine» dal polso puo' arrivare prima
            Task { if let s = stato { await mostra(s) } }
        } else if stato == nil {
            // il viaggio e' finito mentre Palina era chiusa: si chiude anche la condivisione
            ArrivoVivo.condiviso.giro(nil, ultimo: nil)
            // se intanto ne comincia un altro (da una notifica, dal polso) non si tocca
            Task { if stato == nil { await chiudi() } }
        }
        pronto = true
        if let azione = azioneInAttesa {
            azioneInAttesa = nil
            if case .scendi = azione { return }
            esegui(azione)
        }
    }

    /** Cosa propone "Avvisami" (con i minuti a piedi, se la posizione si sa). */
    func proposta(fermataId: String, lineaId: String, capolinea: String, quando: String, posizione: (Double, Double)?) async -> PropostaAvviso? {
        guard let motore else { return nil }
        return try? await motore.proposta(
            fermataId: fermataId, lineaId: lineaId, capolinea: capolinea, quando: quando,
            conPosizione: posizione != nil, lat: posizione?.0 ?? 0, lon: posizione?.1 ?? 0
        )
    }

    /** "Segui" dal tabellone: avviso 2 minuti prima, come sull'orologio. */
    func segui(fermataId: String, lineaId: String, capolinea: String) async {
        await avvisami(fermataId: fermataId, lineaId: lineaId, capolinea: capolinea, quando: "", scendi: false, blocco: true, posizione: nil)
    }

    /**
     * "Avvisami": [quando] "uscire", "cinque" o "due" ("" = "Segui"); [scendi]: poi avvisa quando scendere;
     * [blocco]: "Seguilo sulla schermata di blocco" (la Live Activity), altrimenti solo gli avvisi.
     */
    func avvisami(fermataId: String, lineaId: String, capolinea: String, quando: String, scendi: Bool, blocco: Bool, posizione: (Double, Double)?) async {
        guard let motore else { return }
        // nelle prove sul simulatore nessuno risponderebbe alla domanda
        let consentite = Prova.segui ? true
            : (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false
        guard let nuovo = try? await motore.avvisami(
            fermataId: fermataId, lineaId: lineaId, capolinea: capolinea, quando: quando,
            conPosizione: posizione != nil, lat: posizione?.0 ?? 0, lon: posizione?.1 ?? 0, scendi: scendi, blocco: blocco
        ) else {
            messaggio = tx("Non trovo un prossimo passaggio da seguire per questa linea.")
            return
        }
        ScelteAvvisi.condivise.registra([lineaId])
        await chiudi()
        stato = nuovo
        await mostra(nuovo)
        if blocco, !ActivityAuthorizationInfo().areActivitiesEnabled {
            messaggio = tx("Le Live Activity di Palina sono spente: il conto alla rovescia si vede solo nell'app. Puoi attivarle nelle Impostazioni dell'iPhone.")
        } else if !consentite {
            messaggio = tx("Le notifiche di Palina sono spente: niente avvisi. Puoi attivarle nelle Impostazioni dell'iPhone.")
        }
    }

    /** Le notifiche sono permesse? Si chiede solo con Palina davanti: in sottofondo nessuno vedrebbe la domanda. */
    private static func notifiche() async -> Bool {
        let centro = UNUserNotificationCenter.current()
        if UIApplication.shared.applicationState == .background {
            return await centro.notificationSettings().authorizationStatus == .authorized
        }
        return (try? await centro.requestAuthorization(options: [.alert, .sound])) ?? false
    }

    /** Il viaggio guidato [json] (dal motore): prende il posto di quello che si seguiva. False se non si puo' piu' fare. */
    func guida(_ json: String) async -> Bool {
        guard let motore else { return false }
        let consentite = Prova.guida ? true : await Self.notifiche()
        guard let nuovo = motore.avviaViaggio(json: json) else {
            messaggio = tx("Questo tragitto non è più disponibile: torna indietro e cercalo di nuovo.")
            return false
        }
        // il link mandato per il viaggio di prima non deve mostrare questo
        ArrivoVivo.condiviso.giro(nil, ultimo: stato)
        await chiudi()
        stato = nuovo
        await mostra(nuovo)
        if !consentite {
            messaggio = tx("Le notifiche di Palina sono spente: niente avvisi. Puoi attivarle nelle Impostazioni dell'iPhone.")
        }
        return true
    }

    /** Con la schermata del viaggio aperta: se si e' ancora alla fermata col mezzo gia' passato, lo si chiede. */
    func doveSono(lat: Double, lon: Double, precisione: Double) {
        guard stato?.viaggio != nil, let s = motore?.posizioneViaggio(lat: lat, lon: lon, precisione: precisione), s.viaggio != nil else { return }
        stato = s
    }

    func smetti() {
        finisci()
        Task { await chiudi() }
    }

    private func finisci() {
        motore?.smetti()
        VoceGuida.condivisa.zitta()
        ArrivoVivo.condiviso.giro(nil, ultimo: stato)
        stato = nil
    }

    func stoUscendo() {
        guard let nuovo = segnaUscito() else { return }
        Task { await mostra(nuovo) }
    }

    private func segnaUscito() -> StatoSegui? {
        guard let nuovo = motore?.stoUscendo() else { return nil }
        stato = nuovo
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [Self.idAvviso])
        return nuovo
    }

    /** "L'ho perso": si cerca un percorso nuovo, qualche secondo. */
    @Published private(set) var cercando = false

    func prendiSuccessivo() async {
        guard !cercando else { return }
        cercando = true
        defer { cercando = false }
        guard let motore, let nuovo = try? await motore.prendiSuccessivo() else { return }
        stato = nuovo
        avvisoProgrammato = 0
        await mostra(nuovo)
    }

    func fermateDiscesa() async -> [FermataDiscesa] {
        (try? await motore?.fermateDiscesa()) ?? []
    }

    func scendiA(_ fermataId: String) async {
        guard let motore, let nuovo = try? await motore.scendiA(fermataId: fermataId) else { return }
        stato = nuovo
        discesaProgrammata = 0
        await mostra(nuovo)
    }

    /**
     * In sottofondo (aggiornamento dei widget): una Live Activity rimasta dopo il
     * passaggio del bus (app non piu' riaperta) si chiude, invece di restare ore.
     */
    nonisolated static func chiudiSeFinito() async {
        let memoria = UserDefaults.standard
        let finito: Bool
        if let salvato = memoria.string(forKey: "seguito"), let orario = Archivio.orarioPerSfondo() {
            finito = MotoreSegui(orario: orario).riprendi(json: salvato) == nil
            orario.chiudi()
        } else {
            finito = memoria.string(forKey: "seguito") == nil
        }
        guard finito else { return }
        // il viaggio finito conta per "Il tuo mese"
        if let salvato = memoria.string(forKey: "seguito") { await Servizi.condivisi.registraViaggio(salvato) }
        memoria.removeObject(forKey: "seguito")
        for attivita in Activity<SeguiAttributi>.activities {
            await attivita.end(nil, dismissalPolicy: .immediate)
        }
    }

    /** Il motore e' pronto (l'orario e' aperto e il seguimento di prima ripreso). */
    @Published private(set) var pronto = false

    /** Un pulsante della Live Activity toccato ad app chiusa: si fa appena il motore e' pronto. */
    private var azioneInAttesa: AzioneSegui?

    /** I pulsanti della Live Activity aprono Palina con palina://segui/... */
    func apri(_ url: URL) {
        guard let azione = AzioneSegui.da(url) else { return }
        guard motore != nil else {
            azioneInAttesa = azione
            if case .scendi = azione { apriScendi = true }
            return
        }
        esegui(azione)
    }

    private func esegui(_ azione: AzioneSegui) {
        switch azione {
        case .uscito: stoUscendo()
        case .successivo: Task { await prendiSuccessivo() }
        case .scendi: apriScendi = true
        case .fine: smetti()
        case .apri: if stato?.viaggio != nil { Richieste.condivise.apri = "viaggio" }
        }
    }

    /** Mentre l'app e' aperta: i tempi ogni 30 secondi (il conto alla rovescia va da solo). */
    func ciclo() async {
        var ultimaRichiesta = Date.distantPast
        while !Task.isCancelled {
            // finche' c'e' qualcosa da seguire Palina resta sveglia anche a schermo spento
            Veglia.condivisa.segui(stato != nil)
            if Prova.guida { Prova.segna(viaggio: stato?.viaggio != nil) }
            if stato != nil, let motore {
                let nuovo: StatoSegui?
                if Date().timeIntervalSince(ultimaRichiesta) >= 30 {
                    ultimaRichiesta = Date()
                    nuovo = (try? await motore.aggiorna()) ?? motore.stato()
                } else {
                    nuovo = motore.stato()
                }
                var avvisi: [AvvisoOra] = []
                if nuovo != nil {
                    // gli avvisi di adesso, con le regole del motore (come su Android): una volta sola
                    avvisi = motore.avvisiDaMostrare()
                    for avviso in avvisi { avvisaOra(avviso) }
                    if let sveglia = motore.svegliaAdesso(), Sveglia.condivisa.suona(sveglia) { avvisi.append(sveglia) }
                    // la voce, come un navigatore: le frasi si chiedono sempre, si dicono solo se si vuole
                    if let frase = motore.fraseGuida() { VoceGuida.condivisa.diSeServe(frase) }
                }
                if let aggiornato = nuovo != nil ? (motore.stato() ?? nuovo) : nil {
                    stato = aggiornato
                    // chi ha il link vede dove si e'; se si segue altro smette
                    ArrivoVivo.condiviso.giro(aggiornato, ultimo: aggiornato)
                    await mostra(aggiornato)
                    PonteWatch.condiviso.viaggio(aggiornato, avvisi: avvisi)
                } else {
                    // passato da un minuto, arrivati, o si segue da due ore: finito
                    ArrivoVivo.condiviso.giro(nil, ultimo: stato)
                    stato = nil
                    await chiudi()
                }
            }
            try? await Task.sleep(nanoseconds: 5_000_000_000)
        }
    }

    // MARK: - Live Activity e avvisi

    private func data(_ ms: Int64) -> Date { Date(timeIntervalSince1970: Double(ms) / 1000) }

    /** Quante volte si e' mostrato qualcosa: se mentre si aspetta iOS ne arriva un altro, vale quello. */
    private var mostrati = 0

    private func mostra(_ s: StatoSegui) async {
        mostrati += 1
        let mio = mostrati
        // subito, non al prossimo giro: si puo' spegnere lo schermo appena toccato "Guidami"
        Veglia.condivisa.segui(true)
        memoria.set(s.json, forKey: "seguito")
        let contenuto = SeguiAttributi.ContentState(
            arrivo: s.contoMs > 0 ? data(s.contoMs) : data(s.arrivoMs),
            tempoReale: s.tempoReale,
            fonte: s.fonte,
            titolo: s.titoloScheda,
            testo: s.testoScheda,
            dettaglio: s.dettaglio,
            inizio: s.fineMs > s.inizioMs ? data(s.inizioMs) : nil,
            fine: s.fineMs > s.inizioMs ? data(s.fineMs) : nil,
            fase: s.fase,
            mostraSuccessivo: s.mostraSuccessivo,
            mostraUscito: s.mostraUscito,
            mostraScegli: s.mostraScegli,
            mostraFine: s.mostraFine,
            fermateMancanti: Int(s.fermateMancanti),
            daTesto: s.daTesto,
            aTesto: s.aTesto,
            verso: s.verso,
            arrivi: s.arrivi,
            linea: s.viaggio != nil ? s.linea : nil,
            colore: s.viaggio != nil ? s.colore : nil,
            testoSuccessivo: s.viaggio != nil ? s.testoSuccessivo : nil
        )
        // in un viaggio guidato la linea cambia: la Live Activity resta la stessa
        let lineaFissa = s.viaggio != nil ? "" : s.linea
        // "Seguilo sulla schermata di blocco" spento: solo gli avvisi, niente Live Activity
        if !s.blocco {
            for attivita in Activity<SeguiAttributi>.activities { await attivita.end(nil, dismissalPolicy: .immediate) }
            ultimoMostrato = contenuto
        }
        // si ridisegna solo quando cambia qualcosa (il conto alla rovescia va da solo)
        if s.blocco, contenuto != ultimoMostrato || Activity<SeguiAttributi>.activities.isEmpty {
            ultimoMostrato = contenuto
            let scade = (s.fase == "scegli" ? Date().addingTimeInterval(15 * 60) : contenuto.arrivo.addingTimeInterval(90))
            let attivita = ActivityContent(state: contenuto, staleDate: scade)
            if let aperta = Activity<SeguiAttributi>.activities.first(where: { $0.attributes.fermata == s.fermata && $0.attributes.linea == lineaFissa }) {
                await aperta.update(attivita)
            } else if ActivityAuthorizationInfo().areActivitiesEnabled {
                for vecchia in Activity<SeguiAttributi>.activities { await vecchia.end(nil, dismissalPolicy: .immediate) }
                let attributi = SeguiAttributi(
                    linea: lineaFissa, capolinea: s.capolinea, fermata: s.fermata, colore: s.colore,
                    testoOra: tx("ora§adesso"), testoScaduto: tx("tempi da aggiornare: apri Palina"),
                    intestazione: s.intestazione,
                    testoUscito: tx("Sto uscendo"), testoSuccessivo: tx("Prendo il successivo"),
                    testoScegli: tx("Scegli dove scendi"), testoFine: tx("Fine viaggio"),
                    testoApri: tx("Apri"), testoMin: "min"
                )
                _ = try? Activity.request(attributes: attributi, content: attivita, pushType: nil)
            }
        }
        // finito, o cambiato, mentre si aspettava la Live Activity: gli avvisi di prima non si rimettono
        guard mio == mostrati, stato != nil else { return }
        programma(id: Self.idAvviso, alle: s.avvisoAlleMs, titolo: s.avvisoTitolo, testo: s.avvisoTesto, ultimo: &avvisoProgrammato)
        programma(id: Self.idDiscesa, alle: s.discesaAlleMs, titolo: s.discesaTitolo, testo: s.discesaTesto, ultimo: &discesaProgrammata)
        programmaViaggio(s.futuri)
        Sveglia.condivisa.programma(s.sveglia)
    }

    /**
     * Gli avvisi di un viaggio guidato, tutti in anticipo: ad app chiusa arrivano lo stesso.
     * Con un tempo nuovo si spostano; di un percorso cambiato si tolgono.
     */
    private func programmaViaggio(_ futuri: [AvvisoFuturo]) {
        guard !futuri.isEmpty || !viaggioProgrammato.isEmpty else { return }
        let centro = UNUserNotificationCenter.current()
        let ora = Int64(Date().timeIntervalSince1970 * 1000)
        var programmati = viaggioProgrammato
        func alle(_ id: String) -> Int64 { Int64(programmati[id]?.split(separator: "|").first ?? "") ?? 0 }
        let ancora = Set(futuri.map(\.id))
        // quelli gia' scattati restano segnati: non si ripetono
        let via = programmati.keys.filter { !ancora.contains($0) && alle($0) > ora }
        if !via.isEmpty {
            centro.removePendingNotificationRequests(withIdentifiers: via.map { Self.prefissoViaggio + $0 })
            for id in via { programmati[id] = nil }
        }
        for a in futuri {
            let tra = Double(a.alleMs - ora) / 1000
            guard tra > 1 else { continue }
            if let prima = programmati[a.id], abs(alle(a.id) - a.alleMs) < 20_000, prima.hasSuffix("|" + a.testo) { continue }
            let contenuto = Self.contenutoViaggio(titolo: a.titolo, testo: a.testo)
            centro.add(UNNotificationRequest(
                identifier: Self.prefissoViaggio + a.id, content: contenuto,
                trigger: UNTimeIntervalNotificationTrigger(timeInterval: tra, repeats: false)
            ))
            programmati[a.id] = "\(a.alleMs)|\(a.testo)"
        }
        if programmati != viaggioProgrammato { viaggioProgrammato = programmati }
    }

    private static func contenutoViaggio(titolo: String, testo: String) -> UNMutableNotificationContent {
        let contenuto = UNMutableNotificationContent()
        contenuto.title = titolo
        contenuto.body = testo
        contenuto.sound = .default
        contenuto.interruptionLevel = .timeSensitive
        contenuto.userInfo = ["apri": "viaggio"]
        return contenuto
    }

    /**
     * Un avviso dovuto adesso (dal motore). Se quello programmato e' gia' scattato
     * (o sta scattando) l'ha mostrato iOS; altrimenti (il mezzo ha anticipato, o l'ora
     * era gia' passata quando si e' cominciato) si mostra subito.
     */
    private func avvisaOra(_ avviso: AvvisoOra) {
        if stato?.viaggio != nil {
            let ora = Int64(Date().timeIntervalSince1970 * 1000)
            let alle = Int64(viaggioProgrammato[avviso.id]?.split(separator: "|").first ?? "") ?? 0
            if alle > 0 && alle <= ora + 2_000 { return }
            let id = Self.prefissoViaggio + avviso.id
            let centro = UNUserNotificationCenter.current()
            centro.removePendingNotificationRequests(withIdentifiers: [id])
            centro.add(UNNotificationRequest(identifier: id, content: Self.contenutoViaggio(titolo: avviso.titolo, testo: avviso.testo), trigger: nil))
            // un percorso nuovo si puo' dire piu' volte: gli altri una sola
            if avviso.id != "ricalcolo" { viaggioProgrammato[avviso.id] = "\(ora)|\(avviso.testo)" }
            return
        }
        let discesa = avviso.id == "scendi"
        let id = discesa ? Self.idDiscesa : Self.idAvviso
        let programmato = discesa ? discesaProgrammata : avvisoProgrammato
        let adessoMs = Int64(Date().timeIntervalSince1970 * 1000)
        if programmato > 0 && programmato <= adessoMs + 2_000 { return }
        let centro = UNUserNotificationCenter.current()
        centro.removePendingNotificationRequests(withIdentifiers: [id])
        let contenuto = UNMutableNotificationContent()
        contenuto.title = avviso.titolo
        contenuto.body = avviso.testo
        contenuto.sound = .default
        contenuto.interruptionLevel = .timeSensitive
        centro.add(UNNotificationRequest(identifier: id, content: contenuto, trigger: nil))
        if discesa { discesaProgrammata = adessoMs } else { avvisoProgrammato = adessoMs }
    }

    /**
     * Un avviso all'ora [alle]; si sposta se il mezzo ritarda o anticipa di almeno
     * 20 secondi. [alle] 0: non serve piu' (gia' dato, "Sto uscendo"): si toglie.
     */
    private func programma(id: String, alle: Int64, titolo: String, testo: String, ultimo: inout Int64) {
        if alle <= 0 {
            if ultimo > Int64(Date().timeIntervalSince1970 * 1000) {
                UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [id])
                ultimo = 0
            }
            return
        }
        let tra = Double(alle) / 1000 - Date().timeIntervalSince1970
        guard tra > 1, abs(alle - ultimo) >= 20_000 else { return }
        ultimo = alle
        let contenuto = UNMutableNotificationContent()
        contenuto.title = titolo
        contenuto.body = testo
        contenuto.sound = .default
        contenuto.interruptionLevel = .timeSensitive
        let richiesta = UNNotificationRequest(
            identifier: id,
            content: contenuto,
            trigger: UNTimeIntervalNotificationTrigger(timeInterval: tra, repeats: false)
        )
        UNUserNotificationCenter.current().add(richiesta)
    }

    private func chiudi() async {
        // se il mezzo e' passato conta per "Il tuo mese"
        if let salvato = memoria.string(forKey: "seguito") { Servizi.condivisi.registraViaggio(salvato) }
        memoria.removeObject(forKey: "seguito")
        ultimoMostrato = nil
        avvisoProgrammato = 0
        discesaProgrammata = 0
        UNUserNotificationCenter.current().removePendingNotificationRequests(
            withIdentifiers: [Self.idAvviso, Self.idDiscesa] + viaggioProgrammato.keys.map { Self.prefissoViaggio + $0 }
        )
        viaggioProgrammato = [:]
        if stato == nil {
            Veglia.condivisa.segui(false)
            Sveglia.condivisa.annulla()
            PonteWatch.condiviso.viaggio(nil, avvisi: [])
        }
        for attivita in Activity<SeguiAttributi>.activities {
            await attivita.end(nil, dismissalPolicy: .immediate)
        }
    }

}

/**
 * Il delegato delle notifiche, impostato all'inizio dell'avvio (DelegatoApp):
 * cosi' anche il tocco su una notifica ad app chiusa apre la fermata o il tragitto.
 */
final class DelegatoNotifiche: NSObject, UNUserNotificationCenterDelegate {
    static let condiviso = DelegatoNotifiche()

    static func prepara() {
        UNUserNotificationCenter.current().delegate = condiviso
        Promemorie.registraCategoria()
    }

    // l'avviso si vede anche con Palina aperta
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        [.banner, .sound]
    }

    /** Il tocco su una notifica di promemoria o di avviso: apre la fermata, la linea, il tragitto, o "Avvisami". */
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive risposta: UNNotificationResponse
    ) async {
        let info = risposta.notification.request.content.userInfo
        let avvisami = info["avvisami"] as? String ?? ""
        let apri = info["apri"] as? String ?? ""
        if risposta.actionIdentifier == Mattina.spegni {
            await Mattina.condivisa.spegniBuongiorno()
            return
        }
        let cosa = risposta.actionIdentifier == "avvisami" && !avvisami.isEmpty ? avvisami : apri
        guard !cosa.isEmpty else { return }
        await MainActor.run { Richieste.condivise.apri = cosa }
    }
}
