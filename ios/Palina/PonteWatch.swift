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
        var lat = posizione?.lat
        var lon = posizione?.lon
        if lat == nil || lon == nil,
           let ricordata = UserDefaults.standard.string(forKey: "posizione_widget")?.split(separator: ",").compactMap({ Double($0) }),
           ricordata.count == 2 {
            lat = ricordata[0]
            lon = ricordata[1]
        }
        return try? await MotorePerWatch(orario: orario).tabellone(
            preferiti: scelte.fermate,
            fissate: scelte.fissate,
            conPosizione: lat != nil && lon != nil,
            lat: lat ?? 0,
            lon: lon ?? 0,
            richiesta: richiesta,
            nomi: scelte.nomi,
            abitudini: UserDefaults.standard.string(forKey: "abitudini")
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
                if let json { try? WCSession.default.updateApplicationContext(["json": json]) }
            }
        }
    }
}
