import SwiftUI
import UserNotifications
import WidgetKit
import Motore

/**
 * "Il tuo treno": quelli che si prendono ogni giorno. L'iPhone non puo' svegliare Palina a un'ora
 * precisa: si programma una notifica che invita a guardare, e quando iOS lascia lavorare l'app vicino
 * alla partenza quella notifica diventa la notizia vera, o sparisce se va tutto bene. Le regole e i testi
 * sono nel motore (MioTreno.kt); i treni restano su questo iPhone.
 */
@MainActor
final class MieiTreni: ObservableObject {
    static let condivisi = MieiTreni()
    private static let prefisso = "treno-"
    /** Quanto prima della notifica un controllo vale ancora quando arriva. */
    private static let vicino: Int64 = 25 * 60_000

    @Published private(set) var elenco: [MioTreno]
    private let memoria = UserDefaults.standard
    /** L'ultima notizia detta per ogni treno (la sua chiave), e le notifiche gia' controllate (id -> partenza). */
    private var dette: [String: String]
    private var controllate: [String: Double]
    private var alLavoro = false

    private var adesso: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    private init() {
        elenco = CodificaMioTreno.shared.leggi(json: UserDefaults.standard.string(forKey: "miei_treni"))
        dette = UserDefaults.standard.dictionary(forKey: "treni_detti") as? [String: String] ?? [:]
        controllate = UserDefaults.standard.dictionary(forKey: "treni_controllati") as? [String: Double] ?? [:]
        if Prova.treno {
            let tra = RomaKt.minutiDelGiornoARoma(millisecondi: adesso + 30 * 60_000)
            elenco = [MioTreno(id: "prova", fermataId: "F:RL_ACILIA", stazione: "Acilia", lineaId: "F:ROMALIDO", nomeLinea: "Metromare", direzione: nil, capolinea: "Porta San Paolo", minuti: tra, giorni: Set((1...7).map { KotlinInt(int: $0) }), prima: 45, sempre: false, attivo: true)]
        }
    }

    func salva(_ t: MioTreno, orario: Orario?) {
        scrivi(MioTrenoKt.conMioTreno(elenco: elenco, t: t))
        Task {
            if !Prova.attive { _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) }
            await programma(orario: orario, daCapo: true)
        }
    }

    func togli(_ id: String) {
        scrivi(MioTrenoKt.senzaMioTreno(elenco: elenco, id: id))
        dette[id] = nil
        Task { await programma(orario: nil, daCapo: true) }
    }

    private func scrivi(_ nuovo: [MioTreno]) {
        elenco = nuovo
        guard !Prova.treno else { return }
        memoria.set(CodificaMioTreno.shared.scrivi(elenco: nuovo), forKey: "miei_treni")
        // il widget cambia subito; come va il treno lo si guarda poi
        salvaVoci(TrenoAdessoKt.prossimeVociTreno(elenco: nuovo, prima: voci, adessoMs: adesso))
    }

    // MARK: - Il widget e l'orologio

    /** Le prossime partenze, con quello che si e' visto (TrenoAdesso.kt nel motore); il widget le legge dal gruppo. */
    private(set) var voci: [VoceTreno] = CodificaVociTreno.shared.leggi(json: GruppoWidget.memoria.string(forKey: GruppoWidget.chiaveTreno))

    private func salvaVoci(_ nuove: [VoceTreno]) {
        guard nuove != voci || GruppoWidget.memoria.string(forKey: GruppoWidget.chiaveTreno) == nil else { return }
        voci = nuove
        GruppoWidget.memoria.set(CodificaVociTreno.shared.scrivi(voci: nuove), forKey: GruppoWidget.chiaveTreno)
        WidgetCenter.shared.reloadTimelines(ofKind: "palina-treno")
    }

    /** Guarda come vanno i treni che partono tra poco (se non lo si e' appena fatto). */
    @discardableResult
    func guarda(orario: Orario?, attesaMs: Int64 = 12_000) async -> [VoceTreno] {
        let chi = elenco
        guard let orario, !chi.isEmpty else {
            salvaVoci(TrenoAdessoKt.prossimeVociTreno(elenco: chi, prima: voci, adessoMs: adesso))
            return voci
        }
        if let nuove = try? await TrenoAdessoKt.aggiornaVociTreno(orario: orario, elenco: chi, prima: voci, adessoMs: adesso, ogniMs: 4 * 60_000, attesaMs: attesaMs) {
            // cambiati mentre si guardava: si tengono solo quelli di adesso
            salvaVoci(chi == elenco ? nuove : TrenoAdessoKt.prossimeVociTreno(elenco: elenco, prima: nuove, adessoMs: adesso))
        }
        return voci
    }

    /** Una notizia appena letta (la carta in Home, il controllo delle notifiche): il widget dice la stessa cosa. */
    func vista(_ n: NotiziaTreno) {
        guard n.stato != .nonSo else { return }
        salvaVoci(TrenoAdessoKt.conNotizia(elenco: elenco, prima: voci, n: n, adessoMs: adesso))
    }

    /** All'apertura, all'uscita e in sottofondo. [daCapo]: sono cambiate le scelte o la lingua. */
    func programma(orario: Orario?, daCapo: Bool = false) async {
        guard !alLavoro || daCapo else { return }
        alLavoro = true
        defer { alLavoro = false }
        let centro = UNUserNotificationCenter.current()
        let ora = adesso
        let previste = MioTrenoKt.notificheMieiTreni(elenco: elenco, adessoMs: ora, massimo: 12)
        let nomi = Set(previste.map(\.id))
        let inAttesa = await centro.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(Self.prefisso) }
        centro.togliInAttesa(inAttesa.filter { daCapo || !nomi.contains($0) })
        if daCapo { controllate = [:] }
        controllate = controllate.filter { nomi.contains($0.key) }
        for n in previste where controllate[n.id] == nil && (daCapo || !inAttesa.contains(n.id)) {
            await metti(n.id, n.titolo, n.testo, n.apri, tra: Double(n.alleMs - ora) / 1000)
        }
        if let orario { await controlla(orario, previste) }
        await guarda(orario: orario)
        memoria.set(controllate, forKey: "treni_controllati")
        memoria.set(dette, forKey: "treni_detti")
    }

    /** I treni che partono fra poco: la notizia vera al posto dell'invito, o subito se e' gia' ora. */
    private func controlla(_ orario: Orario, _ previste: [NotificaPromemoria]) async {
        let centro = UNUserNotificationCenter.current()
        // la notifica arriva tra poco: si controlla adesso e si riscrive
        for n in previste where n.alleMs - adesso < Self.vicino {
            guard let t = elenco.first(where: { n.id.hasPrefix(Self.prefisso + $0.id + "@") }), let parte = Int64(n.id.split(separator: "@").last ?? "") else { continue }
            guard let notizia = try? await MioTrenoKt.controllaTreno(orario: orario, t: t, parte: parte), notizia.stato != .nonSo, !Task.isCancelled else { continue }
            vista(notizia)
            let tra = Double(n.alleMs - adesso) / 1000
            if MioTrenoKt.daDireTreno(n: notizia, detta: dette[t.id]) {
                await metti(n.id, notizia.titolo, notizia.testo, n.apri, tra: tra)
                dette[t.id] = notizia.chiave
            } else if !notizia.problema {
                // va tutto bene e non si e' chiesto di saperlo: l'invito non serve
                centro.togliInAttesa([n.id])
            }
            controllate[n.id] = Double(parte)
        }
        // la notifica e' gia' arrivata e il treno non e' ancora partito: solo le novita'
        for coppia in MioTrenoKt.treniDaControllare(elenco: elenco, adessoMs: adesso, tolleranzaMs: 0) {
            guard let t = coppia.first, let parte = coppia.second?.int64Value else { continue }
            guard let notizia = try? await MioTrenoKt.controllaTreno(orario: orario, t: t, parte: parte), !Task.isCancelled else { continue }
            guard MioTrenoKt.daDireTreno(n: notizia, detta: dette[t.id]) else { continue }
            dette[t.id] = notizia.chiave
            // con Palina davanti lo dice gia' la carta in Home
            if UIApplication.shared.applicationState != .active {
                await metti(Self.prefisso + t.id + "@\(parte)!", notizia.titolo, notizia.testo, "fermata:" + t.fermataId, tra: 0)
            }
        }
    }

    private func metti(_ id: String, _ titolo: String, _ testo: String, _ apri: String, tra: Double) async {
        let c = UNMutableNotificationContent()
        c.title = titolo
        c.body = testo
        c.sound = .default
        c.interruptionLevel = .timeSensitive
        c.userInfo = ["apri": apri]
        await UNUserNotificationCenter.current().metti(UNNotificationRequest(identifier: id, content: c, trigger: tra > 1 ? UNTimeIntervalNotificationTrigger(timeInterval: tra, repeats: false) : nil))
    }

    /** iOS ha svegliato Palina: solo se un treno parte fra poco. */
    func inSottofondo() async {
        // il widget mostra anche quello di domani: le voci si preparano comunque
        if !elenco.isEmpty { salvaVoci(TrenoAdessoKt.prossimeVociTreno(elenco: elenco, prima: voci, adessoMs: adesso)) }
        guard let prima = MioTrenoKt.prossimoControlloTreni(elenco: elenco, adessoMs: adesso - 60_000)?.int64Value, prima - adesso < Self.vicino || !MioTrenoKt.treniDaControllare(elenco: elenco, adessoMs: adesso, tolleranzaMs: 0).isEmpty else { return }
        let orario = await Task.detached(priority: .utility) { Archivio.orarioPerSfondo() }.value
        await programma(orario: orario)
        orario?.chiudi()
    }
}

/** Nel dettaglio di un treno: "Seguilo ogni giorno"; toccandolo si aprono le sue scelte. */
struct SeguiOgniGiorno: View {
    let motore: MotoreCorsa
    @ObservedObject private var treni = MieiTreni.condivisi
    @EnvironmentObject private var archivio: Archivio
    @State private var scelte = false

    var body: some View {
        let testi = TestiMioTreno.shared
        let mio = motore.seguito(elenco: treni.elenco)
        if mio != nil || motore.daSeguire() != nil {
            Button {
                if mio == nil, treni.elenco.count < Int(MioTreno.companion.MASSIMO), let nuovo = motore.daSeguire() {
                    treni.salva(nuovo, orario: archivio.orario)
                }
                scelte = true
            } label: {
                Label(mio == nil ? testi.SEGUI : testi.SEGUITO, systemImage: mio == nil ? "star" : "star.fill")
                    .font(.subheadline.bold())
                    .foregroundStyle(Tavolozza.accento)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .background(.regularMaterial, in: Capsule())
                    .overlay(Capsule().stroke(Color(.separator), lineWidth: 0.5))
            }
            .buttonStyle(.plain)
            .padding(.bottom, 8)
            .accessibilityIdentifier(mio == nil ? "segui-treno" : "mio-treno-scelte")
            .sheet(isPresented: $scelte) { foglio }
            .task {
                // le schermate di prova: seguito e con le scelte aperte
                if Prova.treno, mio == nil, let nuovo = motore.daSeguire() {
                    treni.salva(nuovo, orario: nil)
                    scelte = true
                }
            }
        }
    }

    private var foglio: some View {
        let testi = TestiMioTreno.shared
        return NavigationStack {
            List {
                if let mio = motore.seguito(elenco: treni.elenco) {
                    Section {
                        ScelteMioTreno(treno: mio)
                    } header: {
                        Text(MioTrenoKt.titoloMioTreno(t: mio))
                    } footer: {
                        Text(testi.SPIEGAZIONE + " " + testi.NOTA_IPHONE)
                    }
                } else {
                    // ce ne sono gia' troppi, o lo si e' appena tolto
                    Text(treni.elenco.count >= Int(MioTreno.companion.MASSIMO) ? testi.TROPPI : testi.SPIEGAZIONE)
                }
            }
            .navigationTitle(testi.TITOLO)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button(tx("Chiudi")) { scelte = false } }
            }
            .onChange(of: treni.elenco.count) { prima, dopo in
                if dopo < prima { scelte = false }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/** Giorni, quanto prima, se dirlo sempre; "Non seguirlo piu'". */
struct ScelteMioTreno: View {
    let treno: MioTreno
    @ObservedObject private var treni = MieiTreni.condivisi
    @EnvironmentObject private var archivio: Archivio

    private var giorni: Set<Int> { Set(treno.giorni.map { Int(truncating: $0) }) }

    private func cambia(giorni: Set<Int>? = nil, prima: Int32? = nil, sempre: Bool? = nil) {
        let g = (giorni ?? self.giorni).sorted().map { KotlinInt(int: Int32($0)) }
        treni.salva(MioTrenoKt.mioTrenoModificato(t: treno, giorni: g, prima: prima ?? treno.prima, sempre: sempre ?? treno.sempre, attivo: treno.attivo), orario: archivio.orario)
    }

    var body: some View {
        let testi = TestiMioTreno.shared
        HStack(spacing: 6) {
            ForEach(Array(PromemoriaKt.inizialiGiorni().enumerated()), id: \.offset) { i, lettera in
                let si = giorni.contains(i + 1)
                Button { cambia(giorni: si ? giorni.subtracting([i + 1]) : giorni.union([i + 1])) } label: {
                    Text(lettera).font(.subheadline.bold())
                        .foregroundStyle(si ? Tavolozza.inchiostro : Color.primary)
                        .frame(maxWidth: .infinity, minHeight: 36)
                        .background(si ? Tavolozza.oro : Color(.tertiarySystemFill), in: Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(AvvisiPerTeKt.nomeGiornoSettimana(n: Int32(i + 1)))
                .accessibilityAddTraits(si ? .isSelected : [])
            }
        }
        Picker(testi.PRIMA, selection: Binding(get: { treno.prima }, set: { cambia(prima: $0) })) {
            ForEach(MioTreno.companion.SCELTE_PRIMA.map { Int32(truncating: $0) }, id: \.self) { m in Text(testi.prima(minuti: m)).tag(m) }
        }
        .tint(Tavolozza.accento)
        .accessibilityIdentifier("quanto-prima")
        Toggle(testi.SEMPRE, isOn: Binding(get: { treno.sempre }, set: { cambia(sempre: $0) })).tint(Tavolozza.oro)
        Button(testi.TOGLI, role: .destructive) { treni.togli(treno.id) }.accessibilityIdentifier("togli-treno")
    }
}

/** Nelle Impostazioni, tra le notifiche. */
struct PannelloMieiTreni: View {
    @ObservedObject private var treni = MieiTreni.condivisi
    @EnvironmentObject private var archivio: Archivio
    @State private var aperto = ""

    var body: some View {
        let testi = TestiMioTreno.shared
        Section {
            if treni.elenco.isEmpty { Text(testi.NESSUNO).font(.footnote).foregroundStyle(.secondary) }
            ForEach(treni.elenco, id: \.id) { t in
                HStack {
                    Button { aperto = aperto == t.id ? "" : t.id } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(MioTrenoKt.titoloMioTreno(t: t)).foregroundStyle(Color.primary)
                            Text(MioTrenoKt.sottoMioTreno(t: t)).font(.footnote).foregroundStyle(.secondary)
                        }
                    }
                    .buttonStyle(.plain)
                    Spacer()
                    Toggle("", isOn: Binding(get: { t.attivo }, set: { si in
                        treni.salva(MioTrenoKt.mioTrenoModificato(t: t, giorni: t.giorni.map { $0 }, prima: t.prima, sempre: t.sempre, attivo: si), orario: archivio.orario)
                    }))
                    .labelsHidden()
                    .tint(Tavolozza.oro)
                    .accessibilityLabel(MioTrenoKt.titoloMioTreno(t: t))
                }
                .accessibilityIdentifier("mio-treno")
                if aperto == t.id { ScelteMioTreno(treno: t) }
            }
        } header: {
            Text(testi.TITOLO)
        } footer: {
            if !treni.elenco.isEmpty { Text(testi.NOTA_IPHONE) }
        }
    }
}

/** In Home, da quando e' ora di guardarlo fino alla partenza. */
struct CarteMieiTreni: View {
    @ObservedObject private var treni = MieiTreni.condivisi

    var body: some View {
        let vicini = MioTrenoKt.treniDaControllare(elenco: treni.elenco, adessoMs: Int64(Date().timeIntervalSince1970 * 1000), tolleranzaMs: 60_000)
        if !vicini.isEmpty {
            Section(TestiMioTreno.shared.TITOLO) {
                ForEach(Array(vicini.enumerated()), id: \.offset) { _, c in
                    if let t = c.first, let parte = c.second?.int64Value { CartaMioTreno(treno: t, parte: parte) }
                }
            }
        }
    }
}

/** Come va il treno che parte fra poco, aggiornato ogni minuto. */
private struct CartaMioTreno: View {
    let treno: MioTreno
    let parte: Int64
    @EnvironmentObject private var archivio: Archivio
    @State private var notizia: NotiziaTreno?

    var body: some View {
        NavigationLink(value: Destinazione.fermata(treno.fermataId)) {
            VStack(alignment: .leading, spacing: 3) {
                Text(MioTrenoKt.titoloMioTreno(t: treno)).bold()
                Text(notizia?.testo ?? tx("Controllo…")).foregroundStyle(notizia?.problema == true ? Tavolozza.accento : .secondary).fontWeight(notizia?.problema == true ? .bold : .regular)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(notizia?.perVoce ?? MioTrenoKt.titoloMioTreno(t: treno))
        }
        .accessibilityIdentifier("carta-treno")
        .task(id: "\(treno.id)\(parte)#\(archivio.versione)") {
            guard let orario = archivio.orario else { return }
            while !Task.isCancelled {
                await Davanti.aspetta()
                if let n = try? await MioTrenoKt.controllaTreno(orario: orario, t: treno, parte: parte) {
                    notizia = n
                    MieiTreni.condivisi.vista(n)
                }
                try? await Task.sleep(nanoseconds: 60_000_000_000)
            }
        }
    }
}
