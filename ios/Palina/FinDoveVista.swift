import MapKit
import SwiftUI
import Motore

/** "Fin dove arrivo": da dove e quando. */
@MainActor
final class SceltaRaggio: ObservableObject {
    static let condivisa = SceltaRaggio()
    @Published private(set) var da: Luogo = Luogo.companion.posizione()
    /** Quando si parte; nil: adesso. */
    @Published private(set) var istante: Int64?
    @Published fileprivate(set) var esito: EsitoRaggio?

    func parti(_ l: Luogo) { da = l; esito = nil }
    func scegliQuando(_ ms: Int64?) { istante = ms; esito = nil }

    var chiave: String { "\(da.nome)\(da.lat)\(da.lon)#\(istante ?? 0)" }

    func calcola(orario: Orario, posizione: Posizione) async {
        let risolto = await posizione.risolvi(da) ?? da
        guard !Task.isCancelled else { return }
        let ora = Int64(Date().timeIntervalSince1970 * 1000)
        let scelto = istante.flatMap { $0 > ora ? KotlinLong(longLong: $0) : nil }
        // riaprendo la schermata: se si e' ancora li' e sono passati pochi minuti e' gia' pronto
        if let e = esito, e.ancoraBuono(da: risolto, scelto: scelto, adessoMs: ora) { return }
        esito = nil
        let trovato = try? await FinDoveKt.finDoveArrivo(orario: orario, da: risolto, istante: scelto)
        guard !Task.isCancelled else { return }
        esito = trovato
    }
}

/** Dalla fascia piu' vicina: porpora, oro, sabbia; gli stessi su Android. */
private func coloreFascia(_ minuti: Int32) -> Color {
    switch minuti {
    case 15: return Color(red: 0x86 / 255, green: 0x26 / 255, blue: 0x33 / 255)
    case 30: return Color(red: 0xF2 / 255, green: 0xA9 / 255, blue: 0)
    default: return Color(red: 0xE3 / 255, green: 0xC2 / 255, blue: 0x7A / 255)
    }
}

/** Una zona pronta per MapKit: il contorno coi suoi buchi. */
private struct ZonaSullaMappa: Identifiable {
    let id: Int
    let minuti: Int32
    let poligono: MKPolygon
}

struct FinDoveVista: View {
    @ObservedObject private var scelta = SceltaRaggio.condivisa
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var posizione: Posizione
    @EnvironmentObject private var tragitti: Tragitti
    @EnvironmentObject private var navigazione: Navigazione
    @State private var scegliOra = false
    @State private var zone: [ZonaSullaMappa] = []
    @State private var camera: MapCameraPosition = .automatic

    var body: some View {
        let testi = TestiRaggio.shared
        List {
            Section {
                NavigationLink(value: Destinazione.luogo(campo: "raggio", testo: "")) {
                    HStack(spacing: 12) {
                        PallinoTappa(partenza: true)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(testi.DA).font(.caption).foregroundStyle(.secondary)
                            Text(scelta.da.nome).bold().lineLimit(1)
                        }
                    }
                    .accessibilityElement(children: .combine)
                }
                .accessibilityIdentifier("raggio-da")
                Menu {
                    Button(tx("Adesso")) { scelta.scegliQuando(nil) }
                    Button(tx("Parti alle…")) { scegliOra = true }
                } label: {
                    Label(scelta.istante.map { tx("Parti {0}", TragittiKt.giornoEOra(istante: $0, adesso: Int64(Date().timeIntervalSince1970 * 1000))) } ?? tx("Adesso"), systemImage: "clock")
                }
            } footer: { Text(testi.SPIEGAZIONE) }
            if let esito = scelta.esito {
                if let m = esito.messaggio { Section { Text(m).foregroundStyle(Tavolozza.accento) } }
                if !esito.fasce.isEmpty {
                    Section {
                        mappa(esito).frame(height: 360).listRowInsets(EdgeInsets())
                        ForEach(esito.fasce, id: \.minuti) { f in
                            HStack(spacing: 10) {
                                RoundedRectangle(cornerRadius: 5).fill(coloreFascia(f.minuti)).frame(width: 18, height: 18)
                                Text(f.testo).font(.subheadline.weight(.medium))
                            }
                            .accessibilityElement(children: .combine)
                            .accessibilityIdentifier("fascia-\(f.minuti)")
                        }
                    }
                    ForEach(esito.fasce, id: \.minuti) { f in
                        let mete = esito.meteDi(fascia: f.minuti)
                        if !mete.isEmpty {
                            Section(testi.METE + " · " + testi.entro(minuti: f.minuti)) {
                                ForEach(Array(mete.enumerated()), id: \.offset) { _, m in
                                    Button { apri(m) } label: {
                                        HStack {
                                            Text(m.nome).foregroundStyle(Color.primary)
                                            Spacer()
                                            Text(m.testo).bold().foregroundStyle(Tavolozza.accento)
                                        }
                                        .contentShape(Rectangle())
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityHint(testi.TRAGITTO)
                                    .accessibilityIdentifier("meta-raggio")
                                }
                            }
                        }
                    }
                    Section { Text(esito.nota).font(.footnote).foregroundStyle(.secondary) }
                }
            } else {
                HStack { ProgressView(); Text(testi.CALCOLO).foregroundStyle(.secondary) }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("schermo-raggio")
        .onAppear { posizione.avvia() }
        .task(id: "\(scelta.chiave)#\(archivio.versione)") {
            if let orario = archivio.orario { await scelta.calcola(orario: orario, posizione: posizione) }
        }
        .onChange(of: scelta.esito?.istante, initial: true) { disegna() }
        .sheet(isPresented: $scegliOra) {
            DialogoOrario(arrivo: false, iniziale: scelta.istante.map { Date(timeIntervalSince1970: Double($0) / 1000) } ?? Date()) { data in
                scelta.scegliQuando(Int64(data.timeIntervalSince1970 * 1000))
                scegliOra = false
            }
            .presentationDetents([.medium])
        }
    }

    private func disegna() {
        guard let esito = scelta.esito else {
            zone = []
            return
        }
        var n = 0
        // la piu' larga sotto
        zone = esito.fasce.reversed().flatMap { f in
            f.parti.map { z in
                n += 1
                let buchi = z.buchi.map { b in Self.poligono(b, []) }
                return ZonaSullaMappa(id: n, minuti: f.minuti, poligono: Self.poligono(z.fuori, buchi))
            }
        }
        if esito.da.haCoordinate {
            let p = esito.da
            camera = .region(MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: p.lat, longitude: p.lon), span: MKCoordinateSpan(latitudeDelta: 0.17, longitudeDelta: 0.2)))
        }
    }

    private static func poligono(_ punti: [Punto], _ buchi: [MKPolygon]) -> MKPolygon {
        let c = punti.map { CLLocationCoordinate2D(latitude: $0.lat, longitude: $0.lon) }
        return MKPolygon(coordinates: c, count: c.count, interiorPolygons: buchi)
    }

    private func mappa(_ esito: EsitoRaggio) -> some View {
        Map(position: $camera) {
            ForEach(zone) { z in
                MapPolygon(z.poligono)
                    .foregroundStyle(coloreFascia(z.minuti).opacity(0.38))
                    .stroke(coloreFascia(z.minuti), lineWidth: 1.5)
            }
            if esito.da.haCoordinate {
                let p = esito.da
                Marker(p.nome, systemImage: "figure.walk", coordinate: CLLocationCoordinate2D(latitude: p.lat, longitude: p.lon)).tint(Tavolozza.accento)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(esito.fasce.map(\.testo).joined(separator: ". "))
        .accessibilityIdentifier("mappa-raggio")
    }

    private func apri(_ m: MetaRaggio) {
        let ora = Int64(Date().timeIntervalSince1970 * 1000)
        tragitti.imposta(da: scelta.da, a: m.luogo, parte: scelta.istante.flatMap { $0 > ora ? $0 : nil })
        navigazione.percorso.append(.tragitti)
    }
}
