import EventKit
import Foundation
import UserNotifications
import WidgetKit
import Motore

/**
 * Lo stato della metro, il biglietto timbrato, l'ultimo mezzo per casa, gli
 * appuntamenti del calendario e "Il tuo mese": le scelte e le notifiche, come
 * su Android. Regole e testi sono nel motore. L'iPhone non puo' svegliare Palina
 * a un'ora precisa: le notifiche si preparano prima, ogni volta che l'app si
 * apre, si chiude o viene svegliata in sottofondo, e intanto si correggono.
 */
@MainActor
final class Servizi: ObservableObject {
    static let condivisi = Servizi()

    /** "L'ultimo mezzo per casa": spento finche' non lo si accende. */
    @Published private(set) var ultimoMezzo: SceltaUltimoMezzo
    @Published private(set) var biglietto: BigliettoTimbrato?
    /** Se piove, prima i tragitti con meno strada a piedi. */
    @Published private(set) var conPioggia: Bool
    @Published private(set) var conCalendario: Bool
    /** Si e' chiesto il calendario e il permesso non c'e'. */
    @Published private(set) var calendarioNegato = false
    @Published private(set) var appuntamenti: [PartenzaAppuntamento]
    /** "Il tuo mese": acceso, si puo' spegnere (e si cancella tutto). Solo su questo iPhone. */
    @Published private(set) var contaMese: Bool
    @Published private(set) var diario: [String: MeseDiario]
    @Published private(set) var statoMetro: StatoFerro?

    private let memoria = UserDefaults.standard
    private var orario: Orario?
    private static let prefisso = "servizi:"

    private var adesso: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    private init() {
        ultimoMezzo = CodificaUltimoMezzo.shared.leggi(testo: memoria.string(forKey: "ultimo_mezzo"))
        biglietto = CodificaBiglietto.shared.leggi(testo: memoria.string(forKey: "biglietto"))
        conPioggia = memoria.object(forKey: "tragitti_pioggia") as? Bool ?? true
        conCalendario = memoria.bool(forKey: "calendario")
        appuntamenti = CodificaAppuntamenti.shared.leggi(testo: memoria.string(forKey: "appuntamenti"))
        contaMese = memoria.object(forKey: "conta_mese") as? Bool ?? true
        diario = CodificaDiario.shared.leggi(testo: memoria.string(forKey: "diario"))
        if Prova.servizi { prova() }
    }

    func prepara(orario: Orario) {
        self.orario = orario
    }

    /** L'app si apre, si chiude o e' in sottofondo: appuntamenti e notifiche con i dati di adesso. */
    func aggiorna() async {
        if conCalendario { await leggiCalendario() } else { await programma() }
    }

    // MARK: - Stato della metro

    func aggiornaStatoMetro() async {
        guard let nuovo = try? await StatoMetroKt.statoFerroAdesso(orario: orario, adessoMs: adesso) else { return }
        statoMetro = nuovo
        // il widget, che non ha il motore
        GruppoWidget.memoria.set(CodificaStatoFerro.shared.scrivi(s: nuovo), forKey: GruppoWidget.chiaveMetro)
        WidgetCenter.shared.reloadTimelines(ofKind: "palina-metro")
    }

    // MARK: - Biglietto

    /** "Ho timbrato": il conto alla rovescia parte adesso ([tipo] nil: via il biglietto). */
    func timbra(_ tipo: String?) {
        biglietto = tipo.map { BigliettoTimbrato(tipo: $0, dal: adesso) }
        memoria.set(CodificaBiglietto.shared.scrivi(b: biglietto), forKey: "biglietto")
        Task {
            if tipo != nil { await chiediNotifiche() }
            await programma()
        }
    }

    // MARK: - Ultimo mezzo per casa

    func impostaUltimoMezzo(_ scelta: SceltaUltimoMezzo) {
        ultimoMezzo = scelta
        memoria.set(CodificaUltimoMezzo.shared.scrivi(s: scelta), forKey: "ultimo_mezzo")
        Task { await programma() }
    }

    /** Cosa direbbe stasera, con quello che Palina sa adesso (per le Impostazioni). */
    func anteprimaUltimoMezzo() async -> String? {
        guard ultimoMezzo.pronto, let orario else { return nil }
        let testi = TestiUltimoMezzo.shared
        if let a = await avvisoUltimoMezzo() { return a.titolo + ". " + a.testo }
        return TragittiLocaliKt.conPartenzeProgrammate(orario: orario, adessoMs: adesso) ? testi.NIENTE_STASERA : testi.ORARIO_VECCHIO
    }

    private func avvisoUltimoMezzo() async -> AvvisoUltimoMezzo? {
        guard ultimoMezzo.pronto, let orario, let qui = PosizioneRicordata.conOra() else { return nil }
        // di mattina si prepara lo stesso: iOS potrebbe non svegliare piu' Palina prima di stasera
        return try? await UltimoMezzoKt.avvisoUltimoMezzo(
            orario: orario, scelta: ultimoMezzo, posizione: Punto(lat: qui.lat, lon: qui.lon), posizioneMs: qui.ms, adessoMs: adesso, presto: true
        )
    }

    // MARK: - Pioggia

    func impostaPioggia(_ si: Bool) {
        conPioggia = si
        OpzioniTragitti.shared.conPioggia = si
        memoria.set(si, forKey: "tragitti_pioggia")
    }

    // MARK: - Calendario

    /** Accendendolo si chiede il permesso del calendario. */
    func impostaCalendario(_ si: Bool) async {
        guard si else {
            conCalendario = false
            memoria.set(false, forKey: "calendario")
            salvaAppuntamenti([])
            await programma()
            return
        }
        let permesso = (try? await EKEventStore().requestFullAccessToEvents()) ?? false
        calendarioNegato = !permesso
        guard permesso else { return }
        conCalendario = true
        memoria.set(true, forKey: "calendario")
        await chiediNotifiche()
        await leggiCalendario()
    }

    /** Rilegge il calendario e ricalcola quando uscire. */
    func leggiCalendario() async {
        guard conCalendario, let orario else { return }
        let ora = adesso
        let trovati: [Appuntamento]
        if Prova.servizi {
            trovati = [Appuntamento(id: "prova", titolo: "Dentista", luogo: "Via Ottaviano 20, Roma", inizio: ora + 2 * 3_600_000, fine: ora + 3 * 3_600_000, tuttoIlGiorno: false)]
        } else {
            guard EKEventStore.authorizationStatus(for: .event) == .fullAccess else { return }
            trovati = Self.eventi(da: ora)
        }
        let qui = PosizioneRicordata.conOra()
        guard let partenze = try? await CalendarioKt.partenzeAppuntamenti(
            orario: orario, appuntamenti: trovati, posizione: qui.map { Punto(lat: $0.lat, lon: $0.lon) }, adessoMs: ora
        ) else { return }
        guard conCalendario else { return }
        salvaAppuntamenti(partenze)
        await programma()
    }

    private func salvaAppuntamenti(_ elenco: [PartenzaAppuntamento]) {
        appuntamenti = elenco
        memoria.set(CodificaAppuntamenti.shared.scrivi(elenco: elenco), forKey: "appuntamenti")
    }

    /** Gli eventi delle prossime ore: escono di qui solo quelli con un indirizzo (vedi Calendario.kt). */
    private static func eventi(da ora: Int64) -> [Appuntamento] {
        let archivio = EKEventStore()
        let inizio = Date(timeIntervalSince1970: Double(ora) / 1000)
        let fine = inizio.addingTimeInterval(Double(CalendarioKt.ORE_CALENDARIO) * 3600)
        return archivio.events(matching: archivio.predicateForEvents(withStart: inizio, end: fine, calendars: nil))
            .filter { e in e.status != .canceled && !(e.attendees?.contains { $0.isCurrentUser && $0.participantStatus == .declined } ?? false) }
            .map { e in
                let parte = Int64(e.startDate.timeIntervalSince1970 * 1000)
                return Appuntamento(
                    id: (e.calendarItemIdentifier) + "-\(parte)", titolo: e.title ?? "", luogo: e.location ?? "",
                    inizio: parte, fine: Int64(e.endDate.timeIntervalSince1970 * 1000), tuttoIlGiorno: e.isAllDay
                )
            }
    }

    // MARK: - Il tuo mese

    /** Spegnendolo si cancella quello che c'era. */
    func impostaContaMese(_ si: Bool) {
        contaMese = si
        memoria.set(si, forKey: "conta_mese")
        if !si {
            diario = [:]
            memoria.removeObject(forKey: "diario")
        }
    }

    private func scriviDiario(_ cambia: ([String: MeseDiario]) -> [String: MeseDiario]) {
        guard contaMese else { return }
        let nuovo = cambia(diario)
        guard nuovo != diario else { return }
        diario = nuovo
        memoria.set(CodificaDiario.shared.scrivi(d: nuovo), forKey: "diario")
    }

    func registraLinee(_ linee: [String]) { scriviDiario { DiarioKt.diarioConLinee(d: $0, linee: linee, adessoMs: adesso) } }
    func registraFermata(_ id: String) { scriviDiario { DiarioKt.diarioConFermata(d: $0, fermataId: id, adessoMs: adesso) } }
    func registraRicerca() { scriviDiario { DiarioKt.diarioConRicerca(d: $0, adessoMs: adesso) } }

    /** Un viaggio seguito con Avvisami e' finito ([json]: il seguimento salvato). */
    func registraViaggio(_ json: String?) {
        guard let s = SeguiKt.seguimentoDaJson(testo: json) else { return }
        scriviDiario { DiarioKt.diarioConViaggio(d: $0, s: s, adessoMs: adesso) }
    }

    // MARK: - Notifiche

    func chiediNotifiche() async {
        guard !Prova.servizi else { return }
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
    }

    private struct Voce {
        let cosa: String
        /** Cambia quando cambia la cosa da dire: una notifica gia' data non si ripete. */
        let chiave: String
        let alle: Int64
        let titolo: String
        let testo: String
        let apri: String
    }

    /** Ogni programmazione ha il suo numero: una piu' vecchia che finisce dopo non rimette le sue notifiche. */
    private var generazione = 0

    /** Toglie le notifiche gia' programmate e mette quelle con i dati di adesso. */
    func programma() async {
        generazione += 1
        let mia = generazione
        let ora = adesso
        var voci: [Voce] = []
        if let b = biglietto, b.valido(adessoMs: ora), let a = BigliettoKt.avvisoBiglietto(b: b, adessoMs: b.dal) {
            voci.append(Voce(cosa: BigliettoKt.ID_BIGLIETTO, chiave: String(b.dal), alle: a.quando, titolo: a.titolo, testo: a.testo, apri: "home"))
        }
        if conCalendario {
            for a in CalendarioKt.appuntamentiInVista(elenco: appuntamenti, adessoMs: ora) where a.avvisoAlle > 0 {
                voci.append(Voce(
                    cosa: TestiCalendario.shared.codice(id: a.id), chiave: String(a.inizio), alle: a.avvisoAlle,
                    titolo: a.avvisoTitolo, testo: a.avvisoTesto, apri: a.apri
                ))
            }
        }
        if let a = await avvisoUltimoMezzo() {
            voci.append(Voce(
                cosa: UltimoMezzoKt.ID_ULTIMO_MEZZO, chiave: UltimoMezzoKt.seraDi(adessoMs: ora), alle: a.quando,
                titolo: a.titolo, testo: a.testo, apri: a.apri
            ))
        }
        let centro = UNUserNotificationCenter.current()
        // senza il permesso niente diventa "gia' detto"
        let permesso = await centro.notificationSettings().authorizationStatus
        let inAttesa = await centro.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(Self.prefisso) }
        guard mia == generazione else { return }
        centro.removePendingNotificationRequests(withIdentifiers: inAttesa)
        guard permesso == .authorized || permesso == .provisional || permesso == .ephemeral else { return }
        var dette = memoria.dictionary(forKey: "servizi_dette") as? [String: String] ?? [:]
        for v in voci {
            // "chiave|quando": quella programmata prima e' gia' scattata
            if let prima = dette[v.cosa]?.split(separator: "|").map(String.init), prima.count == 2, prima[0] == v.chiave,
               let quando = Int64(prima[1]), quando <= ora { continue }
            let contenuto = UNMutableNotificationContent()
            contenuto.title = v.titolo
            contenuto.body = v.testo
            contenuto.sound = .default
            contenuto.interruptionLevel = .timeSensitive
            contenuto.userInfo = ["apri": v.apri]
            let tra = Double(v.alle - ora) / 1000
            let richiesta = UNNotificationRequest(
                identifier: Self.prefisso + v.cosa, content: contenuto,
                trigger: tra > 1 ? UNTimeIntervalNotificationTrigger(timeInterval: tra, repeats: false) : nil
            )
            centro.add(richiesta, withCompletionHandler: nil)
            dette[v.cosa] = "\(v.chiave)|\(max(v.alle, ora))"
        }
        // quelle di due giorni fa non servono piu'
        memoria.set(dette.filter { _, v in (Int64(v.split(separator: "|").last ?? "") ?? 0) > ora - 48 * 3_600_000 }, forKey: "servizi_dette")
    }

    // MARK: - Prove sul simulatore

    /** `-provaServizi YES`: un biglietto timbrato mezz'ora fa, un appuntamento, l'ultimo mezzo acceso e un mese di esempio. */
    private func prova() {
        let ora = adesso
        biglietto = BigliettoTimbrato(tipo: "BIT", dal: ora - 30 * 60_000)
        conCalendario = true
        ultimoMezzo = ultimoMezzo.conAttivo(si: true).conCasa(luogo: UltimoMezzoKt.casaQui(lat: 41.9075, lon: 12.4470))
        var d: [String: MeseDiario] = [:]
        for giorno in 0..<12 {
            let alle = ora - Int64(giorno) * 86_400_000
            d = DiarioKt.diarioConLinee(d: d, linee: giorno % 3 == 0 ? ["64", "MEA"] : giorno % 2 == 0 ? ["64", "492"] : ["64"], adessoMs: alle)
            d = DiarioKt.diarioConFermata(d: d, fermataId: giorno % 2 == 0 ? "70078" : "70100", adessoMs: alle)
            d = DiarioKt.diarioConRicerca(d: d, adessoMs: alle)
        }
        diario = d
    }
}
