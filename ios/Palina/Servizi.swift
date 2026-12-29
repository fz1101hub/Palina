import CoreLocation
import EventKit
import Foundation
import UIKit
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
    /** L'abbonamento Metrebus, scritto da chi lo ha. */
    @Published private(set) var abbonamento: Abbonamento?
    /** La mappa dal vivo in Home: accesa, si puo' spegnere. */
    @Published private(set) var mappaDalVivo: Bool
    /** La modalita' semplice al posto della Home. */
    @Published private(set) var semplice: Bool
    /** Il volo salvato, e quando uscire per prenderlo. */
    @Published private(set) var volo: Volo?
    @Published private(set) var partenzaVolo: PartenzaAppuntamento?
    /** A che ora, e quanto prima, arrivano le notifiche. */
    @Published private(set) var orari: OrariNotifiche

    private let memoria = UserDefaults.standard
    private var orario: Orario?
    private nonisolated static let prefisso = "servizi:"

    private var adesso: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    private init() {
        ultimoMezzo = CodificaUltimoMezzo.shared.leggi(testo: memoria.string(forKey: "ultimo_mezzo"))
        biglietto = CodificaBiglietto.shared.leggi(testo: memoria.string(forKey: "biglietto"))
        conPioggia = memoria.object(forKey: "tragitti_pioggia") as? Bool ?? true
        conCalendario = memoria.bool(forKey: "calendario")
        appuntamenti = CodificaAppuntamenti.shared.leggi(testo: memoria.string(forKey: "appuntamenti"))
        contaMese = memoria.object(forKey: "conta_mese") as? Bool ?? true
        diario = CodificaDiario.shared.leggi(testo: memoria.string(forKey: "diario"))
        abbonamento = CodificaAbbonamento.shared.leggi(testo: memoria.string(forKey: "abbonamento"))
        mappaDalVivo = memoria.object(forKey: "mappa_dal_vivo") as? Bool ?? true
        semplice = memoria.bool(forKey: "semplice")
        volo = CodificaVolo.shared.leggi(testo: memoria.string(forKey: "volo"))
        partenzaVolo = CodificaAppuntamenti.shared.leggi(testo: memoria.string(forKey: "partenza_volo")).first
        orari = CodificaOrariNotifiche.shared.leggi(testo: memoria.string(forKey: "orari_notifiche"))
        if Prova.servizi { prova() }
        if Prova.abbonamento { abbonamento = AbbonamentoKt.conScadenza(a: Abbonamento(tipo: "anno", scade: ""), ms: adesso + 86_400_000) }
        if Prova.semplice {
            semplice = true
            ultimoMezzo = ultimoMezzo.conCasa(luogo: UltimoMezzoKt.casaQui(lat: 41.9075, lon: 12.4470))
        }
    }

    func prepara(orario: Orario) {
        self.orario = orario
    }

    /**
     * L'app si apre, si chiude o e' in sottofondo: prima le notifiche che si calcolano nel
     * telefono, poi il calendario, che chiede i tragitti alla rete e puo' non fare in tempo.
     */
    func aggiorna() async {
        await programma()
        await leggiVolo()
        await leggiCalendario()
    }

    private var lavoroUscendo = UIBackgroundTaskIdentifier.invalid

    /** Uscendo da Palina iOS la ferma dopo pochi secondi: si chiede il tempo di finire. */
    func aggiornaUscendo() {
        guard lavoroUscendo == .invalid else { return }
        lavoroUscendo = UIApplication.shared.beginBackgroundTask(withName: "servizi") {
            MainActor.assumeIsolated { Servizi.condivisi.finitoUscendo() }
        }
        Task {
            await aggiorna()
            // il buongiorno di domani, con quello che si sa adesso
            await Mattina.condivisa.programma(orario: orario)
            finitoUscendo()
        }
    }

    private func finitoUscendo() {
        guard lavoroUscendo != .invalid else { return }
        UIApplication.shared.endBackgroundTask(lavoroUscendo)
        lavoroUscendo = .invalid
    }

    /** Da dove si sono fatti gli ultimi conti con Palina aperta. */
    private var calcolatoDa: (posto: CLLocation, quando: Date)?

    /** Palina torna in primo piano: la prima posizione nuova rifa' i conti. */
    func tornata() { calcolatoDa = nil }

    /** Una posizione appena rilevata: si ricorda, e se ci si e' spostati si ricalcolano l'ultimo mezzo e gli appuntamenti. */
    func posizioneNuova(_ p: CLLocation) {
        guard abs(p.timestamp.timeIntervalSinceNow) < 120, p.horizontalAccuracy >= 0, p.horizontalAccuracy < 1000 else { return }
        PosizioneRicordata.salva(p.coordinate.latitude, p.coordinate.longitude, p.timestamp)
        guard orario != nil, ultimoMezzo.pronto || conCalendario || volo != nil else { return }
        if let c = calcolatoDa, c.posto.distance(from: p) < 500 || Date().timeIntervalSince(c.quando) < 5 * 60 { return }
        calcolatoDa = (p, Date())
        Task { await aggiorna() }
    }

    // MARK: - Stato della metro

    func aggiornaStatoMetro() async {
        guard let nuovo = try? await StatoMetroKt.statoFerroAdesso(orario: orario, adessoMs: adesso) else { return }
        statoMetro = nuovo
        // il widget, che non ha il motore
        GruppoWidget.memoria.set(CodificaStatoFerro.shared.scrivi(s: nuovo), forKey: GruppoWidget.chiaveMetro)
        WidgetCenter.shared.reloadTimelines(ofKind: "palina-metro")
    }

    /** Tornando in Palina: se quello che si vede e' di qualche minuto fa si rilegge subito. */
    func aggiornaStatoMetroSeVecchio() async {
        guard let s = statoMetro, adesso - s.calcolato > 3 * 60_000 else { return }
        await aggiornaStatoMetro()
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
        let casaCambiata = (ultimoMezzo.casa != nil) != (scelta.casa != nil)
        ultimoMezzo = scelta
        memoria.set(CodificaUltimoMezzo.shared.scrivi(s: scelta), forKey: "ultimo_mezzo")
        Task { await programma() }
        // "Portami a casa" tra le scorciatoie dell'icona
        if casaCambiata { Scorciatoie.daCapo() }
    }

    /** Cosa direbbe stasera, con quello che Palina sa adesso (per le Impostazioni). */
    func anteprimaUltimoMezzo() async -> String? {
        guard ultimoMezzo.pronto, let orario else { return nil }
        let testi = TestiUltimoMezzo.shared
        if let a = await avvisoUltimoMezzo() { return a.titolo + ". " + a.testo }
        let conPartenze = try? await TragittiLocaliKt.conPartenzeProgrammate(orario: orario, adessoMs: adesso)
        return conPartenze?.boolValue == false ? testi.ORARIO_VECCHIO : testi.NIENTE_STASERA
    }

    private func avvisoUltimoMezzo() async -> AvvisoUltimoMezzo? {
        guard ultimoMezzo.pronto, let orario, let qui = PosizioneRicordata.conOra(entro: 8 * 3600) else { return nil }
        // di mattina si prepara lo stesso: iOS potrebbe non svegliare piu' Palina prima di stasera
        return try? await UltimoMezzoKt.avvisoUltimoMezzo(
            orario: orario, scelta: ultimoMezzo, posizione: Punto(lat: qui.lat, lon: qui.lon), posizioneMs: qui.ms, adessoMs: adesso, presto: true
        )
    }

    // MARK: - A che ora arrivano le notifiche

    /** [voce] di OrariNotifiche: minuti dalla mezzanotte, minuti prima o giorni prima. */
    func impostaOrari(_ voce: String, _ valore: Int32) {
        orari = orari.con(voce: voce, valore: valore)
        memoria.set(CodificaOrariNotifiche.shared.scrivi(o: orari), forKey: "orari_notifiche")
        Task {
            if voce == OrariNotifiche.companion.BLOCCO { await Mattina.condivisa.programmaBlocchi() } else { await programma() }
        }
    }

    // MARK: - Abbonamento, mappa dal vivo, modalita' semplice

    func impostaAbbonamento(_ a: Abbonamento?) {
        abbonamento = a
        memoria.set(CodificaAbbonamento.shared.scrivi(a: a), forKey: "abbonamento")
        Task { await programma() }
    }

    func impostaMappaDalVivo(_ si: Bool) {
        mappaDalVivo = si
        memoria.set(si, forKey: "mappa_dal_vivo")
    }

    func impostaSemplice(_ si: Bool) {
        semplice = si
        memoria.set(si, forKey: "semplice")
    }

    // MARK: - Il volo

    private var ultimoVolo: Int64 = 0

    /** Il volo da non perdere (nil: si toglie). */
    func salvaVolo(_ v: Volo?) {
        volo = v
        memoria.set(CodificaVolo.shared.scrivi(v: v), forKey: "volo")
        salvaPartenzaVolo(nil)
        Task {
            if v != nil { await chiediNotifiche() }
            await leggiVolo(subito: true)
            await programma()
        }
    }

    private func salvaPartenzaVolo(_ p: PartenzaAppuntamento?) {
        partenzaVolo = p
        memoria.set(CodificaAppuntamenti.shared.scrivi(elenco: p.map { [$0] } ?? []), forKey: "partenza_volo")
    }

    /** Quando uscire per il volo salvato: ogni ora nel giorno del volo, ogni sei prima. Dopo il decollo si toglie da solo. */
    func leggiVolo(subito: Bool = false) async {
        guard let v = volo else { return }
        let ora = adesso
        if v.decollo < ora {
            volo = nil
            memoria.removeObject(forKey: "volo")
            salvaPartenzaVolo(nil)
            await programma()
            return
        }
        guard let orario else { return }
        let ogni: Int64 = v.decollo - ora < 24 * 3_600_000 ? 3_600_000 : 6 * 3_600_000
        guard subito || ora - ultimoVolo >= ogni else { return }
        let qui = PosizioneRicordata.conOra(entro: Double(CalendarioKt.POSIZIONE_APPUNTAMENTI_MS) / 1000)
        let p = try? await VoloKt.partenzaPerVolo(orario: orario, v: v, qui: qui.map { Punto(lat: $0.lat, lon: $0.lon) }, adessoMs: ora, prima: partenzaVolo)
        // tolto o cambiato intanto
        guard volo == v, !Task.isCancelled else { return }
        ultimoVolo = ora
        salvaPartenzaVolo(p)
        await programma()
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
            calendarioNegato = false
            ultimaLettura = nil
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

    /** Ogni lettura ha il suo numero: una piu' vecchia che finisce dopo non rimette i suoi appuntamenti. */
    private var letture = 0
    /** Il calendario riletto da poco, uguale e dallo stesso posto, non si ricalcola: ogni volta sono richieste a Transitous. */
    private var ultimaLettura: (quando: Int64, trovati: [Appuntamento], qui: CLLocation?)?

    /** Rilegge il calendario e ricalcola quando uscire. */
    func leggiCalendario() async {
        guard conCalendario else { return }
        if !Prova.servizi {
            calendarioNegato = EKEventStore.authorizationStatus(for: .event) != .fullAccess
            if calendarioNegato {
                // il permesso tolto dalle Impostazioni dell'iPhone: niente deve restare
                ultimaLettura = nil
                guard !appuntamenti.isEmpty else { return }
                salvaAppuntamenti([])
                await programma()
                return
            }
        }
        guard let orario else { return }
        letture += 1
        let mia = letture
        let ora = adesso
        let trovati: [Appuntamento]
        if Prova.servizi {
            trovati = [Appuntamento(id: "prova", titolo: "Dentista", luogo: "Via Ottaviano 20, Roma", inizio: ora + 2 * 3_600_000, fine: ora + 3 * 3_600_000, tuttoIlGiorno: false, lat: .nan, lon: .nan)]
        } else {
            trovati = Self.eventi(da: ora)
        }
        let qui = PosizioneRicordata.conOra(entro: Double(CalendarioKt.POSIZIONE_APPUNTAMENTI_MS) / 1000)
        let posto = qui.map { CLLocation(latitude: $0.lat, longitude: $0.lon) }
        if let u = ultimaLettura, u.trovati == trovati, ora - u.quando < 10 * 60_000 {
            if u.qui == nil, posto == nil { return }
            if let a = u.qui, let b = posto, a.distance(from: b) < 250 { return }
        }
        guard let partenze = try? await CalendarioKt.partenzeAppuntamenti(
            orario: orario, appuntamenti: trovati, posizione: qui.map { Punto(lat: $0.lat, lon: $0.lon) }, adessoMs: ora, prima: appuntamenti
        ) else { return }
        guard conCalendario, mia == letture else { return }
        ultimaLettura = (ora, trovati, posto)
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
                // il posto scelto sulla mappa ha gia' le coordinate: non serve cercare l'indirizzo
                let posto = e.structuredLocation?.geoLocation?.coordinate
                return Appuntamento(
                    id: (e.calendarItemIdentifier) + "-\(parte)", titolo: e.title ?? "", luogo: e.location ?? "",
                    inizio: parte, fine: Int64(e.endDate.timeIntervalSince1970 * 1000), tuttoIlGiorno: e.isAllDay,
                    lat: posto?.latitude ?? .nan, lon: posto?.longitude ?? .nan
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
        scriviDiario { DiarioKt.diarioDaSalvato(d: $0, json: json, adessoMs: adesso) }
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
        /** Quando la notifica gia' arrivata non serve piu'. */
        let scade: Int64
    }

    /** Ogni programmazione ha il suo numero: una piu' vecchia che finisce dopo non rimette le sue notifiche. */
    private var generazione = 0

    /** Rimette le notifiche con i dati di adesso: subito biglietto e appuntamenti, poi l'ultimo mezzo, che va calcolato. */
    func programma() async {
        generazione += 1
        let mia = generazione
        let ora = adesso
        var voci: [Voce] = []
        if let b = biglietto, b.valido(adessoMs: ora), let a = BigliettoKt.avvisoBiglietto(b: b, adessoMs: b.dal, minuti: orari.biglietto) {
            voci.append(Voce(cosa: BigliettoKt.ID_BIGLIETTO, chiave: String(b.dal), alle: a.quando, titolo: a.titolo, testo: a.testo, apri: "home", scade: b.scade))
        }
        // l'abbonamento: qualche giorno prima e l'ultimo giorno, all'ora scelta (vale fino a mezzanotte)
        for a in AbbonamentoKt.avvisiAbbonamento(a: abbonamento, orari: orari) where a.fino > ora {
            voci.append(Voce(
                cosa: "\(AbbonamentoKt.ID_ABBONAMENTO)-g\(a.giorniPrima)", chiave: abbonamento?.scade ?? "", alle: a.quando,
                titolo: a.titolo, testo: a.testo, apri: "home", scade: a.fino
            ))
        }
        let daSeguire = (conCalendario ? appuntamenti : []) + (partenzaVolo.map { [$0] } ?? [])
        if !daSeguire.isEmpty {
            for a in CalendarioKt.appuntamentiInVista(elenco: daSeguire, adessoMs: ora) where a.avvisoAlle > 0 {
                voci.append(Voce(
                    cosa: TestiCalendario.shared.codice(id: a.id), chiave: String(a.inizio), alle: a.quandoAvvisare(orari: orari),
                    titolo: a.avvisoTitolo, testo: a.avvisoTesto, apri: a.apri, scade: a.inizio
                ))
            }
        }
        await metti(voci, mia) { $0 != UltimoMezzoKt.ID_ULTIMO_MEZZO }
        let avviso = await avvisoUltimoMezzo()
        // non si e' potuto calcolare (iOS ha fermato Palina, o l'orario non e' ancora aperto): resta quello di prima
        guard !Task.isCancelled, orario != nil || !ultimoMezzo.pronto else { return }
        await metti(avviso.map { a in
            // la sera della notifica, non di adesso: preparata alle quattro del mattino e' gia' quella dopo
            [Voce(
                cosa: UltimoMezzoKt.ID_ULTIMO_MEZZO, chiave: UltimoMezzoKt.seraDi(adessoMs: a.quando), alle: a.quando,
                titolo: a.titolo, testo: a.testo, apri: a.apri, scade: a.esci + 10 * 60_000
            )]
        } ?? [], mia) { $0 == UltimoMezzoKt.ID_ULTIMO_MEZZO }
    }

    /** Programma [voci] e toglie le altre tra quelle [mie], in attesa o gia' arrivate e non piu' vere. */
    private func metti(_ voci: [Voce], _ mia: Int, mie: (String) -> Bool) async {
        let centro = UNUserNotificationCenter.current()
        // senza il permesso niente diventa "gia' detto"
        let permesso = await centro.notificationSettings().authorizationStatus
        let ora = adesso
        let inAttesa = await centro.pendingNotificationRequests().map(\.identifier).compactMap(Self.cosa).filter(mie)
        let arrivate = await centro.deliveredNotifications().map(\.request)
        guard mia == generazione else { return }
        centro.togliInAttesa(inAttesa.map { Self.prefisso + $0 })
        var dette = memoria.dictionary(forKey: "servizi_dette") as? [String: String] ?? [:]
        // quelle in attesa non sono ancora scattate: togliendole non sono "gia' dette"
        for cosa in inAttesa { dette[cosa] = nil }
        // quelle arrivate che non valgono piu': biglietto tolto, appuntamento spostato, ora passata
        centro.removeDeliveredNotifications(withIdentifiers: arrivate.filter { r in
            guard let cosa = Self.cosa(r.identifier), mie(cosa) else { return false }
            if let scade = r.content.userInfo["scade"] as? Int64, scade <= ora { return true }
            if cosa == UltimoMezzoKt.ID_ULTIMO_MEZZO { return !ultimoMezzo.pronto }
            return !voci.contains { $0.cosa == cosa && $0.chiave == r.content.userInfo["chiave"] as? String }
        }.map(\.identifier))
        // quelle di due giorni fa non servono piu'
        defer { memoria.set(dette.filter { _, v in (Int64(v.split(separator: "|").last ?? "") ?? 0) > ora - 48 * 3_600_000 }, forKey: "servizi_dette") }
        guard permesso == .authorized || permesso == .provisional || permesso == .ephemeral else { return }
        for v in voci {
            // "chiave|quando": quella programmata prima e' gia' scattata
            if let prima = dette[v.cosa]?.split(separator: "|").map(String.init), prima.count == 2, prima[0] == v.chiave,
               let quando = Int64(prima[1]), quando <= ora { continue }
            let contenuto = UNMutableNotificationContent()
            contenuto.title = v.titolo
            contenuto.body = v.testo
            contenuto.sound = .default
            contenuto.interruptionLevel = .timeSensitive
            contenuto.userInfo = ["apri": v.apri, "chiave": v.chiave, "scade": v.scade]
            let tra = Double(v.alle - ora) / 1000
            let richiesta = UNNotificationRequest(
                identifier: Self.prefisso + v.cosa, content: contenuto,
                trigger: tra > 1 ? UNTimeIntervalNotificationTrigger(timeInterval: tra, repeats: false) : nil
            )
            centro.add(richiesta, withCompletionHandler: nil)
            Storico.condiviso.segna([richiesta])
            dette[v.cosa] = "\(v.chiave)|\(max(v.alle, ora))"
        }
    }

    /** "servizi:biglietto" -> "biglietto"; nil se la notifica non e' di qui. */
    private nonisolated static func cosa(_ codice: String) -> String? {
        codice.hasPrefix(prefisso) ? String(codice.dropFirst(prefisso.count)) : nil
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
