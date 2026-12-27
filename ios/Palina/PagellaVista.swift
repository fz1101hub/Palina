import SwiftUI
import Motore

// La pagella di una linea, nella sua schermata: chiusa e' una riga; aperta, i voti e il grafico ora
// per ora. I conti sono del motore (Pagella.kt).

/** Verde se quasi sempre in orario, oro a meta', rosso se di rado. */
private func coloreVoto(_ percento: Int) -> Color {
    if percento < 0 { return Color(.quaternaryLabel) }
    if percento >= 50 && percento < 75 { return Tavolozza.oro }
    let bene = percento >= 75
    return Color(uiColor: UIColor { aspetto in
        let scuro = aspetto.userInterfaceStyle == .dark
        if bene { return scuro ? UIColor(red: 0x81 / 255, green: 0xC7 / 255, blue: 0x84 / 255, alpha: 1) : UIColor(red: 0x2E / 255, green: 0x7D / 255, blue: 0x32 / 255, alpha: 1) }
        return scuro ? UIColor(red: 0xEF / 255, green: 0x9A / 255, blue: 0x9A / 255, alpha: 1) : UIColor(red: 0xC6 / 255, green: 0x28 / 255, blue: 0x28 / 255, alpha: 1)
    })
}

struct SchedaPagella: View {
    let lineaId: String
    let nome: String
    @State private var aperta = Prova.pagella
    @State private var letta = false
    @State private var pagella: PagellaLinea?
    @State private var quale = 0
    @State private var ora: Int?

    var body: some View {
        let testi = TestiPagella.shared
        DisclosureGroup(isExpanded: $aperta) {
            if !letta {
                ProgressView()
            } else if let p = pagella, !p.giorni.isEmpty {
                VStack(alignment: .leading, spacing: 10) {
                    Picker(testi.TITOLO, selection: $quale) {
                        ForEach(Array(p.giorni.enumerated()), id: \.offset) { i, g in Text(g.nome).tag(i) }
                    }
                    .pickerStyle(.segmented)
                    giorno(p.giorni[min(quale, p.giorni.count - 1)])
                    if p.postiInArrivo { Text(testi.IN_ARRIVO).font(.footnote).foregroundStyle(.secondary) }
                    Text(nota(p.fonte)).font(.caption2).foregroundStyle(.secondary)
                }
                .padding(.vertical, 6)
            } else {
                Text(testi.NESSUNO).foregroundStyle(.secondary)
            }
        } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text(testi.TITOLO).bold()
                Text(testi.APRI).font(.footnote).foregroundStyle(.secondary)
            }
        }
        .tint(Tavolozza.accento)
        .accessibilityIdentifier("pagella")
        // si scarica solo quando la si apre
        .task(id: aperta) {
            guard aperta, !letta else { return }
            pagella = try? await Pagella.shared.linea(lineaId: lineaId, nome: nome, adessoMs: Int64(Date().timeIntervalSince1970 * 1000))
            quale = pagella?.giorni.firstIndex { $0.oggi } ?? 0
            letta = true
        }
        .onChange(of: quale) { ora = nil }
    }

    /** La legenda, e da dove vengono i conti (con la maiuscola). */
    private func nota(_ fonte: String) -> String {
        let iniziale = String(fonte.prefix(1)).uppercased()
        return "\(TestiPagella.shared.LEGENDA) \(iniziale)\(String(fonte.dropFirst()))."
    }

    @ViewBuilder
    private func giorno(_ g: GiornoPagella) -> some View {
        let testi = TestiPagella.shared
        HStack(spacing: 24) {
            if g.puntualita > 0 { voto(Int(g.puntualita), testi.PUNTUALITA) }
            if g.posti > 0 { voto(Int(g.posti), testi.POSTI) }
        }
        if let c = g.consiglio { Text(c).font(.subheadline) }
        colonne(testi.PUNTUALITA, g.ore) { Int($0.puntuali) }
        if g.ore.contains(where: { $0.posti >= 0 }) { colonne(testi.POSTI, g.ore) { Int($0.posti) } }
        if let i = scelta(g) { Text(g.ore[i].perVoce).font(.subheadline.weight(.medium)).accessibilityIdentifier("ora-scelta") }
    }

    private func scelta(_ g: GiornoPagella) -> Int? {
        if let ora, ora < g.ore.count { return ora }
        return g.ore.firstIndex { $0.adesso }
    }

    private func voto(_ v: Int, _ etichetta: String) -> some View {
        HStack(spacing: 8) {
            Text("\(v)").font(.system(size: 36, weight: .black, design: .rounded)).foregroundStyle(coloreVoto(v * 10))
            Text(etichetta).font(.footnote)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(etichetta): \(v)/10")
    }

    /** Le colonne, una per ora: si toccano per leggere i numeri. */
    private func colonne(_ titolo: String, _ ore: [OraPagella], _ valore: @escaping (OraPagella) -> Int) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(titolo).font(.caption).foregroundStyle(.secondary)
            HStack(alignment: .bottom, spacing: 2) {
                ForEach(Array(ore.enumerated()), id: \.offset) { i, o in
                    let v = valore(o)
                    Button { ora = i } label: {
                        VStack(spacing: 2) {
                            GeometryReader { spazio in
                                VStack {
                                    Spacer(minLength: 0)
                                    UnevenRoundedRectangle(topLeadingRadius: 3, topTrailingRadius: 3).fill(coloreVoto(v))
                                        .frame(height: max(3, spazio.size.height * CGFloat(max(v, 3)) / 100))
                                }
                            }
                            // venti etichette non ci stanno: una ogni tre
                            Text(ore.count <= 8 || i % 3 == 0 ? o.etichetta : " ").font(.system(size: 10, weight: o.adesso ? .bold : .regular)).fixedSize()
                                .frame(maxWidth: .infinity).foregroundStyle(o.adesso ? Tavolozza.accento : .secondary)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .background(ora == i || (ora == nil && o.adesso) ? Tavolozza.oro.opacity(0.18) : .clear, in: RoundedRectangle(cornerRadius: 4))
                    .accessibilityLabel(o.perVoce)
                }
            }
            .frame(height: 84)
        }
    }
}
