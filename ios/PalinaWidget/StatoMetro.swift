import SwiftUI
import WidgetKit

/** Lo stato della metro: sei linee a colpo d'occhio, come lo lascia l'app (con l'ora). */
struct VoceMetro: TimelineEntry {
    let date: Date
    let stato: StatoMetroWidget?
    /** Calcolato da troppo tempo: potrebbe non essere piu' vero. */
    let vecchio: Bool
}

struct FornitoreMetro: TimelineProvider {
    /** Dopo tre ore senza aggiornamenti non si dice piu' "regolare". */
    private static let vale: TimeInterval = 3 * 3600

    func placeholder(in context: Context) -> VoceMetro { VoceMetro(date: Date(), stato: Self.esempio, vecchio: false) }

    func getSnapshot(in context: Context, completion: @escaping (VoceMetro) -> Void) {
        guard let letto = GruppoWidget.statoMetro() else {
            completion(VoceMetro(date: Date(), stato: context.isPreview ? Self.esempio : nil, vecchio: false))
            return
        }
        completion(Self.voce(letto, Date()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<VoceMetro>) -> Void) {
        guard let s = GruppoWidget.statoMetro() else {
            completion(Timeline(entries: [VoceMetro(date: Date(), stato: nil, vecchio: false)], policy: .never))
            return
        }
        let ora = Date()
        let scade = Self.scade(s)
        // si ridisegna quando una linea chiude o riapre, e quando lo stato e' troppo vecchio
        let cambi = Set(s.linee.compactMap(\.cambia)).map { Date(timeIntervalSince1970: Double($0) / 1000) }.filter { $0 > ora && $0 < scade }
        let momenti = [ora] + (cambi + (scade > ora ? [scade] : [])).sorted()
        completion(Timeline(entries: momenti.map { Self.voce(s, $0) }, policy: .never))
    }

    private static func scade(_ s: StatoMetroWidget) -> Date { Date(timeIntervalSince1970: Double(s.calcolato) / 1000).addingTimeInterval(vale) }

    /** Lo stato [s] come va mostrato alle [quando]. */
    private static func voce(_ s: StatoMetroWidget, _ quando: Date) -> VoceMetro {
        var allora = s
        allora.linee = s.linee.map { $0.alle(Int64(quando.timeIntervalSince1970 * 1000)) }
        return VoceMetro(date: quando, stato: allora, vecchio: quando >= scade(s))
    }

    private static func linea(_ nome: String, _ sigla: String, _ colore: Int64) -> LineaMetroWidget {
        LineaMetroWidget(id: sigla, nome: nome, sigla: sigla, colore: colore, codice: "regolare", stato: "", segno: "✓", coloreStato: 0xFF2E7D32, voce: nome)
    }

    static let esempio = StatoMetroWidget(
        titolo: NSLocalizedString("Stato della metro", comment: ""), ora: "18:34", riassunto: "", calcolato: 0,
        linee: [
            linea("Metro A", "A", 0xFFF68B1F), linea("Metro B", "B", 0xFF0072BC), linea("Metro B1", "B1", 0xFF0072BC),
            linea("Metro C", "C", 0xFF00954C), linea("Metromare", "MM", 0xFF00A6D6), linea("Roma Nord", "RN", 0xFF7A5CA8),
        ]
    )
}

struct WidgetStatoMetro: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "palina-metro", provider: FornitoreMetro()) { voce in
            VistaStatoMetro(voce: voce)
        }
        .configurationDisplayName(Text("Stato della metro"))
        .description(Text("Metro A, B, B1 e C, Metromare e Roma Nord: regolari, interrotte o con stazioni chiuse"))
        .supportedFamilies([.systemSmall, .systemMedium, .accessoryRectangular])
    }
}

struct VistaStatoMetro: View {
    let voce: VoceMetro
    @Environment(\.colorScheme) private var schema
    @Environment(\.widgetFamily) private var famiglia

    private var apri: String { NSLocalizedString("Apri Palina per aggiornare", comment: "") }

    var body: some View {
        let scuro = schema == .dark
        let accento = scuro ? Color.oroPalina : Color(hex: 0x8A5A00)
        let testo = scuro ? Color(hex: 0xF4EFEA) : Color(hex: 0x1C1715)
        let tenue = scuro ? Color(hex: 0xB9B1AB) : Color(hex: 0x5F5751)
        let linee = voce.stato?.linee ?? []
        Group {
            if famiglia == .accessoryRectangular {
                VStack(alignment: .leading, spacing: 1) {
                    Text(voce.stato?.titolo ?? "Palina").font(.headline).lineLimit(1).widgetAccentable()
                    if linee.isEmpty || voce.vecchio {
                        Text(apri).font(.caption2).lineLimit(2)
                    } else {
                        Text(linee.prefix(4).map { $0.sigla + " " + $0.segno }.joined(separator: "  ")).font(.caption.bold()).lineLimit(1).minimumScaleFactor(0.8)
                        Text(voce.stato?.riassunto ?? "").font(.caption2).lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(alignment: .firstTextBaseline) {
                        Text((voce.stato?.titolo ?? "Palina").uppercased())
                            .font(.system(size: 11, weight: .bold)).tracking(1).foregroundStyle(accento)
                            .lineLimit(famiglia == .systemSmall ? 2 : 1).minimumScaleFactor(0.8)
                        Spacer(minLength: 2)
                        Text(voce.stato?.ora ?? "").font(.system(size: 11)).foregroundStyle(tenue)
                    }
                    if linee.isEmpty {
                        Spacer(minLength: 0)
                        Text(apri).font(.caption).foregroundStyle(tenue)
                    } else {
                        let colonne = Array(repeating: GridItem(.flexible(), spacing: 6, alignment: .leading), count: famiglia == .systemSmall ? 2 : 3)
                        Spacer(minLength: 0)
                        LazyVGrid(columns: colonne, alignment: .leading, spacing: famiglia == .systemSmall ? 6 : 12) {
                            ForEach(linee, id: \.id) { l in
                                HStack(spacing: 6) {
                                    Text(l.sigla)
                                        .font(.system(size: 14, weight: .bold)).foregroundStyle(.white).lineLimit(1)
                                        .padding(.horizontal, 4)
                                        .frame(minWidth: 34, minHeight: 25)
                                        .background(Color(argb: l.colore), in: RoundedRectangle(cornerRadius: 6))
                                    Text(voce.vecchio ? "?" : l.segno).font(.system(size: 16, weight: .bold)).foregroundStyle(voce.vecchio ? tenue : colore(l, scuro))
                                }
                                .accessibilityElement(children: .ignore)
                                .accessibilityLabel(voce.vecchio ? l.nome : l.voce)
                            }
                        }
                    }
                    Spacer(minLength: 0)
                    if famiglia == .systemMedium || voce.vecchio {
                        Text(voce.vecchio ? apri : voce.stato?.riassunto ?? "").font(.system(size: 12.5)).foregroundStyle(testo).lineLimit(1).minimumScaleFactor(0.8)
                    }
                }
            }
        }
        .widgetURL(URL(string: "palina://stato"))
        .containerBackground(for: .widget) { famiglia == .accessoryRectangular ? Color.clear : (scuro ? Color(hex: 0x050404) : .white) }
    }

    private func colore(_ l: LineaMetroWidget, _ scuro: Bool) -> Color {
        guard scuro else { return Color(argb: l.coloreStato) }
        switch l.codice {
        case "regolare": return Color(hex: 0x81C784)
        case "avviso", "stazione": return .oroPalina
        case "ferma": return Color(hex: 0xEF9A9A)
        default: return Color(hex: 0xB9B1AB)
        }
    }
}
