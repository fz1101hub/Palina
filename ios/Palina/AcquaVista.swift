import MapKit
import SwiftUI
import Motore

// "Acqua e bagni": nasoni, fontanelle e bagni pubblici piu' vicini, a te o alla fermata da cui si
// arriva. I dati sono dentro l'app (motore, PuntiUtili.kt): funziona anche senza rete.

/** La fermata da cui si apre. */
struct PostoAcqua: Hashable {
    let lat: Double
    let lon: Double
    let nome: String
}

struct AcquaVista: View {
    let da: PostoAcqua?
    @EnvironmentObject private var posizione: Posizione
    @State private var cosa = Prova.bagni ? "bagni" : "acqua"
    @State private var vicini: [VocePunto]?
    @State private var inVista: [PuntoUtile] = []
    @State private var scelto: VocePunto?
    @State private var camera: MapCameraPosition = .automatic
    @State private var zona: MKCoordinateRegion?
    @State private var centrata = false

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
            }
            .pickerStyle(.segmented)
            .padding(.horizontal)
            .padding(.vertical, 8)
            mappa.frame(maxHeight: .infinity)
            List {
                if let s = scelto { riga(s).listRowBackground(Tavolozza.oro.opacity(0.18)) }
                if let vicini {
                    if vicini.isEmpty { Text(testi.NESSUNO).foregroundStyle(.secondary) }
                    ForEach(Array(vicini.enumerated()), id: \.offset) { _, v in
                        if v.lat != scelto?.lat || v.lon != scelto?.lon { riga(v) }
                    }
                } else {
                    Text(testi.SENZA_POSIZIONE).foregroundStyle(.secondary)
                }
                Text(testi.FONTE).font(.footnote).foregroundStyle(.secondary)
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
            vicini = PuntiUtili.shared.vicini(cosa: cosa, lat: q.0, lon: q.1, quanti: 20, raggio: 1500)
            guard !centrata else { return }
            centrata = true
            camera = .region(MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: q.0, longitude: q.1), span: MKCoordinateSpan(latitudeDelta: 0.008, longitudeDelta: 0.008)))
        }
        .onChange(of: cosa) {
            scelto = nil
            guarda()
        }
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
                        Image(systemName: p.tipo == "bagno" ? "toilet.fill" : "drop.fill")
                            .font(.system(size: suo ? 18 : 12, weight: .bold))
                            .foregroundStyle(.white)
                            .frame(width: suo ? 38 : 26, height: suo ? 38 : 26)
                            .background(p.tipo == "bagno" ? Color.purple : Color.blue, in: Circle())
                            .overlay(Circle().stroke(.white, lineWidth: 2))
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(PuntiUtiliKt.titoloPunto(tipo: p.tipo))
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

    private func tocca(_ p: PuntoUtile) {
        let dove = qui ?? (p.lat, p.lon)
        scelto = PuntiUtili.shared.voce(p: p, lat: dove.0, lon: dove.1)
    }

    private func riga(_ v: VocePunto) -> some View {
        HStack(spacing: 10) {
            Image(systemName: v.tipo == "bagno" ? "toilet.fill" : "drop.fill").foregroundStyle(v.tipo == "bagno" ? Color.purple : Color.blue).frame(width: 26)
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
