import MapKit
import SwiftUI
import Motore

/**
 * La mappa dal vivo: tutti i bus e i tram col GPS nel pezzo di mappa che si guarda.
 * Quali sono e cosa dire lo decide il motore (MotoreMezzi); qui si disegnano. Si spegne
 * dalle Impostazioni.
 */
struct MappaDalVivoVista: View {
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var posizione: Posizione
    @EnvironmentObject private var navigazione: Navigazione
    @Environment(\.scenePhase) private var fase
    @State private var motore: MotoreMezzi?
    @State private var versione = -1
    @State private var stato: StatoMezziVicini?
    @State private var linea = ""
    @State private var scelto = ""
    @State private var zona: MKCoordinateRegion?
    @State private var giro = 0
    /** La prima posizione porta la mappa li'; poi solo il pulsante. */
    @State private var centrata = false
    @State private var camera: MapCameraPosition = .region(MKCoordinateRegion(
        center: CLLocationCoordinate2D(latitude: 41.9010, longitude: 12.5013),
        span: MKCoordinateSpan(latitudeDelta: 0.012, longitudeDelta: 0.012)
    ))

    var body: some View {
        VStack(spacing: 0) {
            filtro
            mappa
        }
        .navigationTitle(TestiMezziVicini.shared.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .principal) {
                VStack(spacing: 0) {
                    Text(TestiMezziVicini.shared.TITOLO).font(.headline)
                    if let testo = stato?.testo { Text(testo).font(.caption).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.8) }
                }
                .accessibilityElement(children: .combine)
            }
        }
        .safeAreaInset(edge: .bottom) { scheda }
        .onAppear {
            posizione.avvia()
            centra()
        }
        .onChange(of: posizione.lat) { centra() }
        // i mezzi ogni 15 secondi, solo con Palina davanti
        .task(id: "\(archivio.versione)#\(fase == .active)") {
            guard let orario = archivio.orario, fase == .active else { return }
            // un orario nuovo chiude quello di prima: ci vuole anche un motore nuovo
            let m = versione == archivio.versione ? (motore ?? MotoreMezzi(orario: orario)) : MotoreMezzi(orario: orario)
            motore = m
            versione = archivio.versione
            while !Task.isCancelled {
                await Davanti.aspetta()
                _ = try? await m.aggiorna()
                giro += 1
                try? await Task.sleep(nanoseconds: 15_000_000_000)
            }
        }
        .task(id: chiave) { await guarda() }
    }

    private var chiave: String {
        let c = zona?.center
        return "\(giro)#\(linea)#\(c?.latitude ?? 0),\(c?.longitude ?? 0),\(zona?.span.latitudeDelta ?? 0)"
    }

    private func centra() {
        guard !centrata, let lat = posizione.lat, let lon = posizione.lon else { return }
        centrata = true
        camera = .region(MKCoordinateRegion(
            center: CLLocationCoordinate2D(latitude: lat, longitude: lon),
            span: MKCoordinateSpan(latitudeDelta: 0.012, longitudeDelta: 0.012)
        ))
    }

    private func guarda() async {
        guard let motore, let z = zona else { return }
        let nuovo = try? await motore.visibili(
            latSu: z.center.latitude + z.span.latitudeDelta / 2, lonSinistra: z.center.longitude - z.span.longitudeDelta / 2,
            latGiu: z.center.latitude - z.span.latitudeDelta / 2, lonDestra: z.center.longitude + z.span.longitudeDelta / 2,
            quiLat: posizione.lat ?? .nan, quiLon: posizione.lon ?? .nan, linea: linea
        )
        if let nuovo, !Task.isCancelled { stato = nuovo }
    }

    /** Le linee che ci sono adesso; quella scelta resta anche se in questo momento non c'e'. */
    @ViewBuilder
    private var filtro: some View {
        let linee = Array((stato?.linee ?? []).prefix(40))
        if !linee.isEmpty || !linea.isEmpty {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    pillola(TestiMezziVicini.shared.TUTTE, scelta: linea.isEmpty) { linea = "" }
                    ForEach(linea.isEmpty || linee.contains(linea) ? linee : [linea] + linee, id: \.self) { l in
                        pillola(l, scelta: l == linea) { linea = l == linea ? "" : l }
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
            }
            .background(Color(.secondarySystemBackground))
        }
    }

    private func pillola(_ testo: String, scelta: Bool, _ azione: @escaping () -> Void) -> some View {
        Button(action: azione) {
            Text(testo)
                .font(.subheadline.weight(scelta ? .bold : .regular))
                .foregroundStyle(scelta ? Tavolozza.inchiostro : Color.primary)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(scelta ? Tavolozza.oro : Color(.tertiarySystemFill), in: Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(scelta ? .isSelected : [])
        .accessibilityIdentifier("linea-mappa")
    }

    private var mappa: some View {
        Map(position: $camera) {
            ForEach(stato?.mezzi ?? [], id: \.id) { m in
                Annotation("", coordinate: CLLocationCoordinate2D(latitude: m.lat, longitude: m.lon), anchor: .center) {
                    IconaMezzo(mezzo: m, scelto: m.id == scelto)
                        .onTapGesture { scelto = m.id }
                        .accessibilityLabel(m.perVoce)
                        .accessibilityAddTraits(.isButton)
                }
            }
            UserAnnotation()
        }
        .mapControls { MapUserLocationButton(); MapCompass() }
        .onMapCameraChange(frequency: .onEnd) { zona = $0.region }
        .accessibilityIdentifier("mappa-dal-vivo")
    }

    @ViewBuilder
    private var scheda: some View {
        if let m = stato?.mezzi.first(where: { $0.id == scelto }) {
            HStack(spacing: 10) {
                BadgeLinea(nome: m.linea, colore: m.colore, grande: true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(m.titolo).font(.subheadline.bold()).lineLimit(2)
                    if !m.sotto.isEmpty { Text(m.sotto).font(.caption).foregroundStyle(.secondary) }
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(m.perVoce)
                Spacer(minLength: 4)
                Button(TestiMezziVicini.shared.APRI) {
                    navigazione.percorso.append(.linea(RichiestaLinea(lineaId: m.lineaId, direzione: Int(m.direzione))))
                }
                .font(.subheadline.bold())
                .foregroundStyle(Tavolozza.accento)
            }
            .padding(12)
            .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14))
            .padding(10)
            .accessibilityIdentifier("mezzo-scelto")
        }
    }
}

/** Un mezzo: la linea in un cerchio del suo colore, con la freccia di dove va. */
private struct IconaMezzo: View {
    let mezzo: MezzoVicino
    let scelto: Bool

    var body: some View {
        let sfondo = scelto ? Tavolozza.oro : Color(argb: mezzo.colore)
        ZStack {
            if mezzo.rotta >= 0 {
                Image(systemName: "location.north.fill")
                    .font(.system(size: 12))
                    .foregroundStyle(sfondo)
                    .offset(y: scelto ? -21 : -17)
                    .rotationEffect(.degrees(mezzo.rotta))
            }
            Text(mezzo.linea)
                .font(.caption2.bold())
                .lineLimit(1)
                .minimumScaleFactor(0.5)
                .foregroundStyle(scelto ? Tavolozza.inchiostro : .white)
                .padding(.horizontal, 2)
                .frame(width: scelto ? 36 : 28, height: scelto ? 36 : 28)
                .background(sfondo, in: Circle())
                .overlay(Circle().stroke(.white, lineWidth: 2))
        }
        .opacity(mezzo.vecchio ? 0.5 : 1)
        .contentShape(Circle())
    }
}
