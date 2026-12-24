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
    @ObservedObject private var sincronia = Sincronia.condivisa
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

    private func leggiLineeConAvvisi() {
        lineeConAvvisi = SceltaAvvisiKt.testoLineeConAvvisi(
            s: scelteAvvisi.scelta,
            tue: AvvisiLinee.leMie(orario: archivio.orario, preferiti: preferiti, salvati: salvati, promemorie: promemorie),
            frequenti: scelteAvvisi.frequenti, orario: archivio.orario
        )
    }

    var body: some View {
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
                }
                if scelteAvvisi.scelta.attiva {
                    if let linee = lineeConAvvisi { Text(linee).font(.footnote).foregroundStyle(.secondary) }
                    Text(SceltaAvvisiKt.testoQuandoArrivano(android: false)).font(.footnote).foregroundStyle(.secondary)
                }
                if permessoNotifiche == .notDetermined, scelteAvvisi.scelta.attiva || !promemorie.elenco.isEmpty {
                    Button(tx("Consenti le notifiche")) { chiediNotifiche() }
                        .accessibilityIdentifier("consenti-notifiche")
                } else if permessoNotifiche == .denied, scelteAvvisi.scelta.attiva || !promemorie.elenco.isEmpty {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(tx("Le notifiche di Palina sono spente: niente avvisi. Puoi attivarle nelle Impostazioni dell'iPhone."))
                            .font(.footnote).foregroundStyle(Tavolozza.accento)
                        Button(tx("Apri le impostazioni")) {
                            if let url = URL(string: UIApplication.openNotificationSettingsURLString) { UIApplication.shared.open(url) }
                        }
                        .buttonStyle(.borderless)
                    }
                }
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
