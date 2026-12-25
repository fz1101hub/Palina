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
        let letto = GruppoWidget.statoMetro()
        completion(VoceMetro(date: Date(), stato: letto ?? (context.isPreview ? Self.esempio : nil), vecchio: false))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<VoceMetro>) -> Void) {
        guard let s = GruppoWidget.statoMetro() else {
            completion(Timeline(entries: [VoceMetro(date: Date(), stato: nil, vecchio: false)], policy: .never))
            return
        }
        let scade = Date(timeIntervalSince1970: Double(s.calcolato) / 1000).addingTimeInterval(Self.vale)
        let voci = scade > Date()
            ? [VoceMetro(date: Date(), stato: s, vecchio: false), VoceMetro(date: scade, stato: s, vecchio: true)]
            : [VoceMetro(date: Date(), stato: s, vecchio: true)]
        completion(Timeline(entries: voci, policy: .never))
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
