import SwiftUI
import UserNotifications
import Motore

/**
 * "La tua settimana": scioperi, chiusure e lavori sulle tue linee, giorno per giorno. La notifica, se la si
 * accende, si prepara prima e si rifa' ogni volta che si puo', come il buongiorno. Cosa scrivere lo decide
 * il motore (Settimana.kt).
 */
@MainActor
final class Settimana: ObservableObject {
    static let condivisa = Settimana()
    private static let prefisso = "settimana:"

    @Published private(set) var scelta: SceltaSettimana
    private let motore = MotoreSettimana()
    private let memoria = UserDefaults.standard
    /** Quando si e' preparata l'ultima volta ogni notifica (l'ora -> millisecondi). */
    private var preparate: [String: Double]
    private var alLavoro = false
    /** Come nel buongiorno: vale l'ultimo giro, e l'ultimo cambio. */
    private var giro = 0
    private var cambi = 0

    private var adesso: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    private init() {
        scelta = MotoreSettimana().leggi(json: UserDefaults.standard.string(forKey: "settimana"))
        preparate = UserDefaults.standard.dictionary(forKey: "settimana_preparate") as? [String: Double] ?? [:]
    }

    func imposta(attivo: Bool? = nil, giorno: Int? = nil, minuti: Int? = nil, orario: Orario?) {
        let json = motore.scrivi(attivo: attivo ?? scelta.attivo, giorno: Int32(giorno ?? Int(scelta.giorno)), minuti: Int32(minuti ?? Int(scelta.minuti)))
        memoria.set(json, forKey: "settimana")
        scelta = motore.leggi(json: json)
        cambi += 1
        let mio = cambi
        Task {
            if attivo == true, !Prova.attive { _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) }
            if attivo == nil { try? await Task.sleep(nanoseconds: 700_000_000) }
            guard mio == cambi else { return }
            await programma(orario: orario, forza: true)
        }
    }

    /** Le tue linee, da quello che e' salvato: cosi' vale anche in sottofondo, senza finestra. */
    private func tue(_ orario: Orario?) -> LeTueLinee {
        AvvisiPerTeKt.leTueLinee(
            orario: orario, preferiti: Set(Prova.preferiti ?? memoria.stringArray(forKey: "preferiti") ?? []), fissate: Set(memoria.stringArray(forKey: "linee_fissate") ?? []),
            partenze: Array(AvvisiLinee.partenzeNote(DatiWidgetIphone.condiviso.salvatiPerOrologio()).values), promemoria: Promemorie.condivisi.elenco
        )
    }

    func riepilogo(orario: Orario?) async -> RiepilogoSettimana? {
        let avvisi = ScelteAvvisi.condivise
        return try? await motore.riepilogo(orario: orario, scelta: avvisi.scelta, tue: tue(orario), frequenti: avvisi.frequenti, adessoMs: adesso)
    }

    private func notifica(_ alle: Int64, _ orario: Orario?) async -> NotificaAvviso? {
        let avvisi = ScelteAvvisi.condivise
        return try? await motore.notifica(orario: orario, scelta: avvisi.scelta, tue: tue(orario), frequenti: avvisi.frequenti, alleMs: alle, adessoMs: adesso)
    }

    /** "Prova adesso": la notifica subito. */
    func prova(orario: Orario?) async -> Bool {
        guard let n = await notifica(adesso, orario) else { return false }
        await UNUserNotificationCenter.current().metti(UNNotificationRequest(identifier: "settimana-prova", content: Self.contenuto(n), trigger: nil))
        return true
    }

    /** All'apertura, all'uscita e in sottofondo: vicino all'ora spesso, prima ogni sei ore. */
    func programma(orario: Orario?, forza: Bool = false) async {
        guard !alLavoro || forza else { return }
        alLavoro = true
        giro += 1
        let mio = giro
        defer { if mio == giro { alLavoro = false } }
        let centro = UNUserNotificationCenter.current()
        let volte = motore.prossime(s: scelta, adessoMs: adesso, quante: 1).map { Int64(truncating: $0) }
        let vive = Set(volte.map { Self.prefisso + String($0) })
        let vecchie = await centro.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(Self.prefisso) && !vive.contains($0) }
        guard mio == giro else { return }
        centro.togliInAttesa(vecchie)
        preparate = preparate.filter { vive.contains(Self.prefisso + $0.key) }
        for alle in volte {
            let ogni: Int64 = alle - adesso < 6 * 3_600_000 ? 30 * 60_000 : 6 * 3_600_000
            if !forza, let prima = preparate[String(alle)], adesso - Int64(prima) < ogni { continue }
            // senza gli avvisi non si dice niente: resta quella preparata prima
            let pronta = await notifica(alle, orario)
            guard mio == giro else { return }
            guard let n = pronta, scelta.attivo, !Task.isCancelled else { continue }
            let tra = Double(alle - adesso) / 1000
            guard tra > 1 else { continue }
            await centro.metti(UNNotificationRequest(identifier: Self.prefisso + String(alle), content: Self.contenuto(n), trigger: UNTimeIntervalNotificationTrigger(timeInterval: tra, repeats: false)))
            preparate[String(alle)] = Double(adesso)
        }
        memoria.set(preparate, forKey: "settimana_preparate")
    }

    /** iOS ha svegliato Palina: solo se manca meno di un giorno, o non e' ancora pronta. */
    func inSottofondo() async {
        guard let prima = motore.prossime(s: scelta, adessoMs: adesso, quante: 1).first.map({ Int64(truncating: $0) }) else { return }
        guard prima - adesso < 24 * 3_600_000 || preparate[String(prima)] == nil else { return }
        let orario = await Task.detached(priority: .utility) { Archivio.orarioPerSfondo() }.value
        await programma(orario: orario)
        orario?.chiudi()
    }

    private static func contenuto(_ n: NotificaAvviso) -> UNMutableNotificationContent {
        let c = UNMutableNotificationContent()
        c.title = n.titolo
        c.body = n.testo
        c.sound = .default
        c.userInfo = ["apri": n.apri]
        return c
    }
}

private let segniSettimana = ["sciopero": "✊", "chiusura": "⛔️", "avviso": "🚧", "festivo": "📅", "blocco": "🚗"]

struct SettimanaVista: View {
    @ObservedObject private var settimana = Settimana.condivisa
    @EnvironmentObject private var archivio: Archivio
    @State private var riepilogo: RiepilogoSettimana?
    @State private var fallito = false

    var body: some View {
        let testi = TestiSettimana.shared
        List {
            if let r = riepilogo {
                if !r.periodo.isEmpty {
                    Text(r.periodo).font(.footnote).foregroundStyle(.secondary)
                        .listRowBackground(Color.clear)
                        .listRowInsets(EdgeInsets(top: 0, leading: 16, bottom: 0, trailing: 16))
                }
                if let m = r.messaggio { Text(m).accessibilityIdentifier("settimana-messaggio") }
                ForEach(Array(r.giorni.enumerated()), id: \.offset) { _, g in
                    Section(g.titolo) {
                        ForEach(Array(g.voci.enumerated()), id: \.offset) { _, v in voce(v) }
                    }
                }
                if let s = r.suggerimento { Text(s).font(.footnote).foregroundStyle(.secondary) }
                Section {
                    if !settimana.scelta.attivo {
                        NavigationLink(testi.AVVISAMI, value: Destinazione.sezione("notifiche", "settimana")).foregroundStyle(Tavolozza.accento).accessibilityIdentifier("settimana-scegli")
                    }
                } footer: {
                    Text(testi.NOTA)
                }
            } else if fallito {
                Text(testi.SENZA_RETE)
            } else {
                HStack(spacing: 10) { ProgressView(); Text(tx("Controllo gli avvisi…")).foregroundStyle(.secondary) }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("schermo-settimana")
        .refreshable { await leggi() }
        .task(id: archivio.versione) { await leggi() }
    }

    private func leggi() async {
        // le linee dei tragitti si leggono dall'orario: senza si aspetta un momento
        for _ in 0..<20 where archivio.orario == nil { try? await Task.sleep(nanoseconds: 500_000_000) }
        let r = await settimana.riepilogo(orario: archivio.orario)
        guard !Task.isCancelled else { return }
        if let r { riepilogo = r }
        fallito = r == nil && riepilogo == nil
    }

    @ViewBuilder
    private func voce(_ v: VoceSettimana) -> some View {
        let riga = HStack(alignment: .top, spacing: 10) {
            Text(segniSettimana[v.tipo] ?? "")
            VStack(alignment: .leading, spacing: 2) {
                Text(v.titolo).bold(!v.testo.isEmpty).foregroundStyle(Color.primary)
                if !v.testo.isEmpty { Text(v.testo).font(.subheadline).foregroundStyle(.secondary) }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(v.perVoce)
        if v.apri.hasPrefix("linea:") {
            NavigationLink(value: Destinazione.linea(RichiestaLinea(lineaId: String(v.apri.dropFirst("linea:".count))))) { riga }
        } else if v.apri == "ztl" {
            NavigationLink(value: Destinazione.ztl) { riga }
        } else {
            riga
        }
    }
}

/** Nelle Impostazioni: accesa o spenta, in che giorno e a che ora. */
struct SceltaSettimanaVista: View {
    @ObservedObject private var settimana = Settimana.condivisa
    @EnvironmentObject private var archivio: Archivio
    @State private var preparo = false
    @State private var fallita = false

    var body: some View {
        let testi = TestiSettimana.shared
        let s = settimana.scelta
        InterruttoreServizio(titolo: testi.TITOLO, testo: testi.SPIEGAZIONE, acceso: s.attivo, codice: "settimana-attiva") { settimana.imposta(attivo: $0, orario: archivio.orario) }
        if s.attivo {
            Picker(testi.GIORNO, selection: Binding(get: { Int(s.giorno) }, set: { settimana.imposta(giorno: $0, orario: archivio.orario) })) {
                ForEach(1...7, id: \.self) { g in Text(AvvisiPerTeKt.nomeGiornoSettimana(n: Int32(g))).tag(g) }
            }
            .tint(Tavolozza.accento)
            .accessibilityIdentifier("settimana-giorno")
            RigaCheOra(minuti: Int(s.minuti), codice: "settimana-ora") { settimana.imposta(minuti: $0, orario: archivio.orario) }
            Button {
                preparo = true
                Task {
                    fallita = await !settimana.prova(orario: archivio.orario)
                    preparo = false
                }
            } label: {
                HStack { Text(TestiBuongiorno.shared.PROVA); if preparo { Spacer(); ProgressView() } }
            }
            .disabled(preparo)
            if fallita { Text(TestiBuongiorno.shared.NIENTE).font(.footnote).foregroundStyle(.secondary) }
        }
        RigaApriVista(titolo: testi.APRI, sotto: "", codice: "apri-settimana", dove: .settimana)
    }
}
