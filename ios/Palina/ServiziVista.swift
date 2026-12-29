import SwiftUI
import Motore

// Lo stato della metro, il biglietto, l'ultimo mezzo per casa, gli appuntamenti e "Il
// tuo mese": le viste. Testi e calcoli sono nel motore, uguali su Android.

private func adessoMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

extension StatoLineaFerro {
    /** Il colore dello stato: sul tema scuro si schiarisce, se no non si legge. */
    var coloreVista: Color {
        let chiaro = UIColor(Color(argb: coloreStato))
        let scuro: UIColor
        switch codice {
        case "regolare": scuro = UIColor(red: 0x81 / 255, green: 0xC7 / 255, blue: 0x84 / 255, alpha: 1)
        case "avviso", "stazione": scuro = UIColor(Tavolozza.oro)
        case "ferma": scuro = UIColor(red: 0xEF / 255, green: 0x9A / 255, blue: 0x9A / 255, alpha: 1)
        default: scuro = .secondaryLabel
        }
        return Color(uiColor: UIColor { $0.userInterfaceStyle == .dark ? scuro : chiaro })
    }
}

/** Il bollino di una linea ("A", "MM") con il suo colore. */
private struct Bollino: View {
    let linea: StatoLineaFerro
    var grande = false

    var body: some View {
        Text(linea.sigla)
            .font(grande ? .headline.bold() : .caption.bold())
            .foregroundStyle(.white)
            .lineLimit(1)
            .padding(.horizontal, 6)
            .frame(minWidth: grande ? 44 : 24, minHeight: grande ? 32 : 20)
            .background(Color(argb: linea.colore), in: RoundedRectangle(cornerRadius: 6))
    }
}

/** I pulsanti a pillola della Home, come "Adesso / Parti alle…". */
private struct Pillolone<Contenuto: View>: View {
    @ViewBuilder let contenuto: Contenuto

    var body: some View {
        contenuto
            .font(.subheadline)
            .foregroundStyle(Color.primary)
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(Color(.secondarySystemGroupedBackground), in: Capsule())
            .overlay(Capsule().stroke(Color(.separator), lineWidth: 0.5))
    }
}

/**
 * In cima alla Home: lo stato della metro ("Metro ✓", o le linee che non vanno), "Ho
 * timbrato" e "Il tuo mese". Una riga sola, che scorre se non ci sta.
 */
struct PulsantiHome: View {
    @ObservedObject private var servizi = Servizi.condivisi
    @ObservedObject private var scelte = ScelteHome.condivise
    @EnvironmentObject private var navigazione: Navigazione

    private let tasti = TastiHome.shared

    /** Quelli che adesso non servono: il biglietto con l'abbonamento, "Il tuo mese" e la mappa se spenti. */
    private var assenti: Set<String> {
        var via = Set<String>()
        if servizi.biglietto?.valido(adessoMs: adessoMs()) == true || servizi.abbonamento?.valido(ms: adessoMs()) == true { via.insert(tasti.TIMBRA) }
        if !servizi.contaMese { via.insert(tasti.MESE) }
        if !servizi.mappaDalVivo { via.insert(tasti.MAPPA) }
        return via
    }

    var body: some View {
        // "Altro" resta fermo a destra: gli altri scorrono
        HStack(spacing: 8) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(tasti.inHome(s: scelte.pulsanti, assenti: assenti), id: \.self) { codice in
                        if codice == tasti.STATO {
                            Button { apri(codice) } label: { Pillolone { stato } }
                                .buttonStyle(.plain)
                                .accessibilityElement(children: .ignore)
                                .accessibilityAddTraits(.isButton)
                                .accessibilityLabel([TestiStatoMetro.shared.TITOLO, servizi.statoMetro?.riassunto].compactMap { $0 }.joined(separator: ". "))
                                .accessibilityIdentifier("stato-metro")
                        } else if codice == tasti.TIMBRA {
                            Menu { tipiBiglietto } label: { Pillolone { Text(TestiBiglietto.shared.TIMBRATO) } }
                                .accessibilityIdentifier("timbra")
                        } else {
                            Button { apri(codice) } label: { Pillolone { Text(tasti.breve(codice: codice)) } }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier(codice)
                        }
                    }
                }
            }
            altro.fixedSize()
        }
    }

    /** Quelli che non stanno in Home, e dove si scelgono. */
    private var altro: some View {
        Menu {
            ForEach(tasti.inAltro(s: scelte.pulsanti, assenti: assenti), id: \.self) { codice in
                if codice == tasti.TIMBRA {
                    Menu(tasti.titolo(codice: codice)) { tipiBiglietto }
                } else {
                    Button { apri(codice) } label: {
                        Text(tasti.titolo(codice: codice))
                        // anche da qui si vede se la metro non va
                        if codice == tasti.STATO, let r = servizi.statoMetro?.riassunto { Text(r) }
                    }
                }
            }
            Divider()
            Button { navigazione.percorso.append(.pulsantiHome) } label: { Label(TestiPulsantiHome.shared.SCEGLI, systemImage: "slider.horizontal.3") }
        } label: {
            Pillolone { HStack(spacing: 4) { Text(TestiPulsantiHome.shared.ALTRO); Image(systemName: "chevron.down").font(.caption2.bold()) } }
        }
        .accessibilityIdentifier("altro")
    }

    @ViewBuilder
    private var tipiBiglietto: some View {
        ForEach(BigliettoKt.tipiBiglietto(), id: \.codice) { t in
            Button { servizi.timbra(t.codice) } label: {
                Text(t.nome)
                Text(t.spiegazione)
            }
        }
    }

    private func apri(_ codice: String) {
        if codice == tasti.VOLO { SceltaVolo.condivisa.apri() }
        if let dove = Self.destinazioni[codice] { navigazione.percorso.append(dove) }
    }

    private static let destinazioni: [String: Destinazione] = [
        "stato": .stato, "rete": .rete, "mappa": .mappa, "inquadra": .inquadra, "raggio": .raggio, "incontro": .incontro, "acqua": .acqua(nil),
        "vedere": .vedere, "ztl": .ztl, "volo": .volo, "settimana": .settimana, "mese": .mese,
    ]

    private var stato: some View {
        HStack(spacing: 5) {
            Text(TestiStatoMetro.shared.BREVE)
            if let s = servizi.statoMetro {
                if s.inBreve.isEmpty {
                    if let prima = s.linee.first { Text(s.segno).bold().foregroundStyle(prima.coloreVista) }
                }
                ForEach(s.inBreve, id: \.lineaId) { l in
                    Bollino(linea: l)
                    Text(l.segno).bold().foregroundStyle(l.coloreVista)
                }
            }
        }
    }
}

// MARK: - Il biglietto

/** Il biglietto in corso: quanto resta e fino a quando; vuoto se non c'e' o e' scaduto. */
struct SchedaBiglietto: View {
    @ObservedObject private var servizi = Servizi.condivisi

    var body: some View {
        TimelineView(.periodic(from: .now, by: 15)) { _ in
            if let c = BigliettoKt.cartaBiglietto(b: servizi.biglietto, adessoMs: adessoMs()) {
                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        VStack(alignment: .leading, spacing: 1) {
                            Text(c.titolo).font(.body.bold())
                            Text(c.sotto).font(.footnote).foregroundStyle(.secondary)
                        }
                        Spacer()
                        Text(c.resta).font(.title3.bold()).monospacedDigit().foregroundStyle(Tavolozza.accento)
                        Menu {
                            Button(TestiBiglietto.shared.DI_NUOVO) { servizi.timbra(servizi.biglietto?.tipo) }
                            Button(TestiBiglietto.shared.TOGLI, role: .destructive) { servizi.timbra(nil) }
                        } label: {
                            Image(systemName: "ellipsis.circle").foregroundStyle(.secondary).frame(minWidth: 32, minHeight: 32)
                        }
                        .accessibilityLabel(TestiBiglietto.shared.TITOLO)
                        .accessibilityIdentifier("menu-biglietto")
                    }
                    ProgressView(value: c.parte).tint(c.quasi ? Tavolozza.porpora : Tavolozza.oro).accessibilityHidden(true)
                }
                .padding(.vertical, 2)
                .accessibilityElement(children: .contain)
                .accessibilityLabel(c.perVoce)
                .accessibilityIdentifier("biglietto")
            }
        }
    }
}

/** Nel dettaglio di un tragitto: che biglietto serve, con "Ho timbrato" quando si sale. */
struct RigaBiglietto: View {
    let biglietto: BigliettoTragitto

    var body: some View {
        HStack {
            Label(biglietto.testo, systemImage: "ticket").font(.footnote).foregroundStyle(.secondary)
            Spacer(minLength: 8)
            if biglietto.codice == "bit" || biglietto.codice == "due" {
                Button(TestiBiglietto.shared.TIMBRATO) { Servizi.condivisi.timbra("BIT") }
                    .buttonStyle(.borderless)
                    .font(.footnote.bold())
                    .foregroundStyle(Tavolozza.accento)
            }
        }
        .accessibilityIdentifier("biglietto-tragitto")
    }
}

// MARK: - L'abbonamento

/** In Home, quando sta per scadere o e' scaduto da poco. */
struct SchedaAbbonamento: View {
    let abbonamento: Abbonamento
    let carta: CartaAbbonamento

    var body: some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text(carta.titolo).font(.body.bold())
                Text(carta.sotto).font(.footnote).foregroundStyle(carta.valido ? Color.secondary : Tavolozza.accento)
            }
            Spacer(minLength: 8)
            Button(TestiAbbonamento.shared.RINNOVATO) {
                Servizi.condivisi.impostaAbbonamento(AbbonamentoKt.abbonamentoRinnovato(a: abbonamento, adessoMs: adessoMs()))
            }
            .buttonStyle(.borderless)
            .font(.subheadline.bold())
            .foregroundStyle(Tavolozza.accento)
        }
        .accessibilityIdentifier("scheda-abbonamento")
    }
}

/** Nelle Impostazioni: quale abbonamento e fino a quando. */
struct SceltaAbbonamento: View {
    @ObservedObject private var servizi = Servizi.condivisi

    var body: some View {
        let testi = TestiAbbonamento.shared
        let a = servizi.abbonamento
        Picker(testi.TITOLO, selection: Binding(
            get: { a?.tipo ?? "" },
            set: { tipo in
                guard tipo != (a?.tipo ?? "") else { return }
                servizi.impostaAbbonamento(tipo.isEmpty ? nil : AbbonamentoKt.abbonamentoNuovo(tipo: tipo, adessoMs: adessoMs()))
                if !tipo.isEmpty { Task { await servizi.chiediNotifiche(); await servizi.programma() } }
            }
        )) {
            Text(testi.NESSUNO).tag("")
            ForEach(AbbonamentoKt.tipiAbbonamento(), id: \.codice) { t in Text(t.nome).tag(t.codice) }
        }
        .accessibilityIdentifier("abbonamento")
        if let a {
            DatePicker(testi.SCADE, selection: Binding(
                get: { Date(timeIntervalSince1970: Double(a.mezzogiorno()) / 1000) },
                set: { servizi.impostaAbbonamento(AbbonamentoKt.conScadenza(a: a, ms: Int64($0.timeIntervalSince1970 * 1000))) }
            ), displayedComponents: .date)
            .environment(\.locale, Locale(identifier: Lingue.shared.attuale.codice))
            .environment(\.timeZone, Calendar.diRoma.timeZone)
            .accessibilityIdentifier("scadenza-abbonamento")
            if let c = AbbonamentoKt.cartaAbbonamento(a: a, adessoMs: adessoMs()) {
                Text(c.sotto).font(.footnote).foregroundStyle(c.valido ? Color.secondary : Tavolozza.accento)
            }
            RigaAnticipoNotifica(voce: OrariNotifiche.companion.ABBONAMENTO_GIORNI)
            RigaOraNotifica(voce: OrariNotifiche.companion.ABBONAMENTO)
        }
        // con l'abbonamento valido non c'e' niente da timbrare
        if a?.valido(ms: adessoMs()) != true {
            RigaAnticipoNotifica(voce: OrariNotifiche.companion.BIGLIETTO, titolo: TestiOrari.shared.BIGLIETTO)
            Text(TestiOrari.shared.BIGLIETTO_NOTA).font(.footnote).foregroundStyle(.secondary)
        }
    }
}

// MARK: - Gli appuntamenti

struct CartaAppuntamento: View {
    let appuntamento: PartenzaAppuntamento

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(appuntamento.titolo).font(.body.bold()).lineLimit(2).foregroundStyle(Color.primary)
            Text(appuntamento.esci).font(.subheadline.bold()).foregroundStyle(Tavolozza.accento)
            Text(appuntamento.viaggio).font(.footnote).foregroundStyle(Color.secondary)
            if !appuntamento.dove.isEmpty { Text(appuntamento.dove).font(.footnote).foregroundStyle(Color.secondary).lineLimit(1) }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(appuntamento.perVoce)
        .accessibilityIdentifier("appuntamento")
    }
}

// MARK: - Lo stato della metro

struct StatoMetroVista: View {
    @ObservedObject private var servizi = Servizi.condivisi
    @EnvironmentObject private var archivio: Archivio

    var body: some View {
        List {
            Section { NavigationLink(TestiMappaRete.shared.TITOLO, value: Destinazione.rete).foregroundStyle(Tavolozza.accento).accessibilityIdentifier("apri-rete") }
            if let s = servizi.statoMetro {
                Section {
                    ForEach(s.linee, id: \.lineaId) { l in
                        NavigationLink(value: Destinazione.linea(RichiestaLinea(lineaId: l.lineaId))) {
                            HStack(spacing: 12) {
                                Bollino(linea: l, grande: true)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(l.nome).font(.body.bold())
                                    Text(l.stato).font(.subheadline.weight(.medium)).foregroundStyle(l.coloreVista)
                                    if !l.dettaglio.isEmpty { Text(l.dettaglio).font(.footnote).foregroundStyle(.secondary) }
                                }
                                Spacer(minLength: 4)
                                Text(l.segno).font(.title3.bold()).foregroundStyle(l.coloreVista)
                            }
                        }
                        .accessibilityElement(children: .ignore)
                        .accessibilityAddTraits(.isButton)
                        .accessibilityLabel(l.perVoce)
                        .accessibilityIdentifier("stato-" + l.lineaId)
                    }
                } header: {
                    Text(s.riassunto).textCase(nil).font(.subheadline)
                } footer: {
                    Text(TestiStatoMetro.shared.aggiornato(ms: s.calcolato) + ". " + TestiStatoMetro.shared.FONTE)
                }
            } else {
                HStack(spacing: 10) { ProgressView(); Text(tx("Controllo gli avvisi…")).foregroundStyle(.secondary) }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(TestiStatoMetro.shared.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .refreshable { await servizi.aggiornaStatoMetro() }
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { Task { await servizi.aggiornaStatoMetro() } } label: { Image(systemName: "arrow.clockwise") }
                    .accessibilityLabel(tx("Aggiorna"))
            }
        }
        // appena c'e' l'orario si sa anche quando la metro e' chiusa
        .task(id: archivio.versione) {
            if let orario = archivio.orario { servizi.prepara(orario: orario) }
            while !Task.isCancelled {
                await Davanti.aspetta()
                await servizi.aggiornaStatoMetro()
                try? await Task.sleep(nanoseconds: 5 * 60 * 1_000_000_000)
            }
        }
    }
}

// MARK: - Il tuo mese

struct MeseVista: View {
    @ObservedObject private var servizi = Servizi.condivisi
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var preferiti: Preferiti
    @State private var scelto: String?

    var body: some View {
        let mesi = DiarioKt.mesiDelDiario(d: servizi.diario, adessoMs: adessoMs())
        // spento e riacceso, i mesi di prima non ci sono piu'
        let mese = scelto.flatMap { mesi.contains($0) ? $0 : nil } ?? mesi.first ?? ""
        let r = DiarioKt.riassuntoMese(d: servizi.diario, chiave: mese, orario: archivio.orario, nomiFermate: preferiti.nomi)
        List {
            if mesi.count > 1 {
                Picker(TestiDiario.shared.TITOLO, selection: Binding(get: { mese }, set: { scelto = $0 })) {
                    ForEach(mesi.prefix(12), id: \.self) { m in
                        Text(DiarioKt.riassuntoMese(d: [:], chiave: m, orario: nil, nomiFermate: [:]).titolo).tag(m)
                    }
                }
                .labelsHidden()
                .pickerStyle(.menu)
            }
            if let vuoto = r.vuoto {
                if servizi.contaMese { Section { Text(vuoto).foregroundStyle(.secondary) } }
            } else {
                Section {
                    LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 16) {
                        ForEach(Array(r.numeri.enumerated()), id: \.offset) { _, n in
                            VStack(spacing: 2) {
                                Text(n.valore).font(.largeTitle.bold()).monospacedDigit().foregroundStyle(Tavolozza.accento)
                                Text(n.etichetta).font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
                            }
                            .accessibilityElement(children: .combine)
                        }
                    }
                    .padding(.vertical, 8)
                } header: {
                    Text(r.titolo)
                }
                barre(TestiDiario.shared.LINEE, r.linee)
                barre(TestiDiario.shared.FERMATE, r.fermate)
            }
            Section { NavigationLink(TestiConto.shared.TITOLO, value: Destinazione.conviene).foregroundStyle(Tavolozza.accento).accessibilityIdentifier("apri-conto") }
            Section { InterruttoreMese() }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(TestiDiario.shared.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("schermo-mese")
    }

    @ViewBuilder
    private func barre(_ titolo: String, _ voci: [BarraMese]) -> some View {
        if !voci.isEmpty {
            Section(titolo) {
                ForEach(voci, id: \.id) { b in
                    VStack(alignment: .leading, spacing: 5) {
                        HStack {
                            Text(b.nome).lineLimit(1)
                            Spacer()
                            Text(b.valore).font(.footnote).foregroundStyle(.secondary)
                        }
                        ProgressView(value: min(max(b.parte, 0.02), 1)).tint(Color(argb: b.colore))
                    }
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(b.nome + ": " + b.valore)
                }
            }
        }
    }
}

// MARK: - Gli interruttori nelle Impostazioni

/** Un interruttore con la sua spiegazione, come quelli degli avvisi. */
struct InterruttoreServizio: View {
    let titolo: String
    let testo: String
    let acceso: Bool
    let codice: String
    let cambia: (Bool) -> Void

    var body: some View {
        Toggle(isOn: Binding(get: { acceso }, set: { cambia($0) })) {
            VStack(alignment: .leading, spacing: 2) {
                Text(titolo)
                Text(testo).font(.footnote).foregroundStyle(.secondary)
            }
        }
        .tint(Tavolozza.oro)
        .accessibilityIdentifier(codice)
    }
}

/** "L'ultimo mezzo per casa": spento finche' non lo si accende; poi la casa, quanto prima e cosa direbbe stasera. */
struct SceltaUltimoMezzoVista: View {
    @ObservedObject private var servizi = Servizi.condivisi
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var navigazione: Navigazione
    @State private var stasera: String?

    var body: some View {
        let testi = TestiUltimoMezzo.shared
        let scelta = servizi.ultimoMezzo
        InterruttoreServizio(titolo: testi.TITOLO, testo: testi.SPIEGAZIONE, acceso: scelta.attivo, codice: "ultimo-mezzo") { acceso in
            servizi.impostaUltimoMezzo(scelta.conAttivo(si: acceso))
            guard acceso else { return }
            Task { await servizi.chiediNotifiche() }
            if scelta.casa == nil { navigazione.percorso.append(.luogo(campo: "casa", testo: "")) }
        }
        .task(id: "\(CodificaUltimoMezzo.shared.scrivi(s: scelta))#\(archivio.versione)") { stasera = await servizi.anteprimaUltimoMezzo() }
        if scelta.attivo {
            NavigationLink(value: Destinazione.luogo(campo: "casa", testo: "")) {
                HStack {
                    Text(testi.DOVE)
                    Spacer()
                    Text(scelta.casa?.nome ?? testi.SCEGLI).foregroundStyle(Tavolozza.accento).lineLimit(1)
                }
            }
            .accessibilityIdentifier("scegli-casa")
            Picker(testi.ANTICIPO, selection: Binding(get: { scelta.anticipo }, set: { servizi.impostaUltimoMezzo(scelta.conAnticipo(minuti: $0)) })) {
                ForEach(TestiOrari.shared.ultimoMezzo(adesso: scelta.anticipo), id: \.valore) { o in Text(o.testo).tag(o.valore) }
            }
            .tint(Tavolozza.accento)
            if let stasera { Text(stasera).font(.footnote).foregroundStyle(.secondary).accessibilityIdentifier("ultimo-mezzo-stasera") }
            ServePosizione()
        }
    }
}

/** L'ultimo mezzo e gli appuntamenti partono da dove sei: senza il permesso di localizzazione non arrivano. */
private struct ServePosizione: View {
    @EnvironmentObject private var posizione: Posizione

    var body: some View {
        if posizione.negata {
            Text(TestiUltimoMezzo.shared.SERVE_POSIZIONE).font(.footnote).foregroundStyle(Tavolozza.accento)
            Button(tx("Apri le impostazioni")) {
                if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
            }
            .buttonStyle(.borderless)
        }
    }
}

/** "Quando uscire per gli appuntamenti": accendendolo si chiede il permesso del calendario. */
struct SceltaCalendarioVista: View {
    @ObservedObject private var servizi = Servizi.condivisi

    var body: some View {
        let testi = TestiCalendario.shared
        InterruttoreServizio(titolo: testi.TITOLO, testo: testi.SPIEGAZIONE, acceso: servizi.conCalendario && !servizi.calendarioNegato, codice: "calendario") { si in
            Task { await servizi.impostaCalendario(si) }
        }
        if servizi.conCalendario, !servizi.calendarioNegato { RigaAnticipoNotifica(voce: OrariNotifiche.companion.APPUNTAMENTI) }
        if servizi.calendarioNegato {
            Text(testi.NEGATO).font(.footnote).foregroundStyle(Tavolozza.accento)
            Button(tx("Apri le impostazioni")) {
                if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
            }
            .buttonStyle(.borderless)
        } else if servizi.conCalendario, !servizi.ultimoMezzo.attivo {
            // lo stesso avviso c'e' gia' sotto l'ultimo mezzo, se e' acceso
            ServePosizione()
        }
    }
}

/** La mappa dal vivo in Home: accesa, si puo' spegnere. */
struct InterruttoreMappa: View {
    @ObservedObject private var servizi = Servizi.condivisi

    var body: some View {
        InterruttoreServizio(titolo: TestiMezziVicini.shared.INTERRUTTORE, testo: TestiMezziVicini.shared.SPIEGAZIONE, acceso: servizi.mappaDalVivo, codice: "mappa-dal-vivo") {
            servizi.impostaMappaDalVivo($0)
        }
    }
}

/** "Guidami" e "Avvisami" aggiornati anche a schermo spento, con la posizione. */
struct InterruttoreVeglia: View {
    @ObservedObject private var veglia = Veglia.condivisa
    @EnvironmentObject private var posizione: Posizione

    var body: some View {
        let testi = TestiVeglia.shared
        InterruttoreServizio(titolo: testi.TITOLO, testo: testi.SPIEGAZIONE, acceso: veglia.accesa, codice: "veglia") {
            veglia.imposta(accesa: $0)
        }
        if veglia.accesa, posizione.negata {
            Text(testi.SERVE).font(.footnote).foregroundStyle(Tavolozza.accento)
            Button(tx("Apri le impostazioni")) {
                if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
            }
            .buttonStyle(.borderless)
        }
    }
}

struct InterruttoreSemplice: View {
    @ObservedObject private var servizi = Servizi.condivisi

    var body: some View {
        InterruttoreServizio(titolo: TestiSemplice.shared.TITOLO, testo: TestiSemplice.shared.SPIEGAZIONE, acceso: servizi.semplice, codice: "modalita-semplice") {
            servizi.impostaSemplice($0)
        }
    }
}

struct InterruttorePioggia: View {
    @ObservedObject private var servizi = Servizi.condivisi

    var body: some View {
        InterruttoreServizio(titolo: TestiPioggia.shared.TITOLO, testo: TestiPioggia.shared.SPIEGAZIONE, acceso: servizi.conPioggia, codice: "pioggia") {
            servizi.impostaPioggia($0)
        }
    }
}

struct InterruttoreMese: View {
    @ObservedObject private var servizi = Servizi.condivisi

    var body: some View {
        InterruttoreServizio(titolo: TestiDiario.shared.INTERRUTTORE, testo: TestiDiario.shared.SPIEGAZIONE, acceso: servizi.contaMese, codice: "conta-mese") {
            servizi.impostaContaMese($0)
        }
    }
}
