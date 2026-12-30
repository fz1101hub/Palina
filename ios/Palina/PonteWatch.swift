import Foundation
import UIKit
import UserNotifications
import WatchConnectivity
import Motore

/**
 * Il collegamento con l'Apple Watch: quando l'orologio chiede il tabellone,
 * l'iPhone lo calcola con il motore (lo stesso calcolo che il telefono Android
 * fa per Wear OS) e glielo manda in JSON.
 */
@MainActor
final class PonteWatch: NSObject, WCSessionDelegate {
    static let condiviso = PonteWatch()

    private weak var archivio: Archivio?
    private weak var preferiti: Preferiti?
    private weak var posizione: Posizione?

    private var attivata = false

    // --- il viaggio al polso

    private let spedizione = SpedizionePolso()
    /** L'ultimo stato mandato: "Sono sveglio" lo rimanda senza la sveglia. */
    private var ultimoViaggio: StatoSegui?
    /** Il contesto e' uno solo: il tabellone e il viaggio insieme, se no uno cancella l'altro. */
    private var contesto: [String: Any] = [:]

    private func aggiornaContesto(_ chiave: String, _ valore: String) {
        contesto[chiave] = valore
        guard WCSession.isSupported(), WCSession.default.activationState == .activated, WCSession.default.isWatchAppInstalled else { return }
        try? WCSession.default.updateApplicationContext(contesto)
    }

    /** Il passo di adesso all'orologio (nil: finito), quando cambia o c'e' un avviso nuovo. */
    func viaggio(_ s: StatoSegui?, avvisi: [AvvisoOra]) {
        ultimoViaggio = s
        if let json = spedizione.aggiorna(s: s, avvisi: avvisi, adessoMs: Int64(Date().timeIntervalSince1970 * 1000)) { manda(json) }
    }

    /** "Sono sveglio" sull'iPhone: smette anche il polso. */
    func sveglio() {
        if let json = spedizione.sveglio(s: ultimoViaggio, adessoMs: Int64(Date().timeIntervalSince1970 * 1000)) { manda(json) }
    }

    private func manda(_ json: String) {
        aggiornaContesto("viaggio", json)
        // con l'app aperta sull'orologio arriva subito
        guard WCSession.isSupported(), WCSession.default.activationState == .activated, WCSession.default.isReachable else { return }
        WCSession.default.sendMessage(["viaggio": json], replyHandler: nil, errorHandler: nil)
    }

    /**
     * La sessione con l'orologio, all'avvio dell'app (anche quando iOS la apre in
     * sottofondo per una domanda dell'orologio, senza finestra).
     */
    func attiva() {
        guard !attivata, WCSession.isSupported() else { return }
        attivata = true
        WCSession.default.delegate = self
        WCSession.default.activate()
    }

    /** Con la finestra aperta: l'orario, le preferite e la posizione dell'app. */
    func avvia(archivio: Archivio, preferiti: Preferiti, posizione: Posizione) {
        self.archivio = archivio
        self.preferiti = preferiti
        self.posizione = posizione
        attiva()
    }

    /** Ad app in sottofondo (senza finestra): l'orario aperto qui, come per i widget. */
    private var orarioSfondo: Orario?
    private var preferitiSfondo: Preferiti?

    private func orarioPerOrologio() async -> Orario? {
        if let orario = archivio?.orario { return orario }
        if let orarioSfondo { return orarioSfondo }
        let aperto = await Task.detached(priority: .userInitiated) { Archivio.orarioPerSfondo() }.value
        orarioSfondo = aperto
        return aperto
    }

    /** Calcola il tabellone per l'orologio (JSON), o nil se l'orario non si apre. */
    func tabellone(richiesta: String) async -> String? {
        guard let orario = await orarioPerOrologio() else { return nil }
        let scelte = preferiti ?? preferitiSfondo ?? Preferiti()
        if preferiti == nil { preferitiSfondo = scelte }
        // senza finestra la posizione e' l'ultima ricordata per i widget
        let qui: (Double, Double)? = posizione?.recente.map { ($0.lat, $0.lon) } ?? PosizioneRicordata.leggi()
        // il tuo treno insieme al resto: se la fonte e' lenta si manda quello che si sapeva
        async let treni = MieiTreni.condivisi.guarda(orario: orario, attesaMs: 6_000)
        let motore = MotorePerWatch(orario: orario)
        let json = try? await motore.tabellone(
            preferiti: scelte.fermate,
            fissate: scelte.fissate,
            conPosizione: qui != nil,
            lat: qui?.0 ?? 0,
            lon: qui?.1 ?? 0,
            richiesta: richiesta,
            nomi: scelte.nomi,
            abitudini: UserDefaults.standard.string(forKey: "abitudini"),
            // la metro ferma, in cima al tabellone
            conAvvisi: AvvisiLinee.attive(orario: orario, preferiti: scelte, salvati: DatiWidgetIphone.condiviso.salvatiPerOrologio())
        )
        let voci = await treni
        return json.map { motore.conTrenoECasa(json: $0, treni: voci, casa: Servizi.condivisi.ultimoMezzo.casa?.haCoordinate == true) }
    }

    // MARK: "Portami a casa" dal polso

    /** I viaggi per casa da dov'e' l'iPhone (JSON). */
    func casa() async -> String? {
        let orario = await orarioPerOrologio()
        // la posizione di adesso se Palina e' aperta, se no l'ultima ricordata nell'ultima ora
        let viva = posizione?.recente
        let ricordata = PosizioneRicordata.conOra(entro: 3600)
        let qui = viva.map { Punto(lat: $0.lat, lon: $0.lon) } ?? ricordata.map { Punto(lat: $0.lat, lon: $0.lon) }
        let quando: Int64 = viva != nil ? 0 : (ricordata?.ms ?? 0)
        return try? await CasaAlPolso.shared.cerca(orario: orario, casa: Servizi.condivisi.ultimoMezzo.casa, qui: qui, quiMs: quando, adessoMs: Int64(Date().timeIntervalSince1970 * 1000))
    }

    /** Chi guida il viaggio, anche quando e' l'orologio ad aver svegliato Palina e non c'e' ancora una finestra. */
    private func guida() async -> Seguito? {
        let seguito = Seguito.condiviso
        if !seguito.pronto {
            guard let orario = await orarioPerOrologio() else { return nil }
            if !seguito.pronto { seguito.prepara(orario: orario) }
        }
        return seguito
    }

    /** Un messaggio dall'orologio va finito anche ad app chiusa: senza, iOS puo' fermare Palina a meta'. */
    private func finoInFondo(_ lavoro: () async -> Void) async {
        let compito = InSottofondo("orologio")
        await lavoro()
        compito.fine()
    }

    /**
     * Il viaggio scelto al polso. Con Palina chiusa i passi arrivano lo stesso (le notifiche si programmano
     * tutte subito); per i ritardi serve aprirla, e una notifica sull'iPhone lo dice.
     */
    private func guidaACasa(_ azione: String) async -> Bool {
        let adesso = Int64(Date().timeIntervalSince1970 * 1000)
        guard let json = CasaAlPolso.shared.viaggio(azione: azione, adessoMs: adesso) else { return false }
        guard let seguito = await guida(), await seguito.guida(json), let stato = seguito.stato else { return false }
        viaggio(stato, avvisi: [])
        if UIApplication.shared.applicationState != .active {
            let c = UNMutableNotificationContent()
            c.title = TestiCasaPolso.shared.TITOLO
            c.body = TestiCasaPolso.shared.APRI_TELEFONO
            c.userInfo = ["apri": "viaggio"]
            try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "casa-polso", content: c, trigger: nil))
        }
        return true
    }

    func partenze(richiesta: String) async -> String? {
        guard let orario = await orarioPerOrologio() else { return nil }
        return try? await MotorePerWatch(orario: orario).partenze(richiesta: richiesta)
    }

    func corsa(treno: String) async -> String? {
        guard let orario = await orarioPerOrologio() else { return nil }
        return try? await MotorePerWatch(orario: orario).corsa(treno: treno)
    }

    // MARK: WCSessionDelegate

    nonisolated func session(_ session: WCSession, activationDidCompleteWith activationState: WCSessionActivationState, error: Error?) {}
    nonisolated func sessionDidBecomeInactive(_ session: WCSession) {}
    nonisolated func sessionDidDeactivate(_ session: WCSession) { session.activate() }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        guard let azione = message["azioneViaggio"] as? String else { return }
        Task { @MainActor in
            await self.finoInFondo {
                if CasaAlPolso.shared.eAzione(azione: azione) {
                    _ = await self.guidaACasa(azione)
                } else {
                    await self.guida()?.dalPolso(azione)
                }
            }
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any], replyHandler: @escaping ([String: Any]) -> Void) {
        let richiesta = message["richiesta"] as? String
        let treno = message["treno"] as? String
        let partenze = message["partenze"] as? String
        let casa = message["casa"] as? String
        Task { @MainActor in
            if let casa {
                // "cerca", o "casa:0": il viaggio scelto (se non c'e' piu', quelli di adesso)
                if CasaAlPolso.shared.eAzione(azione: casa), await self.guidaACasa(casa) {
                    replyHandler(["partito": true])
                } else {
                    replyHandler(["casa": await self.casa() ?? ""])
                }
            } else if let treno {
                replyHandler(["corsa": await self.corsa(treno: treno) ?? ""])
            } else if let partenze {
                replyHandler(["partenze": await self.partenze(richiesta: partenze) ?? ""])
            } else {
                let json = await self.tabellone(richiesta: richiesta ?? "")
                replyHandler(["json": json ?? ""])
                // anche come contesto: l'orologio lo trova all'avvio, se era spento
                if let json { self.aggiornaContesto("json", json) }
            }
        }
    }
}

/** Il tempo chiesto a iOS per finire una cosa in sottofondo. Se non ne da' altro va detto che si e' finito, o chiude Palina. */
@MainActor
private final class InSottofondo {
    private var id = UIBackgroundTaskIdentifier.invalid

    init(_ nome: String) {
        id = UIApplication.shared.beginBackgroundTask(withName: nome) { [weak self] in
            MainActor.assumeIsolated { self?.fine() }
        }
    }

    func fine() {
        guard id != .invalid else { return }
        UIApplication.shared.endBackgroundTask(id)
        id = .invalid
    }
}
