import Foundation
import UserNotifications
import Motore

/**
 * I promemoria ricorrenti ("nei giorni feriali alle 8:10, il 64 a Lavoro"),
 * salvati come su Android (stesso JSON, dal motore). L'iPhone non puo' chiedere
 * i tempi all'ora del promemoria: le notifiche si preparano prima (con l'orario
 * per la prima, quando si sa) e si riprogrammano a ogni apertura.
 */
@MainActor
final class Promemorie: ObservableObject {
    static let condivisi = Promemorie()

    @Published private(set) var elenco: [Promemoria] = []
    private let memoria = UserDefaults.standard
    private var orario: Orario?
    private var preferiti: Preferiti?
    private var salvati: Salvati?
    nonisolated static let categoria = "promemoria"
    private static let prefisso = "promemoria:"

    init() {
        elenco = CodificaPromemoria.shared.leggi(json: memoria.string(forKey: "promemoria"))
        // promemoria arrivati da un altro dispositivo, da un file o da una copia
        NotificationCenter.default.addObserver(forName: .datiUtenteCambiati, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in
                guard let self else { return }
                self.elenco = CodificaPromemoria.shared.leggi(json: self.memoria.string(forKey: "promemoria"))
                await self.programma()
            }
        }
    }

    /** I promemoria sono su tutti i dispositivi: suonano solo dove l'utente lo ha scelto (la scelta resta qui). */
    var suonanoQui: Bool {
        get { memoria.object(forKey: "promemoria_qui") as? Bool ?? true }
        set {
            memoria.set(newValue, forKey: "promemoria_qui")
            objectWillChange.send()
            Task { await programma() }
        }
    }

    func prepara(orario: Orario, preferiti: Preferiti, salvati: Salvati) {
        self.orario = orario
        self.preferiti = preferiti
        self.salvati = salvati
    }

    func salva(_ p: Promemoria) {
        scrivi(PromemoriaKt.conPromemoria(elenco: elenco, p: p))
    }

    func togli(_ id: String) {
        scrivi(PromemoriaKt.senzaPromemoria(elenco: elenco, id: id))
    }

    /** Tolto un tragitto salvato, se ne vanno i suoi promemoria (e le notifiche gia' programmate). */
    func togliDelTragitto(_ id: String) {
        let restano = PromemoriaKt.senzaPromemoriaDelTragitto(elenco: elenco, tragittoId: id)
        if restano.count != elenco.count { scrivi(restano) }
    }

    private func scrivi(_ nuovi: [Promemoria]) {
        elenco = nuovi
        memoria.set(CodificaPromemoria.shared.scrivi(elenco: nuovi), forKey: "promemoria")
        Task { await programma() }
        Sincronia.condivisa.cambiati()
    }

    /** Ogni programmazione ha il suo numero: una piu' vecchia che finisce dopo non rimette le sue notifiche. */
    private var generazione = 0
    /** L'ultima programmazione (per riprogrammare tornando nell'app al massimo ogni tanto). */
    private(set) var programmatoAlle = Date.distantPast

    /** Toglie le notifiche dei promemoria gia' programmate e mette quelle nuove. */
    func programma() async {
        guard let orario, let salvati else { return }
        generazione += 1
        let mia = generazione
        programmatoAlle = Date()
        let centro = UNUserNotificationCenter.current()
        // prima si calcola (con la rete), poi si toglie e si mette tutto insieme, senza attese in mezzo
        let qui = suonanoQui ? elenco : []
        let notifiche = qui.isEmpty ? [] : ((try? await PromemoriaKt.notifichePromemoria(
            elenco: qui, orario: orario, nomi: preferiti?.nomi ?? [:], salvati: salvati.elenco,
            adessoMs: Int64(Date().timeIntervalSince1970 * 1000), massimo: 48
        )) ?? [])
        // nel frattempo e' cambiato l'elenco (o e' partita un'altra programmazione): vale quella
        guard mia == generazione else { return }
        let vecchie = await centro.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(Self.prefisso) }
        let consentite = await centro.consentite()
        guard mia == generazione else { return }
        centro.togliInAttesa(vecchie)
        var messe: [UNNotificationRequest] = []
        for n in notifiche {
            let contenuto = UNMutableNotificationContent()
            contenuto.title = n.titolo
            contenuto.body = n.testo
            contenuto.sound = .default
            contenuto.interruptionLevel = .timeSensitive
            contenuto.categoryIdentifier = n.avvisami.isEmpty ? "" : Self.categoria
            contenuto.userInfo = ["apri": n.apri, "avvisami": n.avvisami]
            let tra = Double(n.alleMs) / 1000 - Date().timeIntervalSince1970
            guard tra > 1 else { continue }
            let richiesta = UNNotificationRequest(
                identifier: Self.prefisso + n.id,
                content: contenuto,
                trigger: UNTimeIntervalNotificationTrigger(timeInterval: tra, repeats: false)
            )
            centro.add(richiesta, withCompletionHandler: nil)
            messe.append(richiesta)
        }
        if consentite { Storico.condiviso.segna(messe) }
    }

    /** Il pulsante "Avvisami" sulla notifica del promemoria (apre Palina). */
    nonisolated static func registraCategoria() {
        let avvisami = UNNotificationAction(identifier: "avvisami", title: tx("Avvisami"), options: [.foreground])
        let categoria = UNNotificationCategory(identifier: categoria, actions: [avvisami], intentIdentifiers: [])
        // il buongiorno si spegne anche dalla notifica
        let spegni = UNNotificationAction(identifier: Mattina.spegni, title: TestiBuongiorno.shared.SPEGNI, options: [])
        let buongiorno = UNNotificationCategory(identifier: Mattina.categoria, actions: [spegni], intentIdentifiers: [])
        UNUserNotificationCenter.current().setNotificationCategories([categoria, buongiorno])
    }

    /** Le voci per le Impostazioni. */
    func voci() -> [VocePromemoria] {
        PromemoriaKt.vociPromemoria(elenco: elenco, orario: orario, nomi: preferiti?.nomi ?? [:], salvati: salvati?.elenco ?? [])
    }

    func titolo(_ p: Promemoria) -> String {
        let nome = preferiti?.nome(p.fermataId) ?? (p.perLinea ? orario?.fermata(id: p.fermataId)?.nome : nil)
        return PromemoriaKt.titoloPromemoria(p: p, nomeFermata: nome, salvati: salvati?.elenco ?? [])
    }
}

/**
 * Di cosa avvisare (Impostazioni e campanella di una linea) e le linee usate di
 * recente: restano su questo iPhone. Regole e testi nel motore (SceltaAvvisi.kt).
 */
@MainActor
final class ScelteAvvisi: ObservableObject {
    static let condivise = ScelteAvvisi()

    @Published private(set) var scelta: SceltaAvvisi
    /** Quando si sono usate le linee, come testo del motore. */
    @Published private(set) var usate: String?

    private let memoria = UserDefaults.standard

    private init() {
        // "avvisi_linee" era l'unico interruttore fino alla 0.33
        scelta = CodificaSceltaAvvisi.shared.leggi(
            json: memoria.string(forKey: "avvisi_scelte"),
            avvisiLinee: memoria.object(forKey: "avvisi_linee") as? Bool ?? true
        )
        usate = memoria.string(forKey: "linee_usate")
        // prove sul simulatore: tutta la metro accesa e la Metro A ferma
        if Prova.avvisi {
            Infomobilita.shared.prova(fase: 1, adessoMs: Int64(Date().timeIntervalSince1970 * 1000))
            scelta = scelta.conVoce(chiave: "metro", accesa: true).conVoce(chiave: "orari", accesa: true)
        }
    }

    func imposta(_ nuova: SceltaAvvisi) {
        scelta = nuova
        memoria.set(CodificaSceltaAvvisi.shared.scrivi(s: nuova), forKey: "avvisi_scelte")
    }

    /** Si sono aperte, seguite o prese le [linee]: si ricordano le ultime 4 settimane, se servono per gli avvisi. */
    func registra(_ linee: [String]) {
        Servizi.condivisi.registraLinee(linee)
        let nuove = SceltaAvvisiKt.conUsoLineeTesto(testo: usate, linee: linee, adessoMs: Int64(Date().timeIntervalSince1970 * 1000))
        guard nuove != usate else { return }
        usate = nuove
        memoria.set(nuove, forKey: "linee_usate")
    }

    var frequenti: Set<String> {
        SceltaAvvisiKt.lineeFrequentiTesto(testo: usate, adessoMs: Int64(Date().timeIntervalSince1970 * 1000))
    }
}

/**
 * Gli avvisi di servizio: in sottofondo (quando iOS lo permette) e a ogni
 * apertura si guarda se la metro, le ferrovie o i tram che ti interessano si
 * fermano o riprendono; ogni due ore le deviazioni dei bus e gli scioperi. Come
 * su Android.
 */
@MainActor
enum AvvisiLinee {
    private static var inCorso = false
    private static var ultimoControllo = Date.distantPast
    private static var ultimaScelta: SceltaAvvisi?

    /** Le linee fissate, dei tragitti salvati e dei promemoria, e le fermate preferite. */
    static func leMie(orario: Orario?, preferiti: Preferiti, salvati: Salvati, promemorie: Promemorie) -> LeTueLinee {
        AvvisiPerTeKt.leTueLinee(
            orario: orario, preferiti: preferiti.fermate, fissate: preferiti.fissate,
            partenze: Array(partenzeNote(salvati).values), promemoria: promemorie.elenco
        )
    }

    /** Le linee di cui arrivano gli avvisi, con le scelte di adesso. */
    static func attive(orario: Orario?, preferiti: Preferiti, salvati: Salvati) -> Set<String> {
        let scelte = ScelteAvvisi.condivise
        return SceltaAvvisiKt.lineeConAvvisi(
            s: scelte.scelta,
            tue: leMie(orario: orario, preferiti: preferiti, salvati: salvati, promemorie: Promemorie.condivisi),
            frequenti: scelte.frequenti
        ).linee
    }

    /** Aprendo l'app o cambiando le scelte: al massimo ogni cinque minuti con le stesse scelte. */
    static func subito(orario: Orario, preferiti: Preferiti, salvati: Salvati, promemorie: Promemorie) async {
        let scelta = ScelteAvvisi.condivise.scelta
        if scelta == ultimaScelta, Date().timeIntervalSince(ultimoControllo) < 5 * 60 { return }
        await controlla(orario: orario, preferiti: preferiti, salvati: salvati, promemorie: promemorie)
    }

    static func controlla(orario: Orario, preferiti: Preferiti, salvati: Salvati, promemorie: Promemorie) async {
        guard !inCorso else { return }
        inCorso = true
        defer { inCorso = false }
        // le scelte possono cambiare mentre si controlla: si rifa' con quelle nuove
        var scelta: SceltaAvvisi
        repeat {
            scelta = ScelteAvvisi.condivise.scelta
            await giro(scelta, orario: orario, preferiti: preferiti, salvati: salvati, promemorie: promemorie)
        } while ScelteAvvisi.condivise.scelta != scelta && !Task.isCancelled
    }

    private static func giro(_ scelta: SceltaAvvisi, orario: Orario, preferiti: Preferiti, salvati: Salvati, promemorie: Promemorie) async {
        guard scelta.attiva else {
            togliProgrammati()
            return
        }
        if !scelta.scioperi, !scelta.domani { togliProgrammati() }
        // senza il permesso per le notifiche non si legge niente (e niente diventa "gia' visto"):
        // gli avvisi arriveranno quando il permesso c'e', come su Android
        let permesso = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
        guard permesso == .authorized || permesso == .provisional || permesso == .ephemeral else { return }
        ultimaScelta = scelta
        ultimoControllo = Date()
        let memoria = UserDefaults.standard
        let adesso = Int64(Date().timeIntervalSince1970 * 1000)
        let tue = leMie(orario: orario, preferiti: preferiti, salvati: salvati, promemorie: promemorie)
        let frequenti = ScelteAvvisi.condivise.frequenti
        // quelli programmati la cui ora e' passata sono gia' arrivati
        let programmati = CodificaProgrammati.shared.leggi(testo: memoria.string(forKey: "avvisi_programmati"))
        var visti = CodificaVisti.shared.leggi(json: memoria.string(forKey: "avvisi_visti"))
        if programmati.contains(where: { $0.alleMs <= adesso }) {
            visti = AvvisiPerTeKt.conProgrammati(visti: visti, programmati: programmati, adessoMs: adesso)
            if let visti { memoria.set(CodificaVisti.shared.scrivi(visti: visti), forKey: "avvisi_visti") }
            memoria.set(CodificaProgrammati.shared.scrivi(elenco: programmati.filter { $0.alleMs > adesso }), forKey: "avvisi_programmati")
        }
        let esito = try? await AvvisiPerTeKt.controllaAvvisi(
            orario: orario, scelta: scelta, tue: tue, frequenti: frequenti, nomiFermate: preferiti.nomi, visti: visti,
            ultimoCompletoMs: Int64(memoria.double(forKey: "avvisi_feed_ms")), adessoMs: adesso
        )
        if let esito {
            memoria.set(CodificaVisti.shared.scrivi(visti: esito.visti), forKey: "avvisi_visti")
            if esito.completo { memoria.set(Double(adesso), forKey: "avvisi_feed_ms") }
            for n in esito.notifiche { await mostra(n, suona: true) }
        }
        await programmaAllOra(scelta, orario: orario, tue: tue, frequenti: frequenti, visti: esito?.visti ?? visti, letto: esito?.completo == true)
        // la metro di un tragitto salvato e' ferma: poco dopo, nella stessa notifica (senza
        // suonare di nuovo), anche come andarci lo stesso
        guard let esito, !esito.notifiche.allSatisfy({ $0.chiuse.isEmpty }) else { return }
        guard let conPiani = try? await PianoBKt.conPianiB(
            notifiche: esito.notifiche, orario: orario, salvati: salvati.elenco,
            partenze: partenzeNote(salvati), posizione: qui()
        ) else { return }
        for n in conPiani where !esito.notifiche.contains(n) { await mostra(n, suona: false) }
    }

    /**
     * Gli scioperi e gli avvisi per domani, all'ora scelta. L'iPhone non sveglia Palina a un'ora
     * precisa: le notifiche si preparano prima, con quello che si sa, e si rifanno ogni due ore
     * ([letto]: il feed e' appena stato letto) o quando cambiano le scelte.
     */
    private static func programmaAllOra(_ scelta: SceltaAvvisi, orario: Orario, tue: LeTueLinee, frequenti: Set<String>, visti: Set<String>?, letto: Bool) async {
        guard scelta.scioperi || scelta.domani else { return }
        let memoria = UserDefaults.standard
        let adesso = Int64(Date().timeIntervalSince1970 * 1000)
        let per = CodificaSceltaAvvisi.shared.scrivi(s: scelta)
        let vecchi = adesso - Int64(memoria.double(forKey: "avvisi_programmati_ms")) > 110 * 60_000
        guard letto || vecchi || memoria.string(forKey: "avvisi_programmati_per") != per else { return }
        // niente rete: restano quelli di prima, ma non a un'ora che non e' piu' quella scelta
        guard let pronti = try? await AvvisiPerTeKt.avvisiProgrammati(orario: orario, scelta: scelta, tue: tue, frequenti: frequenti, visti: visti, adessoMs: adesso) else {
            if memoria.string(forKey: "avvisi_programmati_per") != per { togliProgrammati() }
            return
        }
        // quelli arrivati proprio adesso restano: il prossimo giro li segna come gia' detti
        var messi = togliProgrammati()
        for p in pronti {
            let tra = Double(p.alleMs) / 1000 - Date().timeIntervalSince1970
            guard tra > 1 else { continue }
            let richiesta = UNNotificationRequest(
                identifier: p.notifica.id, content: contenuto(p.notifica, suona: true),
                trigger: UNTimeIntervalNotificationTrigger(timeInterval: tra, repeats: false)
            )
            if await UNUserNotificationCenter.current().metti(richiesta) { messi.append(p) }
        }
        memoria.set(CodificaProgrammati.shared.scrivi(elenco: messi), forKey: "avvisi_programmati")
        memoria.set(Double(adesso), forKey: "avvisi_programmati_ms")
        memoria.set(per, forKey: "avvisi_programmati_per")
    }

    /** Via quelli non ancora arrivati; restano (e sono il risultato) quelli la cui ora e' gia' passata. */
    @discardableResult
    private static func togliProgrammati() -> [AvvisoProgrammato] {
        let memoria = UserDefaults.standard
        let elenco = CodificaProgrammati.shared.leggi(testo: memoria.string(forKey: "avvisi_programmati"))
        guard !elenco.isEmpty else { return [] }
        let ora = Int64(Date().timeIntervalSince1970 * 1000)
        let arrivati = elenco.filter { $0.alleMs <= ora }
        UNUserNotificationCenter.current().togliInAttesa(elenco.filter { $0.alleMs > ora }.map { $0.notifica.id })
        memoria.set(CodificaProgrammati.shared.scrivi(elenco: arrivati), forKey: "avvisi_programmati")
        memoria.removeObject(forKey: "avvisi_programmati_per")
        return arrivati
    }

    /** Le ultime partenze dei tragitti salvati: in memoria, o quelle salvate per i widget. */
    static func partenzeNote(_ salvati: Salvati) -> [String: PartenzeTragitto] {
        if !salvati.partenze.isEmpty { return salvati.partenze }
        return CodificaWidget.shared.leggi(json: UserDefaults.standard.string(forKey: "dati_widget"))?.partenze ?? [:]
    }

    /** L'ultima posizione nota, per i tragitti che partono da qui. */
    static func qui() -> Punto? {
        let p = PosizioneRicordata.leggi()
        return PianoBKt.puntoOppureNiente(c: p != nil, lat: p?.0 ?? 0, lon: p?.1 ?? 0)
    }

    private static func contenuto(_ n: NotificaAvviso, suona: Bool) -> UNMutableNotificationContent {
        let contenuto = UNMutableNotificationContent()
        contenuto.title = n.titolo
        contenuto.body = n.testo
        contenuto.sound = suona ? .default : nil
        if !suona { contenuto.interruptionLevel = .passive }
        contenuto.userInfo = ["apri": n.apri]
        return contenuto
    }

    private static func mostra(_ n: NotificaAvviso, suona: Bool) async {
        // con lo stesso codice "servizio ripreso" prende il posto di "servizio interrotto"
        let richiesta = UNNotificationRequest(identifier: n.id, content: contenuto(n, suona: suona), trigger: nil)
        // il piano B arriva poco dopo, nella stessa notifica: nello storico e' una sola
        await UNUserNotificationCenter.current().metti(richiesta, aggiorna: !suona)
    }
}
