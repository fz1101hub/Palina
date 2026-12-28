import AppIntents
import SwiftUI
import WidgetKit

/** I due pulsanti di Palina per il Centro di Controllo (da iOS 18), come quelli della tendina di Android. */
@available(iOS 18.0, *)
struct ControlloCasa: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "it.palinaroma.controllo.casa") {
            ControlWidgetButton(action: PortamiACasaIntent()) {
                Label("Portami a casa", systemImage: "house.fill")
            }
        }
        .displayName("Portami a casa")
        .description("Il percorso più facile da qui a casa")
    }
}

@available(iOS 18.0, *)
struct ControlloVicina: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "it.palinaroma.controllo.vicina") {
            ControlWidgetButton(action: FermataVicinaIntent()) {
                Label("Fermata più vicina", systemImage: "bus")
            }
        }
        .displayName("Fermata più vicina")
        .description("La fermata più vicina, con i tempi")
    }
}
