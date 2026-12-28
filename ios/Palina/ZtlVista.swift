import MapKit
import SwiftUI
import Motore

// "ZTL e blocchi del traffico": quali ZTL sono attive adesso, dove sono, e la prossima domenica
// ecologica. Gli orari e i testi vengono dal motore (Ztl.kt), uguali su Android.

private let rossoZtl = Color(red: 0xC6 / 255, green: 0x28 / 255, blue: 0x28 / 255)
private let verdeZtl = Color(red: 0x2E / 255, green: 0x7D / 255, blue: 0x32 / 255)

/** Il rosso e il verde dello stato, leggibili anche sul tema scuro. */
private func coloreZtl(_ attiva: Bool) -> Color {
    Color(uiColor: UIColor { aspetto in
        let scuro = aspetto.userInterfaceStyle == .dark
        if attiva { return scuro ? UIColor(red: 0xEF / 255, green: 0x9A / 255, blue: 0x9A / 255, alpha: 1) : UIColor(rossoZtl) }
        return scuro ? UIColor(red: 0x81 / 255, green: 0xC7 / 255, blue: 0x84 / 255, alpha: 1) : UIColor(verdeZtl)
    })
}

struct ZtlVista: View {
    @EnvironmentObject private var posizione: Posizione
    @ObservedObject private var mattina = Mattina.condivisa
    @Environment(\.openURL) private var apri
    @State private var s: SchermataZtl?
    @State private var camera: MapCameraPosition = .region(MKCoordinateRegion(
        center: CLLocationCoordinate2D(latitude: 41.8955, longitude: 12.4830), span: MKCoordinateSpan(latitudeDelta: 0.045, longitudeDelta: 0.05)
    ))

    var body: some View {
        let testi = TestiZtl.shared
        ScrollViewReader { vista in
            List {
                if let s {
                    if let qui = s.qui { Section { Text(qui).font(.subheadline.weight(.medium)).accessibilityIdentifier("qui-ztl") } }
                    if s.bloccoVicino { blocco(s, true) }
                    if let smog = s.smog {
                        Section {
                            Text(smog).bold()
                            if let u = s.smogUrl { Button(testi.PAGINA) { vai(u) } }
                        }.listRowBackground(Tavolozza.oro.opacity(0.18))
                    }
                    if let t = s.straordinario { Section { Text(t) }.listRowBackground(Tavolozza.oro.opacity(0.18)) }
                    Section { mappa(s).frame(height: 260).listRowInsets(EdgeInsets()) }
                    Section {
                        ForEach(s.schede, id: \.codice) { z in riga(z) }
                    } footer: { Text(testi.NOTA) }
                    Section("Fascia Verde") {
                        Text(s.fasciaVerde)
                        Button(testi.PAGINA) { vai(Ztl.shared.PAGINA_FASCIA_VERDE) }
                    }
                    if !s.bloccoVicino, s.bloccoTitolo != nil { blocco(s, false) }
                    Section {
                        InterruttoreServizio(titolo: testi.SERA_PRIMA, testo: testi.SERA_PRIMA_NOTA, acceso: mattina.avvisoBlocco, codice: "avviso-blocco") { mattina.impostaAvvisoBlocco($0) }
                        if mattina.avvisoBlocco { RigaOraNotifica(voce: OrariNotifiche.companion.BLOCCO) }
                    }
                    .id("avviso-blocco")
                    Section {
                        Button(testi.PAGINA) { vai(Ztl.shared.PAGINA) }
                    } footer: { Text(s.fonte) }
                } else {
                    ProgressView()
                }
            }
            .listStyle(.insetGrouped)
            .task(id: s == nil) {
                guard Prova.infondo, s != nil else { return }
                try? await Task.sleep(nanoseconds: 1_500_000_000)
                vista.scrollTo("avviso-blocco", anchor: .bottom)
            }
        }
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("schermo-ztl")
        .onAppear { posizione.avvia() }
        // l'ora passa: una ZTL si accende o si spegne mentre si guarda
        .task(id: chiave) {
            while !Task.isCancelled {
                await Davanti.aspetta()
                s = try? await MotoreZtl().schermata(lat: posizione.lat ?? .nan, lon: posizione.lon ?? .nan, adessoMs: Int64(Date().timeIntervalSince1970 * 1000))
                try? await Task.sleep(nanoseconds: 60_000_000_000)
            }
        }
    }

    /** Ci si e' spostati di una cinquantina di metri: si ricontrolla dove si e'. */
    private var chiave: String { "\(Int((posizione.lat ?? 0) * 2000)),\(Int((posizione.lon ?? 0) * 2000))" }

    private func vai(_ indirizzo: String) { if let u = URL(string: indirizzo) { apri(u) } }

    @ViewBuilder
    private func blocco(_ s: SchermataZtl, _ vicino: Bool) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 4) {
                Text(s.bloccoTitolo ?? "").bold()
                Text(s.bloccoTesto ?? "").font(.subheadline)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("blocco")
            if let u = s.bloccoUrl { Button(TestiZtl.shared.DETTAGLI) { vai(u) } }
        }
        .listRowBackground(vicino ? Tavolozza.oro.opacity(0.18) : nil)
    }

    private func mappa(_ s: SchermataZtl) -> some View {
        Map(position: $camera) {
            UserAnnotation()
            ForEach(Array(s.contorni.enumerated()), id: \.offset) { _, c in
                MapPolygon(coordinates: c.punti.map { CLLocationCoordinate2D(latitude: $0.lat, longitude: $0.lon) })
                    .foregroundStyle((c.attiva ? rossoZtl : verdeZtl).opacity(c.attiva ? 0.28 : 0.12))
                    .stroke(c.attiva ? rossoZtl : verdeZtl, lineWidth: 2)
            }
        }
        .mapControls { MapUserLocationButton() }
        .accessibilityIdentifier("mappa-ztl")
    }

    private func riga(_ z: SchedaZtl) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Circle().fill(coloreZtl(z.attiva)).frame(width: 12, height: 12).padding(.top, 5)
            VStack(alignment: .leading, spacing: 2) {
                Text(z.nome).bold()
                Text(z.stato).font(.subheadline.bold()).foregroundStyle(coloreZtl(z.attiva))
                ForEach(Array(z.orari.enumerated()), id: \.offset) { _, o in Text(o).font(.footnote) }
                Text(z.chi).font(.footnote).foregroundStyle(.secondary)
            }
        }
        .listRowBackground(z.dentro ? Tavolozza.oro.opacity(0.16) : nil)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(z.perVoce)
        .accessibilityIdentifier("ztl-" + z.codice)
    }
}
