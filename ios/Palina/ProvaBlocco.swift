import SwiftUI

/**
 * Prova (`-apri blocco:1`): la Live Activity della schermata di blocco in tutti i passi, con
 * l'altezza di ognuna. iOS taglia quello che supera SchermataBlocco.ALTEZZA, e sul simulatore la
 * schermata di blocco non si apre da riga di comando. I testi sono i piu' lunghi che capitano.
 */
struct ProvaBloccoVista: View {
    private struct Caso: Identifiable {
        let id: String
        let stato: SeguiAttributi.ContentState
        var scaduto = false
        var viaggio = true
    }

    private let casi: [Caso] = {
        let adesso = Date()
        func stato(_ fase: String, _ titolo: String, _ testo: String, _ altro: (inout SeguiAttributi.ContentState) -> Void) -> SeguiAttributi.ContentState {
            var s = SeguiAttributi.ContentState(arrivo: adesso.addingTimeInterval(272), tempoReale: true, fonte: "tempo reale", titolo: titolo, testo: testo, dettaglio: "a 4 fermate · tempo reale", fase: fase)
            s.inizio = adesso.addingTimeInterval(-300)
            s.fine = adesso.addingTimeInterval(272)
            altro(&s)
            return s
        }
        let lungo = "Cammina 6 minuti fino a Largo di Torre Argentina e prendi il 64 verso Stazione San Pietro"
        return [
            Caso(id: "attesa", stato: stato("attesa", "64 tra 5 minuti", lungo) { $0.mostraUscito = true; $0.mostraSuccessivo = true; $0.fermateMancanti = 4 }),
            Caso(id: "esci", stato: stato("esci", "Esci ora", lungo) { $0.mostraUscito = true; $0.mostraSuccessivo = true; $0.fermateMancanti = 4 }),
            Caso(id: "arrivo", stato: stato("arrivo", "64 in arrivo", lungo) { $0.fermateMancanti = 1 }),
            Caso(id: "senza barra", stato: stato("attesa", "64 tra 5 minuti", lungo) { $0.mostraUscito = true; $0.inizio = nil; $0.fine = nil }),
            Caso(id: "scegli", stato: stato("scegli", "Sei salito sul 64?", lungo) { $0.mostraScegli = true; $0.inizio = nil; $0.fine = nil }),
            Caso(id: "bordo", stato: stato("bordo", "Scendi a San Pietro", lungo) {
                $0.mostraFine = true; $0.mostraSuccessivo = true; $0.testoSuccessivo = "L'ho perso"
                $0.verso = "Verso Stazione San Pietro"; $0.arrivi = "arrivi 14:58"; $0.linea = "64"; $0.colore = 0xFF862633
                $0.daTesto = "Largo di Torre Argentina · 14:41"; $0.aTesto = "Stazione San Pietro · 14:55"
            }),
            Caso(id: "bordo vecchio", stato: stato("bordo", "Scendi a San Pietro", lungo) {
                $0.mostraFine = true; $0.verso = "Verso Stazione San Pietro"; $0.linea = "Metro A"; $0.colore = 0xFFF26A21; $0.aTesto = "Cipro · 14:55"
            }, scaduto: true),
            Caso(id: "scendi", stato: stato("scendi", "Scendi alla prossima", "Stazione San Pietro · alle 14:55") {
                $0.mostraFine = true; $0.verso = "Verso Stazione San Pietro"; $0.arrivi = "arrivi 14:58"; $0.linea = "64"; $0.colore = 0xFF862633
            }),
        ]
    }()

    var body: some View {
        ScrollView {
            VStack(spacing: 6) {
                ForEach(casi) { c in Misurata(nome: c.id) { SchermataBlocco(attributi: Self.attributi, stato: c.stato, scaduto: c.scaduto) } }
            }
            .padding(.vertical, 8)
        }
        .navigationTitle("Schermata di blocco")
        .navigationBarTitleDisplayMode(.inline)
        .defaultScrollAnchor(UserDefaults.standard.bool(forKey: "inFondo") ? .bottom : .top)
    }

    private static let attributi = SeguiAttributi(
        linea: "64", capolinea: "Stazione San Pietro", fermata: "Largo di Torre Argentina", colore: 0xFF862633, testoOra: "ora", testoScaduto: "tempi da aggiornare: apri Palina",
        intestazione: "Palina Roma · avviso per il 64", testoUscito: "Sto uscendo", testoSuccessivo: "Prendo il successivo", testoScegli: "Scegli dove scendi", testoFine: "Fine viaggio", testoApri: "Apri"
    )

    private struct Misurata<Contenuto: View>: View {
        let nome: String
        @ViewBuilder let contenuto: () -> Contenuto
        @State private var altezza: CGFloat = 0

        var body: some View {
            VStack(spacing: 2) {
                Text("\(nome): \(Int(altezza.rounded(.up))) pt" + (altezza > SchermataBlocco.ALTEZZA ? " TROPPO ALTA" : ""))
                    .font(.caption2)
                    .foregroundStyle(altezza > SchermataBlocco.ALTEZZA ? .red : .secondary)
                contenuto()
                    .fixedSize(horizontal: false, vertical: true)
                    .background(GeometryReader { g in Color.clear.onAppear { altezza = g.size.height }.onChange(of: g.size.height) { _, h in altezza = h } })
                    .clipShape(RoundedRectangle(cornerRadius: 22))
                    .frame(maxWidth: 361)
            }
        }
    }
}
