import SwiftUI
import UserNotifications
import Motore

/**
 * Le Impostazioni: le sezioni e la ricerca. Quali voci ci sono, dove stanno e con che parole si
 * trovano lo dice il motore (SezioniImpostazioni.kt), come su Android.
 */
struct ImpostazioniVista: View {
    @EnvironmentObject private var navigazione: Navigazione
    @State private var testo = ""

    private static let segni = ["notifiche": "bell.fill", "viaggio": "figure.walk", "biglietti": "ticket.fill", "aspetto": "circle.lefthalf.filled", "dati": "internaldrive.fill"]

    var body: some View {
        let sezioni = SezioniImpostazioni.shared
        List {
            if testo.trimmingCharacters(in: .whitespaces).isEmpty {
                Section {
                    ForEach(sezioni.tutte(), id: \.codice) { s in
                        NavigationLink(value: Destinazione.sezione(s.codice, "")) {
                            HStack(spacing: 14) {
                                Image(systemName: Self.segni[s.codice] ?? "gearshape").foregroundStyle(Tavolozza.accento).frame(width: 26).accessibilityHidden(true)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(s.titolo).font(.body.weight(.semibold))
                                    Text(s.sotto).font(.footnote).foregroundStyle(.secondary)
                                }
                            }
                            .padding(.vertical, 4)
                        }
                        .accessibilityIdentifier("sezione-" + s.codice)
                    }
                } footer: {
                    Text(TestiImpostazioni.shared.versione(numero: versioneIphone()))
                }
            } else {
                let trovate = sezioni.cerca(testo: testo, iphone: true)
                if trovate.isEmpty { Text(sezioni.nessuna(testo: testo)).foregroundStyle(.secondary) }
                ForEach(trovate, id: \.titolo) { v in
                    Button { apri(v) } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(v.titolo).foregroundStyle(Color.primary)
                                Text(v.dove).font(.footnote).foregroundStyle(Color.secondary)
                            }
                            Spacer()
                            Image(systemName: "chevron.forward").font(.footnote).foregroundStyle(.tertiary).accessibilityHidden(true)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("trovata")
                }
            }
        }
        .listStyle(.insetGrouped)
        .searchable(text: $testo, placement: .navigationBarDrawer(displayMode: .always), prompt: Text(sezioni.CERCA))
        .navigationTitle(TestiImpostazioni.shared.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("impostazioni")
        .onAppear { if let t = Prova.cerca, testo.isEmpty { testo = t } }
    }

    private func apri(_ v: VoceImpostazioni) {
        switch v.apri {
        case "": navigazione.percorso.append(.sezione(v.sezione, v.ancora))
        case "storico": navigazione.percorso.append(.storico)
        case "ztl": navigazione.percorso.append(.ztl)
        case "backup": navigazione.percorso.append(.backup)
        case "novita": navigazione.percorso.append(.novita(0))
        case "primo-avvio":
            SceltaPrimoAvvio.condivisa.ricomincia()
            navigazione.percorso.append(.primoAvvio)
        default: Richieste.condivise.apri = v.apri
        }
    }
}

/** Una sezione; [ancora]: la voce da mostrare subito (dalla ricerca o da "Provala"). */
struct SezioneImpostazioniVista: View {
    let sezione: String
    let ancora: String
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var navigazione: Navigazione
    @AppStorage("aspetto") private var aspetto = "AUTOMATICO"
    @AppStorage("cifre_led") private var cifreLed = true
    @AppStorage("lingua") private var lingua = ""
    /** Di cosa avvisare: gli interruttori vengono dal motore, uguali su Android. */
    @ObservedObject private var scelteAvvisi = ScelteAvvisi.condivise
    /** "Adesso: 64, 70, Metro A": le linee che ti interessano. */
    @State private var lineeConAvvisi: String?
    @EnvironmentObject private var preferiti: Preferiti
    @EnvironmentObject private var salvati: Salvati
    /** Il permesso per le notifiche (nil finche' non si sa): si rilegge tornando dalle Impostazioni. */
    @State private var permessoNotifiche: UNAuthorizationStatus?
    @Environment(\.scenePhase) private var fase
    @EnvironmentObject private var promemorie: Promemorie
    @State private var promemoriaAperto: PromemoriaAperto?
    @State private var provato = false
    @State private var attesaOra: Task<Void, Never>?
    @ObservedObject private var sincronia = Sincronia.condivisa
    @ObservedObject private var servizi = Servizi.condivisi
    @ObservedObject private var mattina = Mattina.condivisa
    @State private var arrivoDisponibile = ArrivoDalVivo.shared.acceso
    /** Quella cercata, in evidenza per un momento. */
    @State private var evidenza = ""

    /** C'e' qualcosa di acceso che arriva con una notifica. */
    private var conNotifiche: Bool {
        scelteAvvisi.scelta.attiva || mattina.scelta.attivo || !promemorie.elenco.isEmpty || servizi.ultimoMezzo.attivo || Settimana.condivisa.scelta.attivo || servizi.conCalendario || servizi.abbonamento != nil || servizi.volo != nil
    }
    private let testi = TestiImpostazioni.shared

    private func leggiPermesso() async {
        permessoNotifiche = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
    }

    private func chiediNotifiche() {
        Task {
            let si = (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false
            await leggiPermesso()
            // senza il permesso i promemoria non si erano potuti programmare, e gli avvisi non si guardavano
            if si {
                await promemorie.programma()
                controllaAvvisi()
            }
        }
    }

    /** Con le scelte nuove si guarda subito: la metro puo' essere ferma adesso. */
    private func controllaAvvisi() {
        guard let orario = archivio.orario else { return }
        Task { await AvvisiLinee.subito(orario: orario, preferiti: preferiti, salvati: salvati, promemorie: promemorie) }
    }

    /** "Solo in certi orari": i giorni e le due fasce. */
    @ViewBuilder
    private var interruttoreOrari: some View {
        let scelta = scelteAvvisi.scelta
        let voce = SceltaAvvisiKt.voceOrariAvvisi(s: scelta)
        Toggle(isOn: Binding(
            get: { voce.accesa },
            set: { scelteAvvisi.imposta(scelteAvvisi.scelta.conVoce(chiave: voce.chiave, accesa: $0)) }
        )) {
            VStack(alignment: .leading, spacing: 2) {
                Text(voce.titolo)
                Text(voce.testo).font(.footnote).foregroundStyle(.secondary)
            }
        }
        .tint(Tavolozza.oro)
        .accessibilityIdentifier("avvisi-orari")
        if scelta.soloOrari {
            let giorni = Set(SceltaAvvisiKt.giorniAvvisi(s: scelta).map { Int(truncating: $0) })
            HStack(spacing: 6) {
                ForEach(Array(PromemoriaKt.inizialiGiorni().enumerated()), id: \.offset) { i, lettera in
                    let scelto = giorni.contains(i + 1)
                    Button {
                        scelteAvvisi.imposta(scelteAvvisi.scelta.conGiorno(giorno: Int32(i + 1), acceso: !scelto))
                    } label: {
                        Text(lettera).font(.subheadline.bold())
                            .foregroundStyle(scelto ? Tavolozza.inchiostro : Color.primary)
                            .frame(maxWidth: .infinity, minHeight: 36)
                            .background(scelto ? Tavolozza.oro : Color(.tertiarySystemFill), in: Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(AvvisiPerTeKt.nomeGiornoSettimana(n: Int32(i + 1)))
                    .accessibilityAddTraits(scelto ? .isSelected : [])
                }
            }
            .id("giorni-avvisi")
            ForEach(Array(scelta.orari.fasce.enumerated()), id: \.offset) { i, f in
                HStack {
                    Text(SceltaAvvisiKt.nomeFasciaAvvisi(indice: Int32(i)))
                    Spacer()
                    oraFascia(f.inizio, SceltaAvvisiKt.nomeFasciaAvvisi(indice: Int32(i))) { scelteAvvisi.imposta(scelteAvvisi.scelta.conFascia(indice: Int32(i), inizio: $0, fine: f.fine)) }
                    Text("–")
                    oraFascia(f.fine, SceltaAvvisiKt.nomeFasciaAvvisi(indice: Int32(i))) { scelteAvvisi.imposta(scelteAvvisi.scelta.conFascia(indice: Int32(i), inizio: f.inizio, fine: $0)) }
                }
            }
        }
    }

    /** Un'ora di una fascia. */
    private func oraFascia(_ minuti: Int32, _ titolo: String, cambia: @escaping (Int32) -> Void) -> some View {
        SceltaOra(titolo: titolo, minuti: Int(minuti)) { cambia(Int32($0)) }
    }

    /** L'ora degli scioperi o degli avvisi per domani: girando la rotella cambia tante volte, si riprogramma alla fine. */
    private func cambiaOra(_ chiave: String, _ minuti: Int) {
        scelteAvvisi.imposta(scelteAvvisi.scelta.conOra(chiave: chiave, minuti: Int32(minuti)))
        attesaOra?.cancel()
        attesaOra = Task {
            try? await Task.sleep(nanoseconds: 1_000_000_000)
            if !Task.isCancelled { controllaAvvisi() }
        }
    }

    private func leggiLineeConAvvisi() {
        lineeConAvvisi = SceltaAvvisiKt.testoLineeConAvvisi(
            s: scelteAvvisi.scelta,
            tue: AvvisiLinee.leMie(orario: archivio.orario, preferiti: preferiti, salvati: salvati, promemorie: promemorie),
            frequenti: scelteAvvisi.frequenti, orario: archivio.orario
        )
    }

    /** Quello del biglietto sta con l'abbonamento. */
    private var quale: String { ancora == "biglietto" ? "abbonamento" : ancora }

    var body: some View {
        ScrollViewReader { vista in
            List {
                switch sezione {
                case SezioniImpostazioni.shared.NOTIFICHE: notifiche
                case SezioniImpostazioni.shared.VIAGGIO: viaggio
                case SezioniImpostazioni.shared.BIGLIETTI:
                    Section { SceltaAbbonamento() } footer: { Text(TestiAbbonamento.shared.SPIEGAZIONE) }.posto("abbonamento", evidenza)
                    Section {
                        RigaApriVista(titolo: TestiConto.shared.TITOLO, sotto: "", codice: "apri-conviene", dove: .conviene)
                        RigaApriVista(titolo: TestiPunti.shared.DOVE_BIGLIETTI, sotto: "", codice: "apri-rivendite", dove: .biglietti)
                    }
                case SezioniImpostazioni.shared.ASPETTO: aspettoELingua
                default: dati
                }
            }
            .listStyle(.insetGrouped)
            .task {
                guard !quale.isEmpty else { return }
                evidenza = quale
                // le voci sopra possono ancora crescere: si va due volte
                try? await Task.sleep(nanoseconds: 350_000_000)
                withAnimation { vista.scrollTo(quale, anchor: .top) }
                try? await Task.sleep(nanoseconds: 900_000_000)
                withAnimation { vista.scrollTo(quale, anchor: .top) }
                try? await Task.sleep(nanoseconds: 1_800_000_000)
                withAnimation { evidenza = "" }
            }
        }
        .navigationTitle(SezioniImpostazioni.shared.titolo(codice: sezione))
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("sezione")
        .task(id: fase) { await leggiPermesso() }
        .task { if let si = try? await ArrivoDalVivo.shared.disponibile() { arrivoDisponibile = si.boolValue } }
        .task(id: archivio.versione) {
            // prove: scarica l'orario pubblicato nella release, come "Aggiorna ora" (una volta, a orario aperto)
            if Prova.aggiorna, archivio.orario != nil, !provato {
                provato = true
                await archivio.controlla(automatico: false)
            }
        }
        .sheet(item: $promemoriaAperto) { PromemoriaVista(aperto: $0) }
    }

    // MARK: - Notifiche

    @ViewBuilder
    private var notifiche: some View {
        Section {
            RigaApriVista(titolo: TestiStorico.shared.TITOLO, sotto: TestiStorico.shared.SPIEGAZIONE, codice: "apri-storico", dove: .storico)
        }
        Section {
            ForEach(SceltaAvvisiKt.vociAvvisi(s: scelteAvvisi.scelta), id: \.chiave) { voce in
                Toggle(isOn: Binding(
                    get: { voce.accesa },
                    set: { accesa in
                        scelteAvvisi.imposta(scelteAvvisi.scelta.conVoce(chiave: voce.chiave, accesa: accesa))
                        // accendendoli si chiede il permesso per le notifiche, come su Android
                        if accesa, permessoNotifiche == .notDetermined { chiediNotifiche() } else { controllaAvvisi() }
                    }
                )) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(voce.titolo)
                        Text(voce.testo).font(.footnote).foregroundStyle(.secondary)
                    }
                }
                .tint(Tavolozza.oro)
                .accessibilityIdentifier("avvisi-" + voce.chiave)
                if voce.accesa, voce.ora >= 0 {
                    RigaCheOra(minuti: Int(voce.ora), codice: "ora-avvisi-" + voce.chiave) { cambiaOra(voce.chiave, $0) }
                }
            }
            interruttoreOrari
            if scelteAvvisi.scelta.attiva {
                if let linee = lineeConAvvisi { Text(linee).font(.footnote).foregroundStyle(.secondary) }
                Text(SceltaAvvisiKt.testoQuandoArrivano(android: false)).font(.footnote).foregroundStyle(.secondary)
            }
            if permessoNotifiche == .notDetermined, conNotifiche {
                Button(tx("Consenti le notifiche")) { chiediNotifiche() }
                    .accessibilityIdentifier("consenti-notifiche")
            } else if permessoNotifiche == .denied, conNotifiche {
                VStack(alignment: .leading, spacing: 6) {
                    Text(tx("Le notifiche di Palina sono spente: niente avvisi. Puoi attivarle nelle Impostazioni dell'iPhone."))
                        .font(.footnote).foregroundStyle(Tavolozza.accento)
                    Button(tx("Apri le impostazioni")) {
                        if let url = URL(string: UIApplication.openNotificationSettingsURLString) { UIApplication.shared.open(url) }
                    }
                    .buttonStyle(.borderless)
                }
            }
        }
        .posto("avvisi", evidenza)
        .onAppear { leggiLineeConAvvisi() }
        .onChange(of: scelteAvvisi.scelta) { leggiLineeConAvvisi() }
        Section { SceltaBuongiornoVista() }.posto("buongiorno", evidenza)
        Section { SceltaSettimanaVista() }.posto("settimana", evidenza)
        Section { SceltaUltimoMezzoVista() }.posto("ultimo-mezzo", evidenza)
        Section { SceltaCalendarioVista() }.posto("calendario", evidenza)
        Section(tx("Promemoria ricorrenti")) {
            let voci = promemorie.voci()
            if voci.isEmpty {
                Text(tx("Nessuno: li aggiungi da «Avvisami» su una linea («Ripeti ogni settimana…») o dal menu di un tragitto salvato."))
                    .font(.footnote).foregroundStyle(.secondary)
            }
            ForEach(voci, id: \.id) { v in
                HStack {
                    Button {
                        if let p = promemorie.elenco.first(where: { $0.id == v.id }) {
                            promemoriaAperto = PromemoriaAperto(promemoria: p, esistente: true)
                        }
                    } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(v.titolo).foregroundStyle(Color.primary)
                            Text(v.sotto).font(.footnote).foregroundStyle(.secondary)
                        }
                    }
                    .buttonStyle(.plain)
                    Spacer()
                    Toggle("", isOn: Binding(
                        get: { v.attivo },
                        set: { acceso in
                            if let p = promemorie.elenco.first(where: { $0.id == v.id }) {
                                promemorie.salva(PromemoriaKt.promemoriaModificato(
                                    p: p, giorni: PromemoriaKt.giorniDelPromemoria(p: p), minuti: p.minuti, quando: p.quando, attivo: acceso
                                ))
                            }
                        }
                    ))
                    .labelsHidden()
                    .tint(Tavolozza.oro)
                }
                .accessibilityIdentifier("promemoria")
            }
        }
        .posto("promemoria", evidenza)
        PannelloMieiTreni().posto("treno", evidenza)
        Section {
            RigaApriVista(titolo: TestiZtl.shared.SERA_PRIMA, sotto: TestiZtl.shared.TITOLO, codice: "apri-ztl", dove: .ztl)
        }
    }

    // MARK: - In viaggio

    @ViewBuilder
    private var viaggio: some View {
        Section { SceltaVoceGuida() }.posto("voce", evidenza)
        Section { SceltaSvegliamiVista() }.posto("svegliami", evidenza)
        // finche' il server che serve per il link non c'e', la funzione non si mostra
        if arrivoDisponibile { Section { SceltaArrivoVivo() }.posto("arrivo", evidenza) }
        Section { InterruttoreSuggerimenti() }.posto("suggerimenti", evidenza)
        Section { InterruttoreVeglia() }.posto("veglia", evidenza)
        Section { InterruttorePioggia() }.posto("pioggia", evidenza)
        Section { InterruttoreMappa() }.posto("mappa", evidenza)
    }

    // MARK: - Aspetto e lingua

    @ViewBuilder
    private var aspettoELingua: some View {
        Section {
            ForEach(testi.aspetti, id: \.chiave) { scelta in
                Button {
                    aspetto = scelta.chiave
                } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(scelta.nome).foregroundStyle(Color.primary)
                            Text(scelta.descrizione).font(.footnote).foregroundStyle(Color.secondary)
                        }
                        Spacer()
                        if aspetto == scelta.chiave {
                            Image(systemName: "checkmark").foregroundStyle(Tavolozza.accento).bold()
                        }
                    }
                }
                .buttonStyle(.plain)
                .contentShape(Rectangle())
                .accessibilityAddTraits(aspetto == scelta.chiave ? .isSelected : [])
            }
            Toggle(isOn: $cifreLed) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(testi.CIFRE)
                    Text(testi.CIFRE_SOTTO).font(.footnote).foregroundStyle(.secondary)
                }
            }
            .tint(Tavolozza.oro)
            HStack {
                Text(tx("Esempio")).foregroundStyle(.secondary)
                Spacer()
                Text("7′").font(Tavolozza.cifre(26, aPunti: cifreLed)).foregroundStyle(Tavolozza.accento)
            }
            .accessibilityHidden(true)
        } header: {
            Text(testi.ASPETTO)
        } footer: {
            Text(testi.grandezzaTesto(sistema: "iOS"))
        }
        .posto("aspetto", evidenza)
        Section {
            RigaApriVista(titolo: TestiPulsantiHome.shared.TITOLO, sotto: TestiPulsantiHome.shared.SPIEGAZIONE, codice: "apri-pulsanti-home", dove: .pulsantiHome)
        }
        .posto("pulsanti-home", evidenza)
        Section { InterruttoreSemplice() }.posto("semplice", evidenza)
        Section {
            VStack(alignment: .leading, spacing: 4) {
                Text(TestiPulsanti.shared.TITOLO)
                Text(TestiPulsanti.shared.spiegazione(iphone: true)).font(.footnote).foregroundStyle(.secondary)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("pulsanti-rapidi")
        }
        .posto("pulsanti", evidenza)
        Section(testi.LINGUA) {
            ForEach(testi.lingue, id: \.chiave) { scelta in
                Button {
                    lingua = scelta.chiave
                } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(scelta.nome).foregroundStyle(Color.primary)
                            if !scelta.descrizione.isEmpty {
                                Text(scelta.descrizione).font(.footnote).foregroundStyle(Color.secondary)
                            }
                        }
                        Spacer()
                        if lingua == scelta.chiave {
                            Image(systemName: "checkmark").foregroundStyle(Tavolozza.accento).bold()
                        }
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(lingua == scelta.chiave ? .isSelected : [])
            }
        }
        .posto("lingua", evidenza)
    }

    // MARK: - Dati e informazioni

    @ViewBuilder
    private var dati: some View {
        // backup e sincronizzazione: lo stato in una riga, il resto nella sua schermata
        Section {
            RigaApriVista(titolo: TestiBackup.shared.TITOLO, sotto: sincronia.stato, codice: "apri-backup", dove: .backup)
        }
        Section { InterruttoreMese() }.posto("mese", evidenza)
        Section(testi.ORARIO) {
            if let orario = archivio.orario {
                Text(testi.statoOrario(orario: orario, creato: archivio.creato, incluso: archivio.incluso)
                    + testi.aggiornamentoIPhone(megabyte: Int32(archivio.megabyte)))
                    .foregroundStyle(.secondary)
            }
            switch archivio.aggiornamento {
            case .inCorso(let fase):
                HStack(spacing: 10) { ProgressView(); Text(fase) }
            case .errore(let messaggio):
                Text(testi.nonRiuscito(messaggio: messaggio)).foregroundStyle(Tavolozza.accento)
            case .completato:
                Text(testi.AGGIORNATO).foregroundStyle(.secondary)
            case .giaAggiornato:
                Text(testi.GIA_AGGIORNATO).foregroundStyle(.secondary)
            case .fermo:
                EmptyView()
            }
            Button(testi.AGGIORNA) {
                Task { await archivio.controlla(automatico: false) }
            }
            .disabled({ if case .inCorso = archivio.aggiornamento { return true } else { return false } }())
        }
        .posto("orario", evidenza)
        Section {
            RigaApriVista(titolo: TestiNovita.shared.TITOLO, sotto: testi.versione(numero: versioneIphone()), codice: "apri-novita", dove: .novita(0))
            Button(TestiPrimoAvvio.shared.RIVEDI) {
                SceltaPrimoAvvio.condivisa.ricomincia()
                navigazione.percorso.append(.primoAvvio)
            }
            .accessibilityIdentifier("apri-primo-avvio")
        }
        ForEach(Array(testi.schede.enumerated()), id: \.offset) { i, scheda in
            Section(scheda.titolo) {
                Text(scheda.testo).font(.subheadline).foregroundStyle(.secondary)
            }
            .posto("scheda-\(i)", evidenza)
        }
    }
}

private extension View {
    /** Dove scorrere, e in evidenza per un momento se la si e' cercata. */
    func posto(_ nome: String, _ evidenza: String) -> some View {
        id(nome).listRowBackground(evidenza == nome ? Tavolozza.oro.opacity(0.22) : nil)
    }
}

/** Una riga che apre un'altra schermata. */
struct RigaApriVista: View {
    let titolo: String
    let sotto: String
    let codice: String
    let dove: Destinazione

    var body: some View {
        NavigationLink(value: dove) {
            VStack(alignment: .leading, spacing: 2) {
                Text(titolo)
                if !sotto.isEmpty { Text(sotto).font(.footnote).foregroundStyle(.secondary) }
            }
        }
        .accessibilityIdentifier(codice)
    }
}

/** "0.38 per iPhone". */
func versioneIphone() -> String {
    tx("{0} per iPhone", Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "?")
}
