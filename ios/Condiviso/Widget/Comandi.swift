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
    static var description = IntentDescription("Il percorso più facile da dove sei fino a casa.")
    // anche per Siri: "Portami a casa con Palina" (le frasi in Voce.swift)
    static var openAppWhenRun = true

    @MainActor
    func perform() async throws -> some IntentResult {
        Comandi.esegui("casa")
        return .result()
    }
}

struct FermataVicinaIntent: AppIntent {
    static var title: LocalizedStringResource = "Fermata più vicina"
    static var description = IntentDescription("I tempi alla fermata più vicina a te.")
    static var openAppWhenRun = true

    @MainActor
    func perform() async throws -> some IntentResult {
        Comandi.esegui("vicina")
        return .result()
    }
}
