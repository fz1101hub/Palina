import MapKit
import SwiftUI
import Motore

// "Acqua, bagni, taxi, biglietti": nasoni, fontanelle, bagni pubblici e posteggi dei taxi piu' vicini, a te o
// alla fermata da cui si arriva. I dati sono dentro l'app (motore, PuntiUtili.kt): funziona anche senza rete.

/** La fermata da cui si apre. */
struct PostoAcqua: Hashable {
    let lat: Double
    let lon: Double
    let nome: String
}

struct AcquaVista: View {
    let da: PostoAcqua?
    @EnvironmentObject private var posizione: Posizione
    @State private var cosa: String
    @State private var vicini: [VocePunto]?
    @State private var inVista: [PuntoUtile] = []
    @State private var scelto: VocePunto?
    @State private var camera: MapCameraPosition = .automatic
    @State private var zona: MKCoordinateRegion?
    @State private var centrata = false

    /** [inizio]: "acqua", "bagni", "taxi" o "biglietti". */
    init(da: PostoAcqua?, inizio: String = "acqua") {
        self.da = da
        _cosa = State(initialValue: Prova.bagni ? "bagni" : inizio)
    }

    private var qui: (Double, Double)? {
        if let da { return (da.lat, da.lon) }
        guard let lat = posizione.lat, let lon = posizione.lon else { return nil }
        return (lat, lon)
    }

    /** La posizione cambia di pochi metri di continuo: l'elenco si rifa' ogni 20 metri circa. */
    private var chiave: String { cosa + (qui.map { "\(Int($0.0 * 5000)),\(Int($0.1 * 5000))" } ?? "") }

    var body: some View {
        let testi = TestiPunti.shared
        VStack(spacing: 0) {
            Picker(testi.TITOLO, selection: $cosa) {
                Text(testi.ACQUA).tag("acqua")
                Text(testi.BAGNI).tag("bagni")
                Text(testi.TAXI).tag("taxi")
                Text(testi.BIGLIETTI).tag("biglietti")
            }
            .pickerStyle(.segmented)
            .padding(.horizontal)
            .padding(.vertical, 8)
            mappa.frame(maxHeight: .infinity)
            List {
                if cosa == "taxi" {
                    VStack(alignment: .leading, spacing: 6) {
                        Button {
                            if let url = URL(string: "tel:" + PuntiUtiliKt.NUMERO_TAXI) { UIApplication.shared.open(url) }
                        } label: {
                            Text(testi.CHIAMA).bold().frame(maxWidth: .infinity, minHeight: 32)
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(Tavolozza.oro)
                        .foregroundStyle(Tavolozza.inchiostro)
                        .accessibilityIdentifier("chiama-taxi")
                        Text(testi.CHIAMA_NOTA).font(.footnote).foregroundStyle(.secondary)
                    }
                }
                if cosa == "biglietti" { Text(testi.BIGLIETTI_NOTA).font(.footnote).accessibilityIdentifier("nota-biglietti") }
                if let s = scelto { riga(s).listRowBackground(Tavolozza.oro.opacity(0.18)) }
                if let vicini {
                    if vicini.isEmpty { Text(testi.nessuno(cosa: cosa)).foregroundStyle(.secondary) }
                    ForEach(Array(vicini.enumerated()), id: \.offset) { _, v in
                        if v.lat != scelto?.lat || v.lon != scelto?.lon { riga(v) }
                    }
                } else {
                    Text(testi.SENZA_POSIZIONE).foregroundStyle(.secondary)
                }
                Text(testi.fonte(cosa: cosa)).font(.footnote).foregroundStyle(.secondary)
            }
            .listStyle(.plain)
            .frame(maxHeight: .infinity)
        }
        .navigationTitle(da?.nome ?? testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("schermo-acqua")
        .onAppear { if da == nil { posizione.avvia() } }
        .task(id: chiave) {
            guard let q = qui else { return }
            vicini = PuntiUtili.shared.vicini(cosa: cosa, lat: q.0, lon: q.1, quanti: 20, raggio: PuntiUtili.shared.raggio(cosa: cosa))
            guard !centrata else { return }
            centrata = true
            centra(q)
        }
        .onChange(of: cosa) { prima, adesso in
            scelto = nil
            guarda()
            // i posteggi dei taxi sono piu' lontani tra loro
            if prima == "taxi" || adesso == "taxi", let q = qui { centra(q) }
        }
    }

    private func centra(_ q: (Double, Double)) {
        let largo = cosa == "taxi" ? 0.024 : 0.008
        camera = .region(MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: q.0, longitude: q.1), span: MKCoordinateSpan(latitudeDelta: largo, longitudeDelta: largo)))
    }

    private func guarda() {
        guard let z = zona, z.span.latitudeDelta < 0.2 else {
            inVista = []
            return
        }
        inVista = PuntiUtili.shared.visibili(
            cosa: cosa, latSu: z.center.latitude + z.span.latitudeDelta / 2, lonSinistra: z.center.longitude - z.span.longitudeDelta / 2,
            latGiu: z.center.latitude - z.span.latitudeDelta / 2, lonDestra: z.center.longitude + z.span.longitudeDelta / 2, quanti: 150
        )
    }

    private var mappa: some View {
        Map(position: $camera) {
            UserAnnotation()
            if let da { Marker(da.nome, systemImage: "bus", coordinate: CLLocationCoordinate2D(latitude: da.lat, longitude: da.lon)).tint(Tavolozza.accento) }
            ForEach(Array(inVista.enumerated()), id: \.offset) { _, p in
                Annotation("", coordinate: CLLocationCoordinate2D(latitude: p.lat, longitude: p.lon)) {
                    let suo = scelto.map { $0.lat == p.lat && $0.lon == p.lon } ?? false
                    Button { tocca(p) } label: {
                        Image(systemName: Self.segno(p.tipo))
                            .font(.system(size: suo ? 18 : 12, weight: .bold))
                            .foregroundStyle(.white)
                            .frame(width: suo ? 38 : 26, height: suo ? 38 : 26)
                            .background(Self.colore(p.tipo), in: Circle())
                            .overlay(Circle().stroke(.white, lineWidth: 2))
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(p.nome.isEmpty ? PuntiUtiliKt.titoloPunto(tipo: p.tipo) : p.nome)
                }
            }
        }
        .mapControls { MapUserLocationButton() }
        .onMapCameraChange(frequency: .onEnd) { c in
            zona = c.region
            guarda()
        }
        .accessibilityIdentifier("mappa-punti")
    }

    private static func segno(_ tipo: String) -> String {
        switch tipo {
        case "bagno": return "toilet.fill"
        case "taxi": return "car.fill"
        case "metro": return "tram.fill"
        case "macchinetta", "biglietteria": return "ticket.fill"
        case "tabacchi": return "storefront.fill"
        case "edicola": return "newspaper.fill"
        default: return "drop.fill"
        }
    }

    private static func colore(_ tipo: String) -> Color {
        switch tipo {
        case "bagno": return .purple
        case "taxi": return Tavolozza.inchiostro
        // chi li vende di sicuro si distingue da chi di solito li vende
        case "metro", "macchinetta", "biglietteria": return .green
        case "tabacchi", "edicola": return .gray
        default: return .blue
        }
    }

    private func tocca(_ p: PuntoUtile) {
        let dove = qui ?? (p.lat, p.lon)
        scelto = PuntiUtili.shared.voce(p: p, lat: dove.0, lon: dove.1)
    }

    private func riga(_ v: VocePunto) -> some View {
        HStack(spacing: 10) {
            Image(systemName: Self.segno(v.tipo)).foregroundStyle(v.tipo == "taxi" ? Tavolozza.accento : Self.colore(v.tipo)).frame(width: 26)
            VStack(alignment: .leading, spacing: 2) {
                Text(v.titolo).bold()
                Text(v.distanza).font(.subheadline)
                if !v.note.isEmpty { Text(v.note).font(.footnote).foregroundStyle(.secondary) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
            .onTapGesture { scelto = v }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(v.perVoce)
            Button(TestiPunti.shared.NAVIGA) {
                if let url = URL(string: "https://maps.apple.com/?daddr=\(v.lat),\(v.lon)&dirflg=w") { UIApplication.shared.open(url) }
            }
            .buttonStyle(.borderless)
            .tint(Tavolozza.accento)
        }
        .accessibilityIdentifier("punto")
    }
}
