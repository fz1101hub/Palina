import SwiftUI
import Motore

/** "Dove ci vediamo": due partenze, e le fermate comode per tutti e due. Tutto nel telefono. */
@MainActor
final class SceltaIncontro: ObservableObject {
    static let condivisa = SceltaIncontro()
    @Published private(set) var mio: Luogo = Luogo.companion.posizione()
    @Published private(set) var suo: Luogo?
    /** Quando si parte; nil: adesso. */
    @Published private(set) var istante: Int64?
    @Published fileprivate(set) var esito: EsitoIncontro?

    func scegliMio(_ l: Luogo) { mio = l; esito = nil }
    func scegliSuo(_ l: Luogo) { suo = l; esito = nil }
    func scegliQuando(_ ms: Int64?) { istante = ms; esito = nil }

    var chiave: String { "\(mio.nome)\(mio.lat)\(mio.lon)#\(suo.map { "\($0.nome)\($0.lat)\($0.lon)" } ?? "")#\(istante ?? 0)" }

    func cerca(orario: Orario, posizione: Posizione) async {
        guard let suo, esito?.posti.isEmpty != false else { return }
        esito = nil
        let risolto = await posizione.risolvi(mio) ?? mio
        let ora = Int64(Date().timeIntervalSince1970 * 1000)
        let trovato = try? await IncontroKt.doveCiVediamo(
            orario: orario, mio: risolto, suo: suo, istante: istante.flatMap { $0 > ora ? KotlinLong(longLong: $0) : nil }
        )
        if !Task.isCancelled { esito = trovato }
    }
}

struct IncontroVista: View {
    @ObservedObject private var scelta = SceltaIncontro.condivisa
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var posizione: Posizione
    @EnvironmentObject private var tragitti: Tragitti
    @EnvironmentObject private var navigazione: Navigazione
    @State private var scegliOra = false

    var body: some View {
        let testi = TestiIncontro.shared
        List {
            Section {
                NavigationLink(value: Destinazione.luogo(campo: "incontro-mio", testo: "")) { campo(testi.TU, scelta.mio.nome, partenza: true) }
                    .accessibilityIdentifier("incontro-mio")
                NavigationLink(value: Destinazione.luogo(campo: "incontro-suo", testo: "")) { campo(testi.ALTRO, scelta.suo?.nome, partenza: false) }
                    .accessibilityIdentifier("incontro-suo")
                Menu {
                    Button(tx("Adesso")) { scelta.scegliQuando(nil) }
                    Button(tx("Parti alle…")) { scegliOra = true }
                } label: {
                    Label(scelta.istante.map { tx("Parti {0}", TragittiKt.giornoEOra(istante: $0, adesso: Int64(Date().timeIntervalSince1970 * 1000))) } ?? tx("Adesso"), systemImage: "clock")
                }
                .accessibilityIdentifier("incontro-quando")
            } header: {
                Text(testi.SPIEGAZIONE).textCase(nil).font(.subheadline)
            }
            if scelta.suo != nil {
                if let esito = scelta.esito {
                    if let m = esito.messaggio { Section { Text(m).foregroundStyle(Tavolozza.accento) } }
                    ForEach(Array(esito.posti.enumerated()), id: \.offset) { _, p in
                        Section {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(p.nome).font(.title3.bold())
                                Text(p.testo).font(.subheadline)
                                Text(p.ora).font(.subheadline.weight(.medium)).foregroundStyle(Tavolozza.accento)
                            }
                            .accessibilityElement(children: .combine)
                            .accessibilityIdentifier("posto-incontro")
                            ShareLink(item: p.messaggio) { Label(testi.MANDA, systemImage: "square.and.arrow.up") }
                            Button { apri(p) } label: { Label(testi.TRAGITTO, systemImage: "point.topleft.down.to.point.bottomright.curvepath") }
                        }
                    }
                } else {
                    HStack { ProgressView(); Text(tx("Cerco…")).foregroundStyle(.secondary) }
                }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("schermo-incontro")
        .onAppear {
            posizione.avvia()
            // prove: l'altra persona parte dall'EUR
            if Prova.incontro, scelta.suo == nil { scelta.scegliSuo(Luogo(nome: "EUR Palasport", dettaglio: "", lat: 41.8299, lon: 12.4666, tipo: .luogo)) }
        }
        .task(id: "\(scelta.chiave)#\(archivio.versione)") {
            if let orario = archivio.orario { await scelta.cerca(orario: orario, posizione: posizione) }
        }
        .sheet(isPresented: $scegliOra) {
            DialogoOrario(arrivo: false, iniziale: scelta.istante.map { Date(timeIntervalSince1970: Double($0) / 1000) } ?? Date()) { data in
                scelta.scegliQuando(Int64(data.timeIntervalSince1970 * 1000))
                scegliOra = false
            }
            .presentationDetents([.medium])
        }
    }

    private func campo(_ etichetta: String, _ nome: String?, partenza: Bool) -> some View {
        HStack(spacing: 12) {
            PallinoTappa(partenza: partenza)
            VStack(alignment: .leading, spacing: 1) {
                Text(etichetta).font(.caption).foregroundStyle(.secondary)
                Text(nome ?? tx("Scegli la partenza")).font(nome == nil ? .body : .body.bold()).foregroundStyle(nome == nil ? .secondary : .primary).lineLimit(1)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func apri(_ p: PostoIncontro) {
        let ora = Int64(Date().timeIntervalSince1970 * 1000)
        tragitti.imposta(da: scelta.mio, a: p.luogo, parte: scelta.istante.flatMap { $0 > ora ? $0 : nil })
        navigazione.percorso.append(.tragitti)
    }
}
