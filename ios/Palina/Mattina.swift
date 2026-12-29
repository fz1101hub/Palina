import SwiftUI
import UserNotifications
import Motore

/**
 * Il buongiorno e l'avviso del giorno prima di un blocco del traffico: le scelte e le notifiche.
 * L'iPhone non puo' svegliare Palina a un'ora precisa: la notifica si prepara prima (la sera, a
 * ogni apertura, quando iOS la sveglia in sottofondo) e si rifa' ogni volta che si puo'. Se e'
 * vecchia lo dice. Cosa scrivere lo decide il motore (Buongiorno.kt, Ztl.kt).
 */
@MainActor
final class Mattina: ObservableObject {
    static let condivisa = Mattina()
    nonisolated static let categoria = "buongiorno"
    nonisolated static let spegni = "spegni-buongiorno"

    @Published private(set) var scelta: SceltaBuongiorno
    @Published private(set) var avvisoBlocco: Bool

    private let motore = MotoreBuongiorno()
    private let memoria = UserDefaults.standard
    private static let prefisso = "mattina:"
    private static let prefissoBlocco = "blocco:"
    /** Quando si e' preparata l'ultima volta quella di ogni mattina (l'ora scelta -> millisecondi). */
    private var preparate: [String: Double]
    private var alLavoro = false
    /** Ogni giro forzato prende il posto di quello di prima, che si ferma: se no scriverebbe per ultimo quello vecchio. */
    private var giro = 0
    /** Girando la rotella dell'ora i cambi sono tanti: si prepara solo per l'ultimo. */
    private var cambi = 0

    private var adesso: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    private init() {
        scelta = MotoreBuongiorno().leggi(json: UserDefaults.standard.string(forKey: "buongiorno"))
        avvisoBlocco = UserDefaults.standard.bool(forKey: "avviso_blocco")
        preparate = UserDefaults.standard.dictionary(forKey: "buongiorno_preparate") as? [String: Double] ?? [:]
    }

    func imposta(attivo: Bool? = nil, giorni: Set<Int>? = nil, minuti: Int? = nil, tragitto: String? = nil, entro: Int? = nil, orario: Orario?) {
        salva(attivo: attivo, giorni: giorni, minuti: minuti, tragitto: tragitto, entro: entro)
        cambi += 1
        let mio = cambi
        Task {
            if attivo == true { await chiediNotifiche() }
            if attivo == nil { try? await Task.sleep(nanoseconds: 700_000_000) }
            guard mio == cambi else { return }
            await programma(orario: orario, forza: true)
        }
    }

    private func salva(attivo: Bool? = nil, giorni: Set<Int>? = nil, minuti: Int? = nil, tragitto: String? = nil, entro: Int? = nil) {
        let giorniOra = giorni ?? Set(scelta.giorni.map { Int(truncating: $0) })
        let json = motore.scrivi(
            attivo: attivo ?? scelta.attivo, giorni: giorniOra.sorted().map { KotlinInt(int: Int32($0)) }, minuti: Int32(minuti ?? Int(scelta.minuti)),
            tragittoId: tragitto ?? scelta.tragittoId, entro: Int32(entro ?? Int(scelta.entro))
        )
        memoria.set(json, forKey: "buongiorno")
        scelta = motore.leggi(json: json)
    }

    /** "Non mandarmelo piu'", dalla notifica: ad app chiusa iOS la riaddormenta appena questa finisce. */
    func spegniBuongiorno() async {
        salva(attivo: false)
        cambi += 1
        giro += 1
        alLavoro = false
        let centro = UNUserNotificationCenter.current()
        centro.togliInAttesa(await centro.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(Self.prefisso) })
        preparate = [:]
        memoria.set(preparate, forKey: "buongiorno_preparate")
    }

    func impostaAvvisoBlocco(_ si: Bool) {
        avvisoBlocco = si
        memoria.set(si, forKey: "avviso_blocco")
        Task {
            if si { await chiediNotifiche() }
            await programmaBlocchi()
        }
    }

    private func chiediNotifiche() async {
        guard !Prova.attive else { return }
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
    }

    /** Il buongiorno di adesso, per "Prova adesso". */
    func prova(orario: Orario?) async -> NotificaBuongiorno? { await prepara(adesso, orario) }

    private func prepara(_ alle: Int64, _ orario: Orario?) async -> NotificaBuongiorno? {
        // come su Android: dove si era la sera va bene anche per la mattina
        let qui = PosizioneRicordata.conOra(entro: 24 * 3600)
        return try? await motore.notifica(
            s: scelta, salvati: DatiWidgetIphone.condiviso.salvatiPerOrologio().elenco, orario: orario,
            posizione: qui.map { Punto(lat: $0.lat, lon: $0.lon) }, alleMs: alle, adessoMs: adesso
        )
    }

    /** All'apertura, all'uscita e in sottofondo. Le mattine vicine si rifanno spesso, quelle lontane ogni quattro ore. */
    func programma(orario: Orario?, forza: Bool = false) async {
        await programmaBlocchi()
        // due giri insieme farebbero due volte le stesse richieste
        guard !alLavoro || forza else { return }
        alLavoro = true
        giro += 1
        let mio = giro
        defer { if mio == giro { alLavoro = false } }
        let centro = UNUserNotificationCenter.current()
        let mattine = motore.prossimi(s: scelta, adessoMs: adesso, quante: 2).map { Int64(truncating: $0) }
        let vive = Set(mattine.map { Self.prefisso + String($0) })
        let vecchie = await centro.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(Self.prefisso) && !vive.contains($0) }
        guard mio == giro else { return }
        centro.togliInAttesa(vecchie)
        preparate = preparate.filter { vive.contains(Self.prefisso + $0.key) }
        for alle in mattine {
            let mancano = alle - adesso
            let ogni: Int64 = mancano < 3 * 3_600_000 ? 10 * 60_000 : 4 * 3_600_000
            if !forza, let prima = preparate[String(alle)], adesso - Int64(prima) < ogni { continue }
            let pronta = await prepara(alle, orario)
            guard mio == giro else { return }
            guard scelta.attivo, !Task.isCancelled else { continue }
            guard let n = pronta else {
                // tolto l'ultimo tragitto: quella di prima parlerebbe ancora di lui
                if DatiWidgetIphone.condiviso.salvatiPerOrologio().elenco.isEmpty {
                    centro.togliInAttesa([Self.prefisso + String(alle)])
                }
                continue
            }
            let tra = Double(alle - adesso) / 1000
            guard tra > 1 else { continue }
            let c = Self.contenuto(n)
            await centro.metti(UNNotificationRequest(identifier: Self.prefisso + String(alle), content: c, trigger: UNTimeIntervalNotificationTrigger(timeInterval: tra, repeats: false)))
            preparate[String(alle)] = Double(adesso)
        }
        memoria.set(preparate, forKey: "buongiorno_preparate")
    }

    static func contenuto(_ n: NotificaBuongiorno) -> UNMutableNotificationContent {
        let c = UNMutableNotificationContent()
        c.title = n.titolo
        c.body = n.testo
        c.sound = .default
        c.interruptionLevel = .timeSensitive
        c.categoryIdentifier = categoria
        c.userInfo = ["apri": n.apri]
        return c
    }

    /**
     * Le domeniche ecologiche che si sanno: un avviso il giorno prima, all'ora scelta. Se quell'ora
     * e' gia' passata (acceso o spostato tardi) arriva subito, una volta sola, come su Android.
     */
    func programmaBlocchi() async {
        let centro = UNUserNotificationCenter.current()
        let prima = await centro.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(Self.prefissoBlocco) }
        // giorno -> quando arriva, o e' arrivato, il suo avviso
        var dati = (memoria.dictionary(forKey: "blocco_avvisi") as? [String: Double] ?? [:]).filter { Int64($0.value) > adesso - 4 * 86_400_000 }
        guard avvisoBlocco else {
            centro.togliInAttesa(prima)
            memoria.set(dati.filter { Int64($0.value) <= adesso }, forKey: "blocco_avvisi")
            return
        }
        guard let avvisi = try? await MotoreZtl().avvisi(adessoMs: adesso, minuti: Servizi.condivisi.orari.blocco) else { return }
        let nuovi = Set(avvisi.map { Self.prefissoBlocco + $0.giorno })
        centro.togliInAttesa(prima.filter { !nuovi.contains($0) })
        for a in avvisi {
            let tra = Double(a.alleMs - adesso) / 1000
            if tra <= 1, let quando = dati[a.giorno], Int64(quando) <= adesso { continue }
            let c = UNMutableNotificationContent()
            c.title = a.titolo
            c.body = a.testo
            c.sound = .default
            c.userInfo = ["apri": "ztl"]
            // con lo stesso nome prende il posto di quella di prima, con gli orari nuovi
            let trigger = tra > 1 ? UNTimeIntervalNotificationTrigger(timeInterval: tra, repeats: false) : nil
            await centro.metti(UNNotificationRequest(identifier: Self.prefissoBlocco + a.giorno, content: c, trigger: trigger))
            dati[a.giorno] = Double(max(a.alleMs, adesso))
        }
        memoria.set(dati, forKey: "blocco_avvisi")
    }

    /** iOS ha svegliato Palina: solo se il buongiorno e' vicino o non e' ancora pronto. */
    func inSottofondo() async {
        guard let prima = motore.prossimi(s: scelta, adessoMs: adesso, quante: 1).first.map({ Int64(truncating: $0) }) else { return }
        guard prima - adesso < 3 * 3_600_000 || preparate[String(prima)] == nil else { return }
        let orario = await Task.detached(priority: .utility) { Archivio.orarioPerSfondo() }.value
        await programma(orario: orario)
        orario?.chiudi()
    }
}

/** "Buongiorno" nelle Impostazioni: acceso o spento, a che ora, in che giorni, per quale tragitto. */
struct SceltaBuongiornoVista: View {
    @ObservedObject private var mattina = Mattina.condivisa
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var salvati: Salvati
    @State private var preparo = false
    @State private var esito: String?

    var body: some View {
        let testi = TestiBuongiorno.shared
        let s = mattina.scelta
        InterruttoreServizio(titolo: testi.TITOLO, testo: testi.SPIEGAZIONE, acceso: s.attivo, codice: "buongiorno") { mattina.imposta(attivo: $0, orario: archivio.orario) }
        if s.attivo {
            RigaCheOra(minuti: Int(s.minuti), codice: "buongiorno-ora") { mattina.imposta(minuti: $0, orario: archivio.orario) }
            giorni(Set(s.giorni.map { Int(truncating: $0) }))
            if salvati.elenco.isEmpty {
                Text(testi.SENZA_TRAGITTI).font(.footnote).foregroundStyle(.secondary)
            } else {
                Picker(testi.TRAGITTO, selection: Binding(
                    get: { BuongiornoKt.tragittoDelBuongiorno(s: s, salvati: salvati.elenco)?.id ?? "" },
                    set: { mattina.imposta(tragitto: $0, orario: archivio.orario) }
                )) {
                    ForEach(salvati.elenco, id: \.id) { t in Text(t.nome).tag(t.id) }
                }
                .tint(Tavolozza.accento)
                HStack {
                    Toggle(testi.ENTRO, isOn: Binding(get: { s.entro >= 0 }, set: { mattina.imposta(entro: $0 ? 9 * 60 : -1, orario: archivio.orario) })).tint(Tavolozza.oro)
                    if s.entro >= 0 { SceltaOra(titolo: testi.ENTRO, minuti: Int(s.entro)) { mattina.imposta(entro: $0, orario: archivio.orario) } }
                }
            }
            Button {
                preparo = true
                esito = nil
                Task {
                    let n = await mattina.prova(orario: archivio.orario)
                    preparo = false
                    esito = n.map { $0.titolo + "\n" + $0.testo } ?? testi.NIENTE
                    if let n {
                        try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "mattina-prova", content: Mattina.contenuto(n), trigger: nil))
                    }
                }
            } label: {
                HStack { Text(testi.PROVA); if preparo { Spacer(); ProgressView() } }
            }
            .disabled(preparo)
            .accessibilityIdentifier("prova-buongiorno")
            if let esito { Text(esito).font(.footnote).accessibilityIdentifier("buongiorno-di-prova") }
        }
    }

    private func giorni(_ scelti: Set<Int>) -> some View {
        HStack(spacing: 6) {
            ForEach(Array(PromemoriaKt.inizialiGiorni().enumerated()), id: \.offset) { i, lettera in
                let si = scelti.contains(i + 1)
                Button {
                    mattina.imposta(giorni: si ? scelti.subtracting([i + 1]) : scelti.union([i + 1]), orario: archivio.orario)
                } label: {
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
    }
}
