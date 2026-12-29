import Foundation
import WatchConnectivity
import WatchKit
import WidgetKit
import Motore

/**
 * L'ultimo tabellone ricevuto dall'iPhone (salvato, cosi' si vede subito
 * all'avvio) e le richieste di aggiornamento, al massimo ogni 20 secondi.
 */
@MainActor
final class ArchivioWatch: NSObject, ObservableObject, WCSessionDelegate {
    @Published private(set) var stato: StatoWatch?
    @Published private(set) var irraggiungibile = false
    /** Il viaggio in corso sull'iPhone ("Guidami", "Avvisami"). */
    @Published private(set) var viaggio: ViaggioPolso?
    private var vibrazione: Task<Void, Never>?

    private let motore = MotoreWatch()
    private let memoria = UserDefaults.standard
    private var ultimaRichiesta = Date.distantPast

    override init() {
        super.init()
        if UserDefaults.standard.bool(forKey: "provaEsempio") {
            // le prove sul simulatore, senza iPhone: il tabellone di esempio del motore
            motore.esempio()
        } else if let salvato = memoria.string(forKey: "tabellone") {
            _ = motore.ricevi(json: salvato)
        }
        stato = motore.stato()
        scriviComplicazioni()
        // quello di prima, se l'iPhone ne ha parlato nell'ultima ora
        if let v = CodificaPolso.shared.leggi(json: memoria.string(forKey: "viaggio")), Date().timeIntervalSince1970 * 1000 - Double(v.inviatoMs) < 3_600_000 { viaggio = v }
        if UserDefaults.standard.bool(forKey: "provaViaggio") {
            viaggio = PolsoKt.viaggioPolsoDiEsempio(adessoMs: Int64(Date().timeIntervalSince1970 * 1000), sveglia: UserDefaults.standard.bool(forKey: "provaSveglia"))
        }
        if WCSession.isSupported() {
            WCSession.default.delegate = self
            WCSession.default.activate()
        }
    }

    func ricalcola() { stato = motore.stato() }

    /** Chiede un tabellone nuovo all'iPhone (non piu' di una volta ogni 20 secondi, se non e' [forza]). */
    func chiedi(forza: Bool) {
        guard !UserDefaults.standard.bool(forKey: "provaEsempio") else { return }
        guard forza || Date().timeIntervalSince(ultimaRichiesta) >= 20 else { return }
        let sessione = WCSession.default
        guard sessione.activationState == .activated else { return }
        guard sessione.isReachable else {
            irraggiungibile = stato?.fermate.isEmpty ?? true
            ricalcola()
            return
        }
        ultimaRichiesta = Date()
        sessione.sendMessage(["richiesta": motore.richiesta()], replyHandler: { risposta in
            let json = risposta["json"] as? String
            Task { @MainActor in self.ricevi(json) }
        }, errorHandler: { _ in
            Task { @MainActor in
                self.irraggiungibile = self.stato?.fermate.isEmpty ?? true
            }
        })
    }

    /** Le fermate di un treno, chieste all'iPhone (nil se non risponde). */
    func corsa(treno: String) async -> StatoCorsa? {
        if UserDefaults.standard.bool(forKey: "provaEsempio") { return motore.esempioCorsa(treno: treno) }
        let sessione = WCSession.default
        guard sessione.activationState == .activated, sessione.isReachable else { return nil }
        let json: String? = await withCheckedContinuation { continua in
            sessione.sendMessage(["treno": treno], replyHandler: { risposta in
                continua.resume(returning: risposta["corsa"] as? String)
            }, errorHandler: { _ in
                continua.resume(returning: nil)
            })
        }
        guard let json, !json.isEmpty else { return nil }
        return motore.corsa(json: json)
    }

    /** Le partenze dal capolinea, chieste all'iPhone (nil se non risponde). */
    func partenze(richiesta: String) async -> SchedaPartenze? {
        if UserDefaults.standard.bool(forKey: "provaEsempio") { return motore.esempioPartenze(richiesta: richiesta) }
        let sessione = WCSession.default
        guard sessione.activationState == .activated, sessione.isReachable else { return nil }
        let json: String? = await withCheckedContinuation { continua in
            sessione.sendMessage(["partenze": richiesta], replyHandler: { risposta in
                continua.resume(returning: risposta["partenze"] as? String)
            }, errorHandler: { _ in
                continua.resume(returning: nil)
            })
        }
        guard let json, !json.isEmpty else { return nil }
        return motore.partenze(json: json)
    }

    /** L'esito di una domanda "Portami a casa": i viaggi, partito, o nessuna risposta. */
    enum EsitoCasa { case viaggi(CasaPolso), partito, niente }

    /** [cosa]: "cerca", o "casa:0" per farsi guidare con quel viaggio. */
    func casa(_ cosa: String) async -> EsitoCasa {
        if UserDefaults.standard.bool(forKey: "provaEsempio") { return .viaggi(CasaPolsoKt.casaDiEsempio(adessoMs: Int64(Date().timeIntervalSince1970 * 1000))) }
        let sessione = WCSession.default
        guard sessione.activationState == .activated, sessione.isReachable else { return .niente }
        let risposta: (String?, Bool) = await withCheckedContinuation { continua in
            sessione.sendMessage(["casa": cosa], replyHandler: { r in
                continua.resume(returning: (r["casa"] as? String, r["partito"] as? Bool ?? false))
            }, errorHandler: { _ in
                continua.resume(returning: (nil, false))
            })
        }
        if risposta.1 { return .partito }
        return CodificaCasa.shared.leggi(json: risposta.0).map { .viaggi($0) } ?? .niente
    }

    /** La stessa richiesta per un'altra direzione o per domani. */
    func altraRichiesta(_ richiesta: String, direzione: Int?, domani: Bool) -> String {
        motore.altraRichiestaPartenze(richiesta: richiesta, direzione: direzione.map { KotlinInt(int: Int32($0)) }, domani: domani) ?? richiesta
    }

    // MARK: - Il viaggio

    /** Un passo dall'iPhone (vuoto: finito); con un avviso nuovo il polso vibra. */
    private func riceviViaggio(_ json: String?) {
        guard let json else { return }
        // all'avvio iOS ridà l'ultimo contesto, anche di giorni fa: vale come quello salvato, per un'ora
        let nuovo = CodificaPolso.shared.leggi(json: json).flatMap { Date().timeIntervalSince1970 * 1000 - Double($0.inviatoMs) < 3_600_000 ? $0 : nil }
        if let nuovo, let prima = viaggio, nuovo.inviatoMs < prima.inviatoMs { return }
        viaggio = nuovo
        memoria.set(json, forKey: "viaggio")
        let evento = nuovo?.evento ?? ""
        guard evento != memoria.string(forKey: "viaggio_evento") ?? "" else { return }
        memoria.set(evento, forKey: "viaggio_evento")
        vibrazione?.cancel()
        guard let nuovo, !evento.isEmpty, Date().timeIntervalSince1970 * 1000 - Double(nuovo.eventoMs) < Double(ViaggioPolso.companion.EVENTO_VALIDO_MS) else { return }
        let forte = nuovo.daSvegliare
        vibrazione = Task {
            // la sveglia va avanti finche' non la si ferma (al massimo tre minuti)
            for _ in 0..<(forte ? 90 : 2) {
                if Task.isCancelled { return }
                WKInterfaceDevice.current().play(forte ? .failure : .notification)
                try? await Task.sleep(nanoseconds: 2_000_000_000)
            }
        }
    }

    /** Un pulsante toccato al polso: lo fa l'iPhone. */
    func azioneViaggio(_ cosa: String) {
        if cosa == "sveglio" {
            vibrazione?.cancel()
            memoria.set("", forKey: "viaggio_evento")
            viaggio = viaggio.map { v in CodificaPolso.shared.senzaEvento(v: v) }
        }
        let sessione = WCSession.default
        guard sessione.activationState == .activated, sessione.isReachable else { return }
        sessione.sendMessage(["azioneViaggio": cosa], replyHandler: nil, errorHandler: nil)
        // finito: si toglie subito anche qui, senza aspettare la risposta
        if cosa == "fine" { riceviViaggio("") }
    }

    private func ricevi(_ json: String?) {
        guard let json, !json.isEmpty, motore.ricevi(json: json) else { return }
        memoria.set(json, forKey: "tabellone")
        irraggiungibile = false
        stato = motore.stato()
        scriviComplicazioni()
    }

    /** Le voci delle complicazioni per la prossima ora (dal motore), poi WidgetKit le ridisegna. */
    private func scriviComplicazioni() {
        Gruppo.memoria.set(motore.complicazioni(), forKey: Gruppo.chiave)
        WidgetCenter.shared.reloadAllTimelines()
    }

    // MARK: WCSessionDelegate

    nonisolated func session(_ session: WCSession, activationDidCompleteWith activationState: WCSessionActivationState, error: Error?) {
        let contesto = session.receivedApplicationContext["json"] as? String
        let viaggio = session.receivedApplicationContext["viaggio"] as? String
        Task { @MainActor in
            self.ricevi(contesto)
            self.riceviViaggio(viaggio)
            self.chiedi(forza: true)
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveApplicationContext applicationContext: [String: Any]) {
        let json = applicationContext["json"] as? String
        let viaggio = applicationContext["viaggio"] as? String
        Task { @MainActor in
            self.ricevi(json)
            self.riceviViaggio(viaggio)
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        let viaggio = message["viaggio"] as? String
        Task { @MainActor in self.riceviViaggio(viaggio) }
    }

    nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        Task { @MainActor in if session.isReachable { self.chiedi(forza: true) } }
    }
}
