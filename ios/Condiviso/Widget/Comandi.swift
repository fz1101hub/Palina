import AppIntents
import Foundation

/*
 * "Portami a casa" e "Fermata piu' vicina" dal Centro di Controllo (da iOS 18, vedi Controlli.swift
 * nei widget): iOS apre Palina e poi esegue qui, dentro l'app, che va alla schermata giusta.
 */
@MainActor
enum Comandi {
    /** La mette l'app quando parte; nei widget resta vuota. */
    static var apri: ((String) -> Void)? {
        didSet {
            guard let cosa = attesa, let apri else { return }
            attesa = nil
            apri(cosa)
        }
    }
    /** Arrivato prima che l'app fosse pronta. */
    private static var attesa: String?

    static func esegui(_ cosa: String) {
        if let apri { apri(cosa) } else { attesa = cosa }
    }
}

struct PortamiACasaIntent: AppIntent {
    static var title: LocalizedStringResource = "Portami a casa"
    static var openAppWhenRun = true
    // solo per il pulsante: nell'app Comandi Rapidi c'e' gia' "Quanto manca"
    static var isDiscoverable = false

    @MainActor
    func perform() async throws -> some IntentResult {
        Comandi.esegui("casa")
        return .result()
    }
}

struct FermataVicinaIntent: AppIntent {
    static var title: LocalizedStringResource = "Fermata più vicina"
    static var openAppWhenRun = true
    static var isDiscoverable = false

    @MainActor
    func perform() async throws -> some IntentResult {
        Comandi.esegui("vicina")
        return .result()
    }
}
