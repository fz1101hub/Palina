import SwiftUI
import UserNotifications
import Motore

/** Aspetto, cifre a punti, orario e da dove vengono i dati: gli stessi testi dell'app Android. */
struct ImpostazioniVista: View {
    @EnvironmentObject private var archivio: Archivio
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

    /** C'e' qualcosa di acceso che arriva con una notifica. */
    private var conNotifiche: Bool {
        scelteAvvisi.scelta.attiva || !promemorie.elenco.isEmpty || servizi.ultimoMezzo.attivo || servizi.conCalendario || servizi.abbonamento != nil || servizi.volo != nil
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

    var body: some View {
        ScrollViewReader { vista in
            elenco.task {
                // prove sul simulatore: i giorni e le ore degli avvisi, in fondo alla schermata
                guard Prova.avvisi || Prova.servizi || Prova.abbonamento || Prova.buongiorno else { return }
                try? await Task.sleep(nanoseconds: 2_000_000_000)
                if Prova.buongiorno {
                    vista.scrollTo("buongiorno", anchor: .top)
                    return
                }
                if Prova.abbonamento {
                    vista.scrollTo("abbonamento", anchor: .top)
                    return
                }
                vista.scrollTo(Prova.servizi ? "ultimo-mezzo" : "giorni-avvisi", anchor: Prova.servizi ? .top : .center)
            }
        }
    }

    private var elenco: some View {
        List {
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

            // backup e sincronizzazione: lo stato in una riga, il resto nella sua schermata
            Section {
                NavigationLink(value: Destinazione.backup) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(TestiBackup.shared.TITOLO)
                        Text(sincronia.stato).font(.footnote).foregroundStyle(.secondary)
                    }
                }
                .accessibilityIdentifier("apri-backup")
            }

            Section { SceltaBuongiornoVista() }.id("buongiorno")
            Section { SceltaSvegliamiVista() }.id("svegliami")

            // notifiche anche ad app chiusa: gli avvisi di servizio e i promemoria ricorrenti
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
                SceltaUltimoMezzoVista()
                SceltaCalendarioVista()
                Text(tx("Promemoria ricorrenti")).font(.subheadline.weight(.semibold))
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
            } header: {
                Text(tx("Notifiche"))
            }
            .onAppear { leggiLineeConAvvisi() }
            .onChange(of: scelteAvvisi.scelta) { leggiLineeConAvvisi() }
            .sheet(item: $promemoriaAperto) { PromemoriaVista(aperto: $0) }
            Section { SceltaAbbonamento().id("abbonamento") } footer: { Text(TestiAbbonamento.shared.SPIEGAZIONE) }
            Section {
                InterruttoreSemplice()
                InterruttoreMappa()
                InterruttoreVeglia()
                InterruttorePioggia()
                InterruttoreMese()
            }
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

            ForEach(testi.schede, id: \.titolo) { scheda in
                Section(scheda.titolo) {
                    Text(scheda.testo).font(.subheadline).foregroundStyle(.secondary)
                }
            }

            Section {
                Text(testi.versione(numero: versione)).font(.footnote).foregroundStyle(.secondary)
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .task(id: fase) { await leggiPermesso() }
        .task(id: archivio.versione) {
            // prove: scarica l'orario pubblicato nella release, come "Aggiorna ora" (una volta, a orario aperto)
            if Prova.aggiorna, archivio.orario != nil, !provato {
                provato = true
                await archivio.controlla(automatico: false)
            }
        }
    }

    private var versione: String {
        let breve = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "?"
        return tx("{0} per iPhone", breve)
    }
}
