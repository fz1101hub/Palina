import SwiftUI
import Motore

/** Quali pulsanti stanno in Home e in che ordine, e i suggerimenti alla fermata: le scelte di questo iPhone. */
@MainActor
final class ScelteHome: ObservableObject {
    static let condivise = ScelteHome()

    @Published private(set) var pulsanti: SceltaPulsanti
    /** "Fai prima a piedi" e "aspetta il prossimo": accesi finche' non li si spegne. */
    @Published private(set) var suggerimenti: Bool

    private let memoria = UserDefaults.standard

    private init() {
        pulsanti = CodificaPulsanti.shared.leggi(json: UserDefaults.standard.string(forKey: "pulsanti_home"))
        suggerimenti = UserDefaults.standard.object(forKey: "suggerimenti") as? Bool ?? true
        OpzioniFermata.shared.suggerimenti = suggerimenti
        if Prova.suggerimenti { OpzioniFermata.shared.prova = true }
    }

    func imposta(_ s: SceltaPulsanti) {
        pulsanti = s
        memoria.set(CodificaPulsanti.shared.scrivi(s: s), forKey: "pulsanti_home")
    }

    func impostaSuggerimenti(_ si: Bool) {
        suggerimenti = si
        OpzioniFermata.shared.suggerimenti = si
        memoria.set(si, forKey: "suggerimenti")
    }
}

struct InterruttoreSuggerimenti: View {
    @ObservedObject private var scelte = ScelteHome.condivise

    var body: some View {
        InterruttoreServizio(titolo: TestiSuggerimenti.shared.TITOLO, testo: TestiSuggerimenti.shared.SPIEGAZIONE, acceso: scelte.suggerimenti, codice: "suggerimenti") {
            scelte.impostaSuggerimenti($0)
        }
    }
}

/** I pulsanti della Home, come il Centro di Controllo: sopra quelli che si vedono (si trascinano), sotto gli altri. */
struct PulsantiHomeVista: View {
    @ObservedObject private var scelte = ScelteHome.condivise

    var body: some View {
        let testi = TestiPulsantiHome.shared
        let voci = TastiHome.shared.voci(s: scelte.pulsanti)
        let inHome = voci.filter { $0.inHome }
        List {
            Section {
                ForEach(inHome, id: \.codice) { v in
                    riga(v)
                        .accessibilityAction(named: testi.prima(nome: v.titolo)) { sposta(v, su: true) }
                        .accessibilityAction(named: testi.dopo(nome: v.titolo)) { sposta(v, su: false) }
                }
                .onMove { da, a in
                    var codici = inHome.map(\.codice)
                    codici.move(fromOffsets: da, toOffset: a)
                    scelte.imposta(TastiHome.shared.conOrdine(s: scelte.pulsanti, codici: codici))
                }
            } header: {
                Text("Home")
            } footer: {
                Text(testi.SPIEGAZIONE)
            }
            Section(testi.ALTRO) {
                ForEach(voci.filter { !$0.inHome }, id: \.codice) { riga($0) }
            }
            Section { Button(testi.DI_PARTENZA) { withAnimation { scelte.imposta(CodificaPulsanti.shared.leggi(json: nil)) } }.buttonStyle(.borderless) }
        }
        // le maniglie per trascinare ci sono sempre: non c'e' un "Modifica" da toccare prima
        .environment(\.editMode, .constant(.active))
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("pulsanti-home")
    }

    private func sposta(_ v: VocePulsante, su: Bool) {
        scelte.imposta(TastiHome.shared.sposta(s: scelte.pulsanti, codice: v.codice, su: su))
    }

    private func riga(_ v: VocePulsante) -> some View {
        HStack(spacing: 12) {
            Button {
                withAnimation { scelte.imposta(TastiHome.shared.mostra(s: scelte.pulsanti, codice: v.codice, si: !v.inHome)) }
            } label: {
                Image(systemName: v.inHome ? "minus.circle.fill" : "plus.circle.fill").font(.title3).foregroundStyle(.white, v.inHome ? .red : .green)
            }
            .buttonStyle(.borderless)
            .accessibilityLabel(v.titolo)
            .accessibilityValue(v.inHome ? "Home" : TestiPulsantiHome.shared.ALTRO)
            .accessibilityIdentifier("home-" + v.codice)
            Text(v.titolo).accessibilityHidden(true)
        }
        .moveDisabled(!v.inHome)
        .deleteDisabled(true)
    }
}
