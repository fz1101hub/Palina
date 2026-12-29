import SwiftUI
import Motore

/** Una fermata: il tabellone (in cima le linee fissate) e le linee che ci passano. */
struct FermataVista: View {
    let fermataId: String
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var preferiti: Preferiti
    @EnvironmentObject private var navigazione: Navigazione
    @EnvironmentObject private var tragitti: Tragitti
    @EnvironmentObject private var seguito: Seguito
    @State private var rinominando = false
    @State private var nomeNuovo = ""
    @State private var motore: MotoreFermata?
    /** La versione dell'orario del motore: cambiata, se ne fa uno nuovo. */
    @State private var versioneMotore = -1
    @State private var voce: VoceFermata?
    @State private var linee: [VoceLinea] = []
    @State private var tabellone: TabelloneFermata?
    @State private var caricando = true
    @State private var avvisami: RigaDaAvvisare?
    @State private var avvisi: [SchedaAvviso] = []

    var body: some View {
        List {
            if let voce {
                Section {
                    VStack(alignment: .leading, spacing: 4) {
                        if let nome = preferiti.nome(fermataId) {
                            Text(nome.uppercased()).font(.system(size: 12, weight: .bold)).tracking(1.4).foregroundStyle(Tavolozza.accento)
                        }
                        Text(voce.nome).font(.title2.bold())
                        Text(voce.sotto).foregroundStyle(.secondary)
                    }
                    .accessibilityElement(children: .combine)
                }
                if let avviso = tabellone?.avviso {
                    Text(avviso).font(.footnote).foregroundStyle(Tavolozza.accento)
                }
                // "Fai prima a piedi": si tocca per i tempi dell'altra fermata
                if let c = tabellone?.consiglio {
                    Section {
                        NavigationLink(value: Destinazione.fermata(c.fermataId)) {
                            VStack(alignment: .leading, spacing: 3) {
                                Label(TestiSuggerimenti.shared.A_PIEDI, systemImage: "figure.walk").font(.subheadline.bold()).foregroundStyle(Tavolozza.accento)
                                Text(c.testo).font(.subheadline)
                            }
                            .accessibilityElement(children: .combine)
                        }
                        .listRowBackground(Tavolozza.oro.opacity(0.14))
                    }
                    .accessibilityIdentifier("fai-prima")
                }
                tempi
                // gli avvisi di Roma Mobilita' sotto i tempi d'attesa, che restano in cima
                SezioneAvvisi(avvisi: avvisi)
                // il nasone e il bagno a due passi, se ci sono: si tocca per la mappa
                if let f = archivio.orario?.fermata(id: fermataId), let vicino = PuntiUtili.shared.vicinoAllaFermata(lat: f.lat, lon: f.lon) {
                    NavigationLink(value: Destinazione.acqua(PostoAcqua(lat: f.lat, lon: f.lon, nome: f.nome))) {
                        Label(vicino, systemImage: "drop.fill").foregroundStyle(Tavolozza.accento)
                    }
                    .accessibilityIdentifier("acqua-vicina")
                }
                Section(tx("Linee")) {
                    ForEach(linee, id: \.self) { l in
                        NavigationLink(value: Destinazione.linea(RichiestaLinea(lineaId: l.lineaId, direzione: Int(l.direzione), fermata: fermataId))) {
                            HStack(spacing: 10) {
                                BadgeLinea(nome: l.nome, colore: l.colore, grande: true)
                                Text("→ \(l.capolinea)").lineLimit(2)
                            }
                        }
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(tx("Linea {0} verso {1}", l.nome, l.capolinea))
                    }
                }
            } else if archivio.orario != nil {
                Text(tx("Fermata non trovata.")).foregroundStyle(.secondary)
            } else {
                ProgressView()
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(voce?.nome ?? tx("Fermata"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    tragitti.versoFermata(fermataId)
                    navigazione.percorso.append(.tragitti)
                } label: {
                    Image(systemName: "point.topleft.down.to.point.bottomright.curvepath")
                }
                .accessibilityLabel(tx("Come arrivo qui"))
            }
            // una preferita si puo' chiamare "Casa", "Lavoro": in Home e nei widget
            if preferiti.eUnaPreferita(fermataId) {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        nomeNuovo = preferiti.nome(fermataId) ?? ""
                        rinominando = true
                    } label: {
                        Image(systemName: "pencil")
                    }
                    .accessibilityLabel(tx("Dai un nome alla fermata"))
                    .accessibilityIdentifier("nome-fermata")
                }
            }
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    preferiti.alternaPreferita(fermataId)
                } label: {
                    Image(systemName: preferiti.eUnaPreferita(fermataId) ? "heart.fill" : "heart")
                }
                .accessibilityLabel(preferiti.eUnaPreferita(fermataId) ? tx("Togli dai preferiti") : tx("Aggiungi ai preferiti"))
            }
        }
        // con l'orario nuovo (aggiornato mentre la schermata e' aperta) si riparte da quello
        .task(id: archivio.versione) { await segui() }
        // per "Di solito a quest'ora" in Home: l'apertura resta sul telefono
        .onAppear { preferiti.registraApertura(fermataId) }
        .task(id: archivio.versione) {
            // una stazione della metro: hai usato la sua linea (dove passano dieci bus non si sa quale)
            if let orario = archivio.orario { ScelteAvvisi.condivise.registra(SceltaAvvisiKt.lineeUsateAprendo(orario: orario, fermataId: fermataId)) }
            if let orario = archivio.orario { avvisi = (try? await AvvisiServizioKt.avvisiPerFermata(orario: orario, fermataId: fermataId)) ?? [] }
        }
        .alert(tx("Dai un nome alla fermata"), isPresented: $rinominando) {
            TextField(tx("Nome"), text: $nomeNuovo)
            Button(tx("Annulla"), role: .cancel) {}
            Button(tx("Salva")) { preferiti.rinomina(fermataId, nomeNuovo) }
        } message: {
            Text(tx("Per esempio «Casa» o «Lavoro»: lo vedi in Home e nei widget. Lascia vuoto per toglierlo."))
        }
        .sheet(item: $avvisami) { r in
            AvvisamiVista(fermataId: r.fermataId, lineaId: r.lineaId, capolinea: r.capolinea)
                .presentationDetents([.large])
        }
        .onChange(of: preferiti.fissate) { _, nuove in
            motore?.impostaFissate(chiavi: nuove)
            tabellone = motore?.tabellone()
        }
    }

    @ViewBuilder
    private var tempi: some View {
        let t = tabellone
        if let t, t.conFissate {
            Section(tx("Le tue linee")) {
                ForEach(t.fissate, id: \.self) { riga(for: $0) }
                ForEach(t.fissateSenzaPassaggi, id: \.self) { nome in
                    Text(tx("{0} · non passa nei prossimi 90 minuti", nome)).foregroundStyle(.secondary)
                }
            }
        }
        Section {
            if let t, !t.altre.isEmpty {
                ForEach(t.altre, id: \.self) { riga(for: $0) }
            } else if caricando {
                HStack { ProgressView(); Text(tx("Leggo i tempi…")).foregroundStyle(.secondary) }
            } else if t?.fissate.isEmpty ?? true {
                Text(t?.vuoto ?? tx("Nessun passaggio nei prossimi 90 minuti.")).foregroundStyle(.secondary)
            }
        } header: {
            Text(t?.conFissate == true ? tx("Altre linee") : tx("Prossimi passaggi"))
        } footer: {
            VStack(alignment: .leading, spacing: 4) {
                if let suggerimento = t?.suggerimento { Text(suggerimento) }
                if let aggiornato = t?.aggiornato { Text(aggiornato) }
            }
        }
    }

    /** Una riga: si apre la linea con la sua vettura (o il treno); scorrendo si fissa o si toglie. */
    private func riga(for riga: RigaArrivo) -> some View {
        // un treno apre tutte le sue fermate; un bus la linea con la sua vettura
        NavigationLink(value: riga.treno.map { Destinazione.corsa($0) } ?? Destinazione.linea(RichiestaLinea(
            lineaId: riga.lineaId,
            direzione: Int(riga.direzione),
            corsa: riga.corsaId.isEmpty ? nil : riga.corsaId,
            fermata: fermataId
        ))) {
            RigaTabellone(riga: riga)
        }
        .swipeActions(edge: .trailing) {
            Button {
                if let chiave = motore?.chiaveDaFissare(lineaId: riga.lineaId) { preferiti.alternaFissata(chiave) }
            } label: {
                Label(riga.fissata ? tx("Togli") : tx("Fissa"), systemImage: riga.fissata ? "pin.slash" : "pin")
            }
            .tint(Tavolozza.oro)
            Button {
                avvisami = RigaDaAvvisare(riga: riga, fermata: fermataId)
            } label: {
                Label(tx("Avvisami"), systemImage: "bell")
            }
            .tint(Tavolozza.porpora)
        }
        .contextMenu {
            Button {
                avvisami = RigaDaAvvisare(riga: riga, fermata: fermataId)
            } label: {
                Label(tx("Avvisami per il {0}", riga.nome), systemImage: "bell")
            }
            Button {
                Task { await seguito.segui(fermataId: riga.fermataLinea.isEmpty ? fermataId : riga.fermataLinea, lineaId: riga.lineaId, capolinea: riga.capolineaChiave) }
            } label: {
                Label(tx("Segui il {0}: avviso 2 minuti prima", riga.nome), systemImage: "bell.badge")
            }
            Button {
                if let chiave = motore?.chiaveDaFissare(lineaId: riga.lineaId) { preferiti.alternaFissata(chiave) }
            } label: {
                Label(riga.fissata ? tx("Togli dalle tue linee") : tx("Fissa in cima"), systemImage: riga.fissata ? "pin.slash" : "pin")
            }
        }
        .accessibilityAction(named: riga.fissata ? tx("Togli il {0} dalle tue linee", riga.nome) : tx("Fissa il {0} in cima", riga.nome)) {
            if let chiave = motore?.chiaveDaFissare(lineaId: riga.lineaId) { preferiti.alternaFissata(chiave) }
        }
        .accessibilityAction(named: tx("Avvisami per il {0}", riga.nome)) {
            avvisami = RigaDaAvvisare(riga: riga, fermata: fermataId)
        }
    }

    /** I tempi si chiedono ogni 30 secondi; in mezzo i minuti si ricalcolano ogni 5. */
    private func segui() async {
        guard let orario = archivio.orario else { return }
        let m: MotoreFermata
        if let motore, versioneMotore == archivio.versione {
            m = motore
        } else {
            m = MotoreFermata(orario: orario, fermataId: fermataId)
            versioneMotore = archivio.versione
        }
        motore = m
        m.impostaFissate(chiavi: preferiti.fissate)
        voce = m.intestazione()
        linee = m.linee()
        var ultimaRichiesta = Date.distantPast
        while !Task.isCancelled {
            await Davanti.aspetta()
            if Date().timeIntervalSince(ultimaRichiesta) >= 30 {
                ultimaRichiesta = Date()
                if let nuovo = try? await m.aggiorna() { tabellone = nuovo }
                if caricando, Prova.apriPrimoTreno,
                   let treno = ((tabellone?.fissate ?? []) + (tabellone?.altre ?? [])).compactMap({ $0.treno }).first {
                    navigazione.percorso.append(.corsa(treno))
                }
                // prove: -provaAvvisami YES apre "Avvisami" per la prima linea del tabellone
                if caricando, Prova.avvisami, let prima = ((tabellone?.fissate ?? []) + (tabellone?.altre ?? [])).first {
                    avvisami = RigaDaAvvisare(riga: prima, fermata: fermataId)
                }
                // prove: -provaSegui YES segue la prima linea del tabellone
                if caricando, Prova.segui, let prima = ((tabellone?.fissate ?? []) + (tabellone?.altre ?? [])).first {
                    await seguito.avvisami(fermataId: fermataId, lineaId: prima.lineaId, capolinea: prima.capolineaChiave, quando: "cinque", scendi: true, blocco: true, posizione: nil)
                }
                caricando = false
            } else {
                tabellone = m.tabellone()
            }
            try? await Task.sleep(nanoseconds: 5_000_000_000)
        }
    }
}

/** La riga per cui si apre "Avvisami". */
struct RigaDaAvvisare: Identifiable {
    /** La fermata della linea (nelle stazioni unite la sua banchina), come su Android. */
    let fermataId: String
    let lineaId: String
    /** Il capolinea com'e' nei dati (vuoto se non si sa), non il testo mostrato. */
    let capolinea: String
    var id: String { fermataId + "|" + lineaId + "|" + capolinea }

    init(riga: RigaArrivo, fermata: String) {
        fermataId = riga.fermataLinea.isEmpty ? fermata : riga.fermataLinea
        lineaId = riga.lineaId
        capolinea = riga.capolineaChiave
    }
}

/** Una riga del tabellone: linea, direzione, "poi 12 · 25 min" e i minuti (in oro se in tempo reale). */
struct RigaTabellone: View {
    let riga: RigaArrivo
    @AppStorage("cifre_led") private var cifreLed = true

    var body: some View {
        HStack(spacing: 10) {
            BadgeLinea(nome: riga.nome, colore: riga.colore, grande: true)
            VStack(alignment: .leading, spacing: 2) {
                Text(riga.capolinea)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(riga.capolineaNoto ? Color.primary : Color.secondary)
                    .lineLimit(3)
                if !riga.poi.isEmpty {
                    Text(riga.poi).font(.caption).foregroundStyle(.secondary)
                }
                // "Questo è pieno: il prossimo passa 4 min dopo"
                if !riga.consiglio.isEmpty {
                    Text(riga.consiglio).font(.caption.bold()).foregroundStyle(Tavolozza.accento)
                }
                // dalla sera: e' l'ultimo (o il penultimo) di oggi
                if !riga.ultima.isEmpty {
                    Text(riga.ultima.uppercased())
                        .font(.system(size: 11, weight: .bold))
                        .tracking(1)
                        .foregroundStyle(Tavolozza.accento)
                        .accessibilityIdentifier("ultima-corsa")
                }
            }
            Spacer(minLength: 4)
            if riga.fissata {
                Image(systemName: "pin.fill").font(.caption).foregroundStyle(Tavolozza.accento).accessibilityHidden(true)
            }
            VStack(alignment: .trailing, spacing: 2) {
                if riga.minuti {
                    Text(riga.attesa + "′")
                        .font(Tavolozza.cifre(26, aPunti: cifreLed))
                        .foregroundStyle(riga.tempoReale ? Tavolozza.accento : Color.secondary)
                } else {
                    Text(riga.attesa)
                        .font(.subheadline.bold())
                        .foregroundStyle(riga.tempoReale || riga.evidenzia ? Tavolozza.accento : Color.secondary)
                }
                Text(riga.sotto)
                    .font(.caption2.weight(riga.tempoReale || riga.evidenzia ? .bold : .regular))
                    .foregroundStyle(riga.tempoReale || riga.evidenzia ? Tavolozza.accento : Color.secondary)
            }
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(riga.perVoce)
        .accessibilityIdentifier("arrivo")
    }
}
