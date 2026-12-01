import Foundation
import Motore

/**
 * "E' uscita Palina 0.30": per l'app installata con AltStore o Sideloadly (non
 * dall'App Store, che gli aggiornamenti li fa da se'). Confronto e testi nel motore.
 */
@MainActor
final class NuovaVersione: ObservableObject {
    static let condivisa = NuovaVersione()
    @Published private(set) var avviso: AvvisoVersione?
    private let memoria = UserDefaults.standard

    private var codiceAttuale: Int32 { Int32(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "") ?? 0 }

    /** Installata dall'App Store o da TestFlight: c'e' la ricevuta. */
    private var daAppStore: Bool {
        guard let ricevuta = Bundle.main.appStoreReceiptURL else { return false }
        return FileManager.default.fileExists(atPath: ricevuta.path)
    }

    private func aggiorna() {
        avviso = VersioneKt.avvisoVersione(
            pubblicata: VersioneKt.versioneDaTesto(testo: memoria.string(forKey: "versione_ultima")),
            codiceAttuale: codiceAttuale,
            chiusaFinoA: Int32(memoria.integer(forKey: "versione_chiusa")),
            iphone: true
        )
    }

    /** All'apertura: al massimo una lettura al giorno. */
    func controlla() async {
        // sul simulatore (le prove della CI) niente avvisi: le schermate restano uguali
        #if targetEnvironment(simulator)
        return
        #else
        guard !daAppStore else { return }
        aggiorna()
        let adesso = Int64(Date().timeIntervalSince1970 * 1000)
        guard VersioneKt.serveControllareVersione(ultimoControlloMs: Int64(memoria.double(forKey: "versione_controllo")), adessoMs: adesso) else { return }
        guard let v = try? await VersioneKt.leggiVersionePubblicata(iphone: true) else { return }
        memoria.set(Double(adesso), forKey: "versione_controllo")
        memoria.set(VersioneKt.testoVersione(v: v), forKey: "versione_ultima")
        aggiorna()
        #endif
    }

    /** "Chiudi": l'avviso torna solo con una versione ancora piu' nuova. */
    func chiudi() {
        guard let codice = avviso?.codice else { return }
        memoria.set(Int(codice), forKey: "versione_chiusa")
        aggiorna()
    }
}
