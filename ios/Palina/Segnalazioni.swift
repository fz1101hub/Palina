import Foundation
import MetricKit
import UIKit
import Motore

/**
 * Se Palina si chiude per un errore, alla riapertura la Home chiede se mandare il
 * resoconto (GitHub o condivisione). Gli errori del motore Kotlin li scrive il
 * motore stesso prima di chiudere; tutti gli altri li porta MetricKit di iOS.
 * Niente server, niente statistiche: il resoconto parte solo se lo mandi tu.
 */
@MainActor
final class Segnalazioni: NSObject, ObservableObject, MXMetricManagerSubscriber {
    static let condivise = Segnalazioni()
    @Published private(set) var resoconto: String?

    private let file = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        .appendingPathComponent(SegnalazioneKt.FILE_SEGNALAZIONE)

    private var versione: String {
        let nome = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
        let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "?"
        return "\(nome) (\(build))"
    }

    private var sistema: String { "iOS " + UIDevice.current.systemVersion }

    private var dispositivo: String {
        var info = utsname()
        uname(&info)
        let modello = withUnsafeBytes(of: &info.machine) { String(decoding: $0.prefix(while: { $0 != 0 }), as: UTF8.self) }
        return UIDevice.current.model + " " + modello
    }

    /** All'avvio: l'errore dell'ultima volta e i preparativi per il prossimo. */
    func prepara() {
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        resoconto = (try? String(contentsOf: file, encoding: .utf8)).flatMap { $0.isEmpty ? nil : $0 }
        SegnalazioneAppleKt.preparaSegnalazioni(percorso: file.path, versione: versione, sistema: sistema, dispositivo: dispositivo)
        MXMetricManager.shared.add(self)
    }

    /** I resoconti di iOS sugli errori (arrivano alla riapertura dopo una chiusura). */
    nonisolated func didReceive(_ payloads: [MXDiagnosticPayload]) {
        guard let ultimo = payloads.flatMap({ $0.crashDiagnostics ?? [] }).last else { return }
        let dettagli = String(data: ultimo.jsonRepresentation(), encoding: .utf8) ?? ""
        let descrizione = [ultimo.exceptionType.map { "exceptionType \($0)" }, ultimo.signal.map { "signal \($0)" }, ultimo.terminationReason]
            .compactMap { $0 }.joined(separator: " · ")
        let versione = ultimo.applicationVersion
        let sistema = ultimo.metaData.osVersion
        let dispositivo = ultimo.metaData.deviceType
        Task { @MainActor in
            // quello del motore (piu' leggibile) resta, se c'e'
            guard self.resoconto == nil else { return }
            let testo = SegnalazioneKt.testoSegnalazione(
                errore: descrizione + "\n" + dettagli,
                versione: versione,
                sistema: sistema,
                dispositivo: dispositivo,
                quandoMs: Int64(Date().timeIntervalSince1970 * 1000)
            )
            try? testo.write(to: self.file, atomically: true, encoding: .utf8)
            self.resoconto = testo
        }
    }

    /** Dopo "Segnala", "Condividi" o "Chiudi": l'avviso sparisce. */
    func chiudi() {
        try? FileManager.default.removeItem(at: file)
        resoconto = nil
    }
}
