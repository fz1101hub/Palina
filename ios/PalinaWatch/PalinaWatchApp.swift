import SwiftUI
import Motore

/** Palina sull'Apple Watch: le preferite e le fermate vicine con i prossimi passaggi, calcolate dall'iPhone. */
@main
struct PalinaWatchApp: App {
    @StateObject private var archivio = ArchivioWatch()
    @State private var percorso: [String] = []

    init() {
        // i testi del motore nella lingua dell'orologio
        LinguaApp.imposta()
    }

    var body: some Scene {
        WindowGroup {
            NavigationStack(path: $percorso) {
                TabelloneWatch()
                    .navigationDestination(for: String.self) { voce in
                        // "partenze:" + la richiesta delle partenze dal capolinea, altrimenti un treno
                        if voce == VOCE_VIAGGIO {
                            ViaggioWatch()
                        } else if voce == VOCE_CASA {
                            CasaWatch()
                        } else if voce.hasPrefix(PREFISSO_PARTENZE) {
                            PartenzeWatch(iniziale: String(voce.dropFirst(PREFISSO_PARTENZE.count)))
                        } else {
                            CorsaWatch(treno: voce)
                        }
                    }
            }
            .environmentObject(archivio)
            // il viaggio comincia (o e' in corso) sull'iPhone: qui si apre da solo
            .onChange(of: archivio.viaggio == nil) { _, finito in
                if finito { percorso.removeAll { $0 == VOCE_VIAGGIO } } else if percorso.isEmpty || percorso.last == VOCE_CASA { percorso = [VOCE_VIAGGIO] }
            }
            .onAppear {
                if archivio.viaggio != nil { percorso = [VOCE_VIAGGIO] }
                // prove sul simulatore: -provaTreno YES apre il primo treno del tabellone di esempio
                if UserDefaults.standard.bool(forKey: "provaTreno"),
                   let treno = archivio.stato?.fermate.flatMap({ $0.righe }).compactMap({ $0.treno }).first {
                    percorso = [treno]
                }
                // -provaCasa YES apre "Portami a casa"
                if UserDefaults.standard.bool(forKey: "provaCasa") { percorso = [VOCE_CASA] }
                // -provaPartenze YES apre le partenze della prima linea che le ha
                if UserDefaults.standard.bool(forKey: "provaPartenze"),
                   let richiesta = archivio.stato?.fermate.flatMap({ $0.righe }).compactMap({ $0.partenze }).first {
                    percorso = [PREFISSO_PARTENZE + richiesta]
                }
            }
        }
    }
}

/** Le fermate, ognuna con le sue righe: linea, capolinea, "3' · 12' · 25'" (in oro se in tempo reale). */
struct TabelloneWatch: View {
    @EnvironmentObject private var archivio: ArchivioWatch
    @Environment(\.scenePhase) private var fase

    var body: some View {
        List {
            if let v = archivio.viaggio {
                NavigationLink(value: VOCE_VIAGGIO) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(v.titolo).font(.caption2).foregroundStyle(.secondary)
                        Text(v.passo).font(.headline).foregroundStyle(ColoriWatch.oro)
                    }
                }
            }
            if let stato = archivio.stato, stato.trenoTraPoco { trenoTuo(stato) }
            if let stato = archivio.stato, stato.fermate.isEmpty { portamiACasa(stato) }
            if let stato = archivio.stato, !stato.fermate.isEmpty {
                if let nota = stato.nota {
                    Text(nota).font(.footnote).foregroundStyle(ColoriWatch.oro)
                }
                ForEach(Array(stato.fermate.enumerated()), id: \.element.id) { i, fermata in
                    Section {
                        ForEach(Array(fermata.righe.enumerated()), id: \.offset) { _, riga in
                            if let treno = riga.treno {
                                // un treno: si vedono tutte le sue fermate
                                NavigationLink(value: treno) { RigaWatchVista(riga: riga) }
                            } else if let partenze = riga.partenze {
                                // bus, tram, metro: le partenze dal capolinea
                                NavigationLink(value: PREFISSO_PARTENZE + partenze) { RigaWatchVista(riga: riga) }
                            } else {
                                RigaWatchVista(riga: riga)
                            }
                        }
                        if fermata.righe.isEmpty {
                            Text(tx("Nessun passaggio a breve")).font(.footnote).foregroundStyle(.secondary)
                        }
                    } header: {
                        VStack(alignment: .leading, spacing: 1) {
                            // il nome che le hai dato sull'iPhone ("LAVORO"), sopra il nome della fermata
                            if !fermata.etichetta.isEmpty {
                                Text(fermata.etichetta.uppercased()).font(.system(size: 11, weight: .bold)).foregroundStyle(Color.oroPalina).textCase(nil)
                            }
                            Text((fermata.preferita ? "♥ " : "") + fermata.nome).font(.headline).textCase(nil)
                            Text(fermata.sotto).font(.caption2).foregroundStyle(.secondary).textCase(nil)
                        }
                    }
                    // al polso si guarda prima di tutto quanto manca: la strada per casa viene dopo la prima fermata
                    if i == 0 { portamiACasa(stato) }
                }
                if !stato.trenoTraPoco { trenoTuo(stato) }
                if let aggiornato = stato.aggiornato {
                    Text(stato.vecchio ? tx("iPhone non raggiungibile · {0}", aggiornato) : aggiornato)
                        .font(.caption2)
                        .foregroundStyle(stato.vecchio ? ColoriWatch.oro : .secondary)
                }
            } else if archivio.irraggiungibile {
                Text(tx("Apri Palina sull'iPhone: è lui che calcola i tempi.")).foregroundStyle(.secondary)
            } else {
                HStack { ProgressView(); Text(tx("Chiedo i tempi all'iPhone…")).font(.footnote) }
            }
            Button(tx("Aggiorna")) { archivio.chiedi(forza: true) }
                .tint(ColoriWatch.oro)
        }
        .navigationTitle("Palina")
        .task {
            // i minuti si ricalcolano ogni 15 secondi, i tempi si chiedono ogni 30
            while !Task.isCancelled {
                archivio.ricalcola()
                archivio.chiedi(forza: false)
                try? await Task.sleep(nanoseconds: 15_000_000_000)
            }
        }
        .onChange(of: fase) { _, nuova in if nuova == .active { archivio.chiedi(forza: true) } }
    }

    /** "Portami a casa": con un viaggio gia' in corso non serve. */
    @ViewBuilder
    private func portamiACasa(_ stato: StatoWatch) -> some View {
        if stato.casa, archivio.viaggio == nil {
            NavigationLink(value: VOCE_CASA) {
                Label(TestiCasaPolso.shared.TITOLO, systemImage: "house.fill").font(.headline).foregroundStyle(ColoriWatch.oro)
            }
            .accessibilityIdentifier("casa-polso")
        }
    }

    /** Il prossimo treno seguito: toccandolo si vedono le sue fermate. */
    @ViewBuilder
    private func trenoTuo(_ stato: StatoWatch) -> some View {
        if let t = stato.treno {
            NavigationLink(value: stato.trenoRichiesta) {
                VStack(alignment: .leading, spacing: 1) {
                    Text((TestiTreno.shared.TITOLO + " · " + t.giorno).uppercased()).font(.system(size: 11, weight: .bold)).foregroundStyle(Color.oroPalina).lineLimit(1).minimumScaleFactor(0.8)
                    Text(t.titolo).font(.footnote.bold()).lineLimit(2)
                    Text(t.stato).font(.headline).foregroundStyle(ColoriWatch.treno(t.codice))
                    if !t.testo.isEmpty { Text(t.testo).font(.caption2).foregroundStyle(.secondary).lineLimit(3) }
                }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityAddTraits(.isButton)
            .accessibilityLabel(TestiTreno.shared.TITOLO + ". " + t.perVoce)
            .accessibilityIdentifier("treno-polso")
        }
    }
}

/** La voce di navigazione di "Portami a casa". */
let VOCE_CASA = "casa"

/** I primi viaggi per casa, da dov'e' l'iPhone; toccandone uno l'iPhone guida e l'orologio segue i passi. */
struct CasaWatch: View {
    @EnvironmentObject private var archivio: ArchivioWatch
    @State private var casa: CasaPolso?
    @State private var senzaRisposta = false
    @State private var scelto: Int?
    @State private var partito = false
    @State private var tentativo = 0

    var body: some View {
        let testi = TestiCasaPolso.shared
        List {
            if partito {
                Text(testi.PARTITO).foregroundStyle(ColoriWatch.oro)
            } else if let casa {
                if let m = casa.messaggio { Text(m).font(.footnote).foregroundStyle(.secondary) }
                ForEach(Array(casa.viaggi.enumerated()), id: \.offset) { i, v in
                    Button { guida(i) } label: { viaggio(v, inCorso: scelto == i) }
                        .accessibilityElement(children: .ignore)
                        .accessibilityAddTraits(.isButton)
                        .accessibilityLabel(v.esci + ", " + v.arrivo + ". " + v.perVoce)
                        .accessibilityHint(testi.GUIDAMI)
                        .accessibilityIdentifier("viaggio-casa")
                }
                .disabled(scelto != nil)
                if casa.viaggi.isEmpty { riprova }
            } else if senzaRisposta {
                Text(testi.NON_RISPONDE).foregroundStyle(.secondary)
                riprova
            } else {
                HStack { ProgressView(); Text(testi.CERCO).font(.footnote) }
            }
        }
        .navigationTitle(testi.TITOLO)
        .task(id: tentativo) {
            senzaRisposta = false
            casa = nil
            prendi(await archivio.casa("cerca"))
        }
    }

    private var riprova: some View { Button(tx("Riprova")) { tentativo += 1 }.tint(ColoriWatch.oro) }

    private func prendi(_ esito: ArchivioWatch.EsitoCasa) {
        guard !Task.isCancelled else { return }
        switch esito {
        case .viaggi(let c): casa = c
        case .partito: partito = true
        case .niente: senzaRisposta = casa == nil
        }
    }

    /** Partito, il viaggio arriva dall'iPhone e si apre da solo. */
    private func guida(_ i: Int) {
        scelto = i
        Task {
            prendi(await archivio.casa("casa:\(i)"))
            scelto = nil
        }
    }

    private func viaggio(_ v: ViaggioCasa, inCorso: Bool) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(v.esci).font(.headline).foregroundStyle(ColoriWatch.oro)
            Text(v.arrivo).font(.footnote)
            HStack(spacing: 4) {
                ForEach(Array(v.pezzi.prefix(4).enumerated()), id: \.offset) { _, p in
                    if p.aPiedi {
                        Label(p.nome, systemImage: "figure.walk").labelStyle(.titleAndIcon).font(.caption2).foregroundStyle(.secondary)
                    } else {
                        Text(p.nome).font(.caption2.bold()).foregroundStyle(.white).lineLimit(1).minimumScaleFactor(0.7)
                            .padding(.horizontal, 5).padding(.vertical, 1).background(ColoriWatch.da(argb: p.colore), in: RoundedRectangle(cornerRadius: 4))
                    }
                }
            }
            if !v.primo.isEmpty { Text(v.primo).font(.caption2).foregroundStyle(.secondary).lineLimit(2) }
            HStack(spacing: 6) {
                Text(TestiCasaPolso.shared.GUIDAMI).font(.caption.bold()).foregroundStyle(ColoriWatch.oro)
                if inCorso { ProgressView().frame(width: 16, height: 16) }
            }
        }
    }
}

struct RigaWatchVista: View {
    let riga: RigaWatch

    var body: some View {
        HStack(alignment: .center, spacing: 6) {
            Text(riga.linea)
                .font(.caption.bold())
                .foregroundStyle(.white)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .padding(.horizontal, 5)
                .padding(.vertical, 2)
                .background(ColoriWatch.da(argb: riga.colore), in: RoundedRectangle(cornerRadius: 4))
            VStack(alignment: .leading, spacing: 1) {
                Text(riga.capolinea).font(.caption2).lineLimit(1).foregroundStyle(.secondary)
                Text(riga.avviso ?? riga.passaggi)
                    .font(.body.bold())
                    .foregroundStyle(riga.tempoReale || riga.avviso != nil ? ColoriWatch.oro : .primary)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(riga.perVoce)
    }
}

/** La voce di navigazione che apre il viaggio in corso. */
let VOCE_VIAGGIO = "viaggio"

/** Il viaggio in corso sull'iPhone: il passo di adesso, grande, i pulsanti e i passi dopo. */
struct ViaggioWatch: View {
    @EnvironmentObject private var archivio: ArchivioWatch

    var body: some View {
        TimelineView(.periodic(from: .now, by: 15)) { ora in
            List {
                if let v = archivio.viaggio {
                    let adesso = Int64(ora.date.timeIntervalSince1970 * 1000)
                    if v.daSvegliare {
                        Button { archivio.azioneViaggio("sveglio") } label: {
                            Text(TestiSveglia.shared.FERMA).font(.headline).foregroundStyle(Color.black).frame(maxWidth: .infinity)
                        }
                        // in un elenco il colore del pulsante e' lo sfondo della riga
                        .listRowBackground(RoundedRectangle(cornerRadius: 16).fill(ColoriWatch.oro))
                        .accessibilityIdentifier("sono-sveglio")
                    }
                    VStack(spacing: 3) {
                        Text(v.passo).font(.headline).foregroundStyle(ColoriWatch.oro).multilineTextAlignment(.center)
                        if v.contoMs > 0 {
                            let minuti = (v.contoMs - adesso) / 60_000
                            Text(minuti >= 1 ? "\(minuti) min" : tx("ora§adesso")).font(.system(size: 30, weight: .black, design: .rounded))
                        }
                        Text(v.testo).font(.footnote).multilineTextAlignment(.center)
                        Text(v.dettaglio).font(.caption2).foregroundStyle(.secondary).multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity)
                    .listRowBackground(Color.clear)
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("passo-polso")
                    if v.mostraUscito { Button(tx("Sto uscendo")) { archivio.azioneViaggio("uscito") } }
                    if v.mostraSuccessivo { Button(v.testoSuccessivo) { archivio.azioneViaggio("successivo") } }
                    if !v.poi.isEmpty {
                        Section(TestiPolso.shared.POI) {
                            ForEach(Array(v.poi.enumerated()), id: \.offset) { _, p in Text(p).font(.footnote) }
                        }
                    }
                    Text(v.vecchio(adessoMs: adesso) ? TestiPolso.shared.VECCHIO : TestiPolso.shared.aggiornato(ms: v.inviatoMs)).font(.caption2).foregroundStyle(.secondary)
                    Button(tx("Fine viaggio"), role: .destructive) { archivio.azioneViaggio("fine") }
                } else {
                    Text(TestiViaggio.shared.NESSUNO).foregroundStyle(.secondary)
                }
            }
        }
        .navigationTitle(archivio.viaggio?.titolo ?? TestiPolso.shared.IN_VIAGGIO)
    }
}

/** Le voci di navigazione che aprono le partenze dal capolinea (le altre sono treni). */
let PREFISSO_PARTENZE = "partenze:"

/** Le partenze di una linea dal capolinea, chieste all'iPhone: per ogni ora i minuti, in oro la prossima. */
struct PartenzeWatch: View {
    let iniziale: String
    @EnvironmentObject private var archivio: ArchivioWatch
    @State private var richiesta: String?
    @State private var domani = false
    @State private var letta: SchedaPartenze?
    @State private var errore: String?
    @State private var tentativo = 0
    /** La tabella resta aperta: le partenze passate e la prossima seguono l'ora. */
    @State private var adesso = Date()

    private var attuale: String { richiesta ?? iniziale }
    private var scheda: SchedaPartenze? { letta?.aggiornata(adessoMs: Int64(adesso.timeIntervalSince1970 * 1000)) }

    var body: some View {
        ScrollViewReader { scorri in
            List {
                Picker(TestiPartenze.shared.PARTENZE, selection: $domani) {
                    Text(TestiPartenze.shared.OGGI).tag(false)
                    Text(TestiPartenze.shared.DOMANI).tag(true)
                }
                if let scheda {
                    VStack(alignment: .leading) {
                        Text(scheda.titolo).font(.headline)
                        if !scheda.percorso.isEmpty { Text(scheda.percorso).font(.caption2).foregroundStyle(.secondary) }
                    }
                    if let messaggio = scheda.messaggio {
                        Text(messaggio).font(.footnote).foregroundStyle(ColoriWatch.oro)
                        if scheda.riprova { Button(tx("Riprova")) { tentativo += 1 }.tint(ColoriWatch.oro) }
                    } else if let riepilogo = scheda.riepilogo {
                        Text(riepilogo).font(.caption2).foregroundStyle(.secondary)
                    }
                    ForEach(Array(scheda.ore.enumerated()), id: \.offset) { i, ora in
                        HStack(alignment: .top, spacing: 6) {
                            Text(ora.ora).font(.footnote.bold().monospacedDigit()).frame(width: 24, alignment: .leading)
                            ora.minuti.reduce(Text("")) { testo, m in
                                testo + Text(m.minuti + "  ")
                                    .foregroundColor(m.prossima ? ColoriWatch.oro : (m.passata ? .secondary : .primary))
                                    .fontWeight(m.prossima ? .bold : .regular)
                            }
                            .font(.footnote.monospacedDigit())
                        }
                        .id(i)
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(ora.perVoce)
                    }
                    if let altra = scheda.altraDirezione {
                        Button(TestiPartenze.shared.CAMBIA_DIREZIONE) {
                            richiesta = archivio.altraRichiesta(attuale, direzione: Int(altra.int32Value), domani: domani)
                        }
                        .tint(ColoriWatch.oro)
                    }
                } else if let errore {
                    Text(errore).foregroundStyle(.secondary)
                    Button(tx("Riprova")) { tentativo += 1 }.tint(ColoriWatch.oro)
                } else {
                    HStack { ProgressView(); Text(tx("Chiedo le partenze all'iPhone…")).font(.footnote) }
                }
            }
            .onChange(of: letta) {
                if let i = scheda?.ore.firstIndex(where: { $0.minuti.contains { $0.prossima } }) { scorri.scrollTo(i, anchor: .top) }
            }
        }
        .navigationTitle(TestiPartenze.shared.PARTENZE)
        .onChange(of: domani) { _, nuovo in richiesta = archivio.altraRichiesta(attuale, direzione: nil, domani: nuovo) }
        .task(id: "\(attuale)#\(tentativo)") {
            errore = nil
            // la tabella dell'altra direzione (o di oggi) non resta sotto il titolo nuovo
            letta = nil
            let s = await archivio.partenze(richiesta: attuale)
            guard !Task.isCancelled else { return }
            if let s { letta = s } else { errore = tx("L'iPhone non risponde: riprova.") }
        }
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 30_000_000_000)
                adesso = Date()
            }
        }
    }
}

enum ColoriWatch {
    static let oro = Color(red: 0xF2 / 255, green: 0xA9 / 255, blue: 0)

    /** Come va il treno (VistaTreno.codice). */
    static func treno(_ codice: String) -> Color {
        switch codice {
        case "orario": return .green
        case "ritardo": return oro
        case "problema": return .red
        default: return .secondary
        }
    }

    static func da(argb: Int64) -> Color {
        let v = UInt32(truncatingIfNeeded: argb)
        return Color(red: Double((v >> 16) & 0xFF) / 255, green: Double((v >> 8) & 0xFF) / 255, blue: Double(v & 0xFF) / 255)
    }
}

/** Un treno sull'orologio: le fermate con l'ora (e il ritardo), in evidenza la tua stazione. */
struct CorsaWatch: View {
    let treno: String
    @EnvironmentObject private var archivio: ArchivioWatch
    @State private var stato: StatoCorsa?
    @State private var errore: String?
    @State private var tentativo = 0

    var body: some View {
        ScrollViewReader { scorri in
            List {
                if let stato {
                    VStack(alignment: .leading) {
                        Text(stato.titolo).font(.headline)
                        if let verso = stato.verso { Text(verso).font(.caption2).foregroundStyle(.secondary) }
                    }
                    if let e = stato.errore { Text(e).font(.footnote).foregroundStyle(.secondary) }
                    ForEach(Array(stato.righe.enumerated()), id: \.offset) { i, r in
                        HStack {
                            Text(r.nome)
                                .font(r.qui ? .body.bold() : .footnote)
                                .foregroundStyle(r.passata ? .secondary : (r.qui ? ColoriWatch.oro : .primary))
                                .strikethrough(r.soppressa)
                                .lineLimit(2)
                            Spacer()
                            VStack(alignment: .trailing, spacing: 0) {
                                Text(r.ora).font(.footnote.monospacedDigit())
                                    .foregroundStyle(r.oraPrevista != nil ? ColoriWatch.oro : .primary)
                                if let ritardo = r.ritardo { Text(ritardo).font(.caption2).foregroundStyle(ColoriWatch.oro) }
                            }
                        }
                        .id(i)
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(r.perVoce)
                    }
                } else if let errore {
                    Text(errore).foregroundStyle(.secondary)
                    Button(tx("Riprova")) { tentativo += 1 }.tint(ColoriWatch.oro)
                } else {
                    HStack { ProgressView(); Text(tx("Chiedo il treno all'iPhone…")).font(.footnote) }
                }
            }
            .onChange(of: stato?.qui) { _, qui in
                if let qui, qui >= 0 { scorri.scrollTo(Int(qui), anchor: .center) }
            }
        }
        .navigationTitle(tx("Treno"))
        .task(id: tentativo) {
            errore = nil
            let s = await archivio.corsa(treno: treno)
            guard !Task.isCancelled else { return }
            if let s { stato = s } else { errore = tx("L'iPhone non risponde: riprova.") }
        }
    }
}
