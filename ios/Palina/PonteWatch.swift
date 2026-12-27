import Foundation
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

    /** Un pulsante del viaggio toccato sull'orologio. */
    var azioneViaggio: (@MainActor (String) -> Void)?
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
        return try? await MotorePerWatch(orario: orario).tabellone(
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
        Task { @MainActor in self.azioneViaggio?(azione) }
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any], replyHandler: @escaping ([String: Any]) -> Void) {
        let richiesta = message["richiesta"] as? String
        let treno = message["treno"] as? String
        let partenze = message["partenze"] as? String
        Task { @MainActor in
            if let treno {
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
