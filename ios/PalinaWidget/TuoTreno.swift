import SwiftUI
import WidgetKit

/** "Il tuo treno": il prossimo che si prende, come va e quando Palina lo ha guardato. */
struct VoceTuoTreno: TimelineEntry {
    let date: Date
    let treno: VoceTrenoWidget?
}

struct FornitoreTreno: TimelineProvider {
    /** Come nel motore (TrenoAdesso.kt): da un'ora prima bisogna averlo guardato, e quello che si e' visto vale mezz'ora. */
    static let guardaDa: Int64 = 3_600_000
    static let vale: Int64 = 30 * 60_000

    static let esempio = VoceTrenoWidget(
        titolo: "Metromare 07:48", sotto: "Acilia → Porta San Paolo", fermataId: "", parte: Int64(Date().timeIntervalSince1970 * 1000) + 1_500_000, ritardo: 6,
        codice: "ritardo", breve: "+6 min", testo: "", guardato: Int64(Date().timeIntervalSince1970 * 1000)
    )

    func placeholder(in context: Context) -> VoceTuoTreno { VoceTuoTreno(date: Date(), treno: Self.esempio) }

    func getSnapshot(in context: Context, completion: @escaping (VoceTuoTreno) -> Void) {
        completion(Self.voce(GruppoWidget.treni(), Date()) ?? VoceTuoTreno(date: Date(), treno: context.isPreview ? Self.esempio : nil))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<VoceTuoTreno>) -> Void) {
        let treni = GruppoWidget.treni()
        let ora = Date()
        // si ridisegna quando un treno e' passato, quando bisognava averlo guardato e quando non lo si sa piu'
        let cambi = treni.flatMap { [$0.finoA, $0.parte - Self.guardaDa, $0.guardato + Self.vale] }
            .map { Date(timeIntervalSince1970: Double($0) / 1000 + 1) }.filter { $0 > ora && $0 < ora.addingTimeInterval(3 * 86_400) }
        // a mezzanotte "Domani" diventa "Oggi"
        let mezzanotti = (1...3).compactMap { Self.calendario.date(byAdding: .day, value: $0, to: Self.calendario.startOfDay(for: ora)) }
        let momenti = [ora] + Set(cambi + mezzanotti).sorted().prefix(20)
        completion(Timeline(entries: momenti.map { Self.voce(treni, $0) ?? VoceTuoTreno(date: $0, treno: nil) }, policy: .never))
    }

    private static func voce(_ treni: [VoceTrenoWidget], _ quando: Date) -> VoceTuoTreno? {
        let ms = Int64(quando.timeIntervalSince1970 * 1000)
        return treni.filter { $0.finoA > ms }.min { $0.parte < $1.parte }.map { VoceTuoTreno(date: quando, treno: $0) }
    }

    /** Gli orari dei treni sono di Roma, anche con l'iPhone su un altro fuso. */
    static let calendario: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "Europe/Rome") ?? .current
        return c
    }()
}

struct WidgetTuoTreno: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "palina-treno", provider: FornitoreTreno()) { voce in VistaTuoTreno(voce: voce) }
            .configurationDisplayName(Text("Il tuo treno"))
            .description(Text("Il treno che segui: se è in orario, in ritardo o soppresso, senza aprire l'app"))
            .supportedFamilies([.systemSmall, .systemMedium, .accessoryRectangular, .accessoryInline])
    }
}

struct VistaTuoTreno: View {
    let voce: VoceTuoTreno
    @Environment(\.colorScheme) private var schema
    @Environment(\.widgetFamily) private var famiglia

    private func testo(_ chiave: String) -> String { NSLocalizedString(chiave, comment: "") }

    private var ms: Int64 { Int64(voce.date.timeIntervalSince1970 * 1000) }

    /** Non lo si e' guardato, e ormai bisognava; o lo si e' guardato da troppo tempo. */
    private func vecchio(_ t: VoceTrenoWidget) -> Bool {
        t.guardato == 0 ? t.parte - ms < FornitoreTreno.guardaDa : ms - t.guardato > FornitoreTreno.vale && t.codice != "problema"
    }

    private func stato(_ t: VoceTrenoWidget) -> String { vecchio(t) && t.guardato == 0 ? testo("Non si sa") : t.breve }

    private func nota(_ t: VoceTrenoWidget) -> String {
        if vecchio(t) { return testo("Apri Palina per vedere come va") }
        if t.guardato == 0 { return testo("È presto: guardo come va quando manca meno.") }
        if !t.testo.isEmpty { return t.testo }
        let f = DateFormatter()
        f.timeZone = FornitoreTreno.calendario.timeZone
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "HH:mm"
        return testo("Guardato alle {0}.").replacingOccurrences(of: "{0}", with: f.string(from: Date(timeIntervalSince1970: Double(t.guardato) / 1000)))
    }

    private func giorno(_ t: VoceTrenoWidget) -> String {
        let quando = Date(timeIntervalSince1970: Double(t.parte) / 1000)
        let c = FornitoreTreno.calendario
        let giorni = c.dateComponents([.day], from: c.startOfDay(for: voce.date), to: c.startOfDay(for: quando)).day ?? 0
        if giorni == 0 { return testo("Oggi") }
        if giorni == 1 { return testo("Domani") }
        let f = DateFormatter()
        f.timeZone = c.timeZone
        f.locale = Locale(identifier: Bundle.main.preferredLocalizations.first ?? "it")
        f.setLocalizedDateFormatFromTemplate("EEEE")
        return f.string(from: quando).capitalized
    }

    private func colore(_ t: VoceTrenoWidget, _ scuro: Bool) -> Color {
        if vecchio(t) { return scuro ? Color(hex: 0xB9B1AB) : Color(hex: 0x5F5751) }
        switch t.codice {
        case "orario": return scuro ? Color(hex: 0x81C784) : Color(hex: 0x2E7D32)
        case "ritardo": return scuro ? .oroPalina : Color(hex: 0x8A5A00)
        case "problema": return scuro ? Color(hex: 0xEF9A9A) : Color(hex: 0xC62828)
        default: return scuro ? Color(hex: 0xB9B1AB) : Color(hex: 0x5F5751)
        }
    }

    var body: some View {
        let scuro = schema == .dark
        let accento = scuro ? Color.oroPalina : Color(hex: 0x8A5A00)
        let scrittura = scuro ? Color(hex: 0xF4EFEA) : Color(hex: 0x1C1715)
        let tenue = scuro ? Color(hex: 0xB9B1AB) : Color(hex: 0x5F5751)
        let nessuno = testo("Segui un treno: apri la sua stazione, toccalo e poi «Seguilo ogni giorno».")
        Group {
            if famiglia == .accessoryInline {
                if let t = voce.treno { Text(t.titolo + " · " + stato(t)) } else { Text("Palina") }
            } else if famiglia == .accessoryRectangular {
                VStack(alignment: .leading, spacing: 1) {
                    if let t = voce.treno {
                        Text(t.titolo).font(.headline).lineLimit(1).minimumScaleFactor(0.8).widgetAccentable()
                        Text(giorno(t) + " · " + stato(t)).font(.caption.bold()).lineLimit(1)
                        Text(nota(t)).font(.caption2).lineLimit(1)
                    } else {
                        Text(nessuno).font(.caption2).lineLimit(3)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                VStack(alignment: .leading, spacing: 3) {
                    HStack(alignment: .firstTextBaseline) {
                        Text(testo("Il tuo treno").uppercased()).font(.system(size: 11, weight: .bold)).tracking(1).foregroundStyle(accento).lineLimit(1).minimumScaleFactor(0.8)
                        Spacer(minLength: 2)
                        if let t = voce.treno { Text(giorno(t)).font(.system(size: 11)).foregroundStyle(tenue).lineLimit(1) }
                    }
                    if let t = voce.treno {
                        Text(t.titolo).font(.system(size: 15, weight: .bold)).foregroundStyle(scrittura).lineLimit(2).minimumScaleFactor(0.8)
                        // nel piccolo, quando c'e' qualcosa da dire lo spazio serve a quello
                        if famiglia != .systemSmall || t.guardato == 0 || t.testo.isEmpty {
                            Text(t.sotto).font(.system(size: 11.5)).foregroundStyle(tenue).lineLimit(famiglia == .systemSmall ? 2 : 1)
                        }
                        Spacer(minLength: 0)
                        Text(stato(t)).font(.system(size: 21, weight: .bold)).foregroundStyle(colore(t, scuro)).lineLimit(1).minimumScaleFactor(0.6)
                        Text(nota(t)).font(.system(size: 11.5)).foregroundStyle(tenue).lineLimit(2).minimumScaleFactor(0.9)
                    } else {
                        Spacer(minLength: 0)
                        Text(nessuno).font(.caption).foregroundStyle(tenue).minimumScaleFactor(0.8)
                        Spacer(minLength: 0)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .accessibilityElement(children: .combine)
        .widgetURL(URL(string: voce.treno.map { "palina://fermata/" + ($0.fermataId.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "") } ?? "palina://impostazioni/notifiche:treno"))
        .containerBackground(for: .widget) { famiglia == .accessoryRectangular || famiglia == .accessoryInline ? Color.clear : (scuro ? Color(hex: 0x050404) : .white) }
    }
}
