import SwiftUI
import UIKit
import Motore

/*
 * "Mappa della metro": lo schema della rete su ferro disegnato per Palina (motore, MappaRete.kt). Si
 * ingrandisce con le dita, si tocca una stazione per i tempi, e quello che non passa e' tratteggiato.
 */
struct MappaReteVista: View {
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var navigazione: Navigazione
    @State private var disegno = MappaRete.shared.vuota()
    @State private var scelta: StazioneMappa?

    var body: some View {
        let testi = TestiMappaRete.shared
        GeometryReader { g in
            VStack(spacing: 0) {
                FoglioRete(disegno: disegno) { apri($0) }
                    .frame(height: g.size.height * 0.62)
                Divider()
                List {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(disegno.stato?.riassunto ?? testi.SOTTO).bold()
                        Text(testi.TOCCA).font(.footnote).foregroundStyle(.secondary)
                    }
                    // prima quello che non va
                    ForEach((disegno.stato?.linee ?? []).filter { ["ferma", "stazione", "avviso"].contains($0.codice) }, id: \.lineaId) { l in
                        riga(l.nome, l.dettaglio.isEmpty ? l.stato : l.stato + ". " + l.dettaglio, l.codice == "ferma")
                    }
                    if !disegno.senzaCorse.isEmpty {
                        Section(testi.SENZA_CORSE) {
                            ForEach(disegno.senzaCorse, id: \.id) { l in riga(l.nome, l.testo, true) }
                        }
                    }
                    Section {
                        if let pagina = URL(string: testi.PAGINA_ATAC) {
                            Link(testi.UFFICIALE, destination: pagina).foregroundStyle(Tavolozza.accento).accessibilityIdentifier("mappa-ufficiale")
                        }
                    } footer: {
                        Text(testi.NOTA)
                    }
                    // le stazioni anche in elenco: chi usa VoiceOver non puo' toccare un disegno
                    Section(testi.STAZIONI) {
                        ForEach(Array(MappaRete.shared.inElenco(d: disegno).enumerated()), id: \.offset) { _, s in
                            Button { apri(s) } label: {
                                Text(s.chiusa ? s.nome + " · " + tx("chiusa") : s.nome).foregroundStyle(s.chiusa ? Tavolozza.accento : Color.primary)
                            }
                            .accessibilityLabel(s.perVoce)
                        }
                    }
                }
                .listStyle(.plain)
            }
        }
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .confirmationDialog(scelta?.nome ?? "", isPresented: Binding(get: { scelta != nil }, set: { if !$0 { scelta = nil } }), titleVisibility: .visible) {
            if let s = scelta {
                ForEach(Array(MappaRete.shared.scelte(s: s).enumerated()), id: \.offset) { _, c in
                    Button((c.second as String?) ?? "") { vai((c.first as String?) ?? "") }
                }
            }
            Button(tx("Annulla"), role: .cancel) { }
        }
        .task(id: archivio.versione) {
            while !Task.isCancelled {
                await Davanti.aspetta()
                if let nuovo = try? await MappaRete.shared.carica(orario: archivio.orario) { disegno = nuovo }
                try? await Task.sleep(nanoseconds: 5 * 60 * 1_000_000_000)
            }
        }
        .accessibilityIdentifier("schermo-rete")
    }

    private func riga(_ nome: String, _ testo: String, _ ferma: Bool) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(nome).bold()
            Text(testo).font(.footnote).foregroundStyle(ferma ? Tavolozza.accento : .secondary)
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("linea-rete")
    }

    private func apri(_ s: StazioneMappa) {
        let scelte = MappaRete.shared.scelte(s: s)
        if scelte.count == 1, let id = scelte.first?.first as String? { vai(id) } else if !scelte.isEmpty { scelta = s }
    }

    private func vai(_ id: String) {
        scelta = nil
        guard !id.isEmpty else { return }
        navigazione.percorso.append(.fermata(id))
    }
}

/** Il foglio che si sposta e si ingrandisce. */
private struct FoglioRete: View {
    let disegno: DisegnoMappa
    let tocca: (StazioneMappa) -> Void
    @Environment(\.colorScheme) private var aspetto
    /** Rispetto al foglio intero; aprendola si vede il centro, con le scritte gia' leggibili. */
    @State private var zoom: CGFloat = 2.6
    /** Il punto del foglio che sta al centro dello schermo. */
    @State private var centro = CGPoint(x: 600, y: 590)
    /** Com'erano quando le dita si sono appoggiate. */
    @State private var zoomPrima: CGFloat?
    @State private var centroPrima: CGPoint?

    private static let massimo: CGFloat = 6

    var body: some View {
        GeometryReader { g in
            let spazio = g.size
            Canvas { contesto, misura in
                disegna(&contesto, misura)
            }
            .background(Colori(scuro: aspetto == .dark).fondo)
            .contentShape(Rectangle())
            .onTapGesture(count: 2, coordinateSpace: .local) { p in
                let x = foglio(p, spazio)
                withAnimation(.easeOut(duration: 0.2)) {
                    zoom = zoom >= Self.massimo * 0.8 ? 1 : min(zoom * 1.8, Self.massimo)
                    let s = scala(spazio)
                    centro = CGPoint(x: x.x - (p.x - spazio.width / 2) / s, y: x.y - (p.y - spazio.height / 2) / s)
                    ferma(spazio)
                }
            }
            .onTapGesture(coordinateSpace: .local) { p in
                let x = foglio(p, spazio)
                // un polpastrello: 26 punti intorno
                if let s = MappaRete.shared.tocca(d: disegno, x: Double(x.x), y: Double(x.y), raggio: Double(26 / scala(spazio))) { tocca(s) }
            }
            .gesture(
                DragGesture(minimumDistance: 5)
                    .onChanged { v in
                        guard zoomPrima == nil else { return }
                        let prima = centroPrima ?? centro
                        centroPrima = prima
                        let s = scala(spazio)
                        centro = CGPoint(x: prima.x - v.translation.width / s, y: prima.y - v.translation.height / s)
                        ferma(spazio)
                    }
                    .onEnded { _ in centroPrima = nil }
            )
            .simultaneousGesture(
                MagnifyGesture()
                    .onChanged { v in
                        if zoomPrima == nil {
                            zoomPrima = zoom
                            centroPrima = centro
                        }
                        guard let z = zoomPrima, let c = centroPrima else { return }
                        let dx = v.startLocation.x - spazio.width / 2
                        let dy = v.startLocation.y - spazio.height / 2
                        let s0 = scala(spazio, z)
                        // il punto sotto le dita resta sotto le dita
                        zoom = min(max(z * v.magnification, 1), Self.massimo)
                        let s1 = scala(spazio)
                        centro = CGPoint(x: c.x + dx / s0 - dx / s1, y: c.y + dy / s0 - dy / s1)
                        ferma(spazio)
                    }
                    .onEnded { _ in
                        zoomPrima = nil
                        centroPrima = nil
                    }
            )
            .onAppear { ferma(spazio) }
            .onChange(of: spazio) { ferma(spazio) }
        }
        .clipped()
        .accessibilityElement()
        .accessibilityLabel(TestiMappaRete.shared.TITOLO)
        .accessibilityIdentifier("mappa-rete")
    }

    private func scala(_ spazio: CGSize, _ z: CGFloat? = nil) -> CGFloat {
        guard spazio.width > 0, spazio.height > 0 else { return 1 }
        return min(spazio.width / CGFloat(disegno.larghezza), spazio.height / CGFloat(disegno.altezza)) * (z ?? zoom)
    }

    /** Il punto del foglio sotto un punto dello schermo. */
    private func foglio(_ p: CGPoint, _ spazio: CGSize) -> CGPoint {
        let s = scala(spazio)
        return CGPoint(x: centro.x + (p.x - spazio.width / 2) / s, y: centro.y + (p.y - spazio.height / 2) / s)
    }

    /** Non si esce dal foglio. */
    private func ferma(_ spazio: CGSize) {
        let s = scala(spazio)
        let mx = min(spazio.width / 2 / s, CGFloat(disegno.larghezza) / 2)
        let my = min(spazio.height / 2 / s, CGFloat(disegno.altezza) / 2)
        centro.x = min(max(centro.x, mx), CGFloat(disegno.larghezza) - mx)
        centro.y = min(max(centro.y, my), CGFloat(disegno.altezza) - my)
    }

    private struct Colori {
        let fondo: Color
        let testo: Color
        let tenue: Color
        let acqua: Color
        let rosso: Color

        private let scuro: Bool

        /** Con il tema scuro i colori troppo scuri si schiariscono. */
        func linea(_ colore: Int64) -> Color { Color(argb: MappaReteKt.coloreSulFoglio(colore: colore, scuro: scuro)) }

        init(scuro: Bool) {
            self.scuro = scuro
            fondo = scuro ? Color(argb: 0xFF15131A) : .white
            testo = scuro ? Color(argb: 0xFFF1EEF5) : Color(argb: 0xFF1D1B20)
            tenue = scuro ? Color(argb: 0xFFA8A3B0) : Color(argb: 0xFF6B6670)
            acqua = scuro ? Color(argb: 0xFF22384A) : Color(argb: 0xFFD6E8F5)
            rosso = scuro ? Color(argb: 0xFFFF8A80) : Color(argb: 0xFFC62828)
        }
    }

    private func via(_ punti: [PuntoMappa]) -> Path {
        var p = Path()
        p.addLines(punti.map { CGPoint(x: $0.x, y: $0.y) })
        return p
    }

    private func disegna(_ c: inout GraphicsContext, _ misura: CGSize) {
        let col = Colori(scuro: aspetto == .dark)
        let s = scala(misura)
        c.translateBy(x: misura.width / 2 - centro.x * s, y: misura.height / 2 - centro.y * s)
        c.scaleBy(x: s, y: s)
        c.stroke(via(disegno.tevere), with: .color(col.acqua), style: StrokeStyle(lineWidth: 16, lineCap: .round, lineJoin: .round))
        for t in disegno.tracce {
            c.stroke(
                via(t.punti), with: .color(col.linea(t.colore)),
                style: StrokeStyle(lineWidth: t.spessore, lineCap: t.ferma ? .butt : .round, lineJoin: .round, dash: t.ferma ? [6, 5] : [])
            )
        }
        for st in disegno.stazioni where !st.tram && st.colore != 0 {
            let cerchio = Path(ellipseIn: CGRect(x: st.x - st.raggio, y: st.y - st.raggio, width: st.raggio * 2, height: st.raggio * 2))
            c.fill(cerchio, with: .color(col.fondo))
            c.stroke(cerchio, with: .color(col.linea(st.colore)), lineWidth: 1.7)
        }
        for i in disegno.scambi {
            var p = Path()
            p.move(to: CGPoint(x: i.x1, y: i.y1))
            // una riga lunga zero non si disegna
            p.addLine(to: CGPoint(x: i.x2, y: i.y2 + 0.01))
            c.stroke(p, with: .color(col.testo), style: StrokeStyle(lineWidth: 17, lineCap: .round))
            c.stroke(p, with: .color(col.fondo), style: StrokeStyle(lineWidth: 12, lineCap: .round))
        }
        for st in disegno.stazioni where st.tram {
            let quadro = Path(CGRect(x: st.x - st.raggio, y: st.y - st.raggio, width: st.raggio * 2, height: st.raggio * 2))
            c.fill(quadro, with: .color(col.fondo))
            c.stroke(quadro, with: .color(col.linea(st.colore)), lineWidth: 1.6)
        }
        for st in disegno.stazioni where st.chiusa {
            var p = Path()
            p.move(to: CGPoint(x: st.x - 7, y: st.y - 7))
            p.addLine(to: CGPoint(x: st.x + 7, y: st.y + 7))
            p.move(to: CGPoint(x: st.x - 7, y: st.y + 7))
            p.addLine(to: CGPoint(x: st.x + 7, y: st.y - 7))
            c.stroke(p, with: .color(col.rosso), style: StrokeStyle(lineWidth: 3.4, lineCap: .round))
        }
        for t in disegno.targhe {
            let riquadro = Path(roundedRect: CGRect(x: t.x - t.larghezza / 2, y: t.y - 10, width: t.larghezza, height: 20), cornerRadius: 5)
            c.fill(riquadro, with: .color(t.ferma ? col.fondo : col.linea(t.colore)))
            if t.ferma { c.stroke(riquadro, with: .color(col.rosso), lineWidth: 2) }
        }
        // le scritte con un alone del colore del foglio: si leggono anche sopra una linea
        c.withCGContext { tela in
            UIGraphicsPushContext(tela)
            for st in disegno.stazioni { if let t = st.scritta { scrivi(t, col) } }
            for t in disegno.scritte { scrivi(t, col) }
            for t in disegno.targhe {
                let font = UIFont.systemFont(ofSize: 12.5, weight: .bold)
                let testo = NSAttributedString(string: t.testo, attributes: [.font: font, .foregroundColor: UIColor(t.ferma ? col.rosso : Color(argb: t.coloreTesto))])
                testo.draw(at: CGPoint(x: t.x - testo.size().width / 2, y: t.y + 4.5 - font.ascender))
            }
            UIGraphicsPopContext()
        }
    }

    private func scrivi(_ t: ScrittaMappa, _ col: Colori) {
        let font = UIFont.systemFont(ofSize: t.corpo, weight: t.peso >= 700 ? .bold : t.peso >= 600 ? .semibold : .regular)
        for (i, riga) in t.righe.enumerated() {
            // il bordo e' in percentuale del corpo: tre punti
            let alone = NSAttributedString(string: riga, attributes: [.font: font, .strokeColor: UIColor(col.fondo), .strokeWidth: 300 / t.corpo])
            let testo = NSAttributedString(string: riga, attributes: [.font: font, .foregroundColor: UIColor(t.tenue ? col.tenue : col.testo)])
            let largo = testo.size().width
            let x = t.lato == "d" ? t.x : t.lato == "s" ? t.x - largo : t.x - largo / 2
            let punto = CGPoint(x: x, y: t.y + Double(i) * (t.corpo + 0.5) - font.ascender)
            alone.draw(at: punto)
            testo.draw(at: punto)
        }
    }
}
