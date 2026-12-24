import SwiftUI
import UniformTypeIdentifiers
import Motore

/**
 * "Backup e sincronizzazione": stato, dispositivi, iCloud, promemoria su questo
 * iPhone, esporta e importa, copie di sicurezza. Testi e regole nel motore, come su Android.
 */
struct BackupVista: View {
    @ObservedObject private var sincronia = Sincronia.condivisa
    @EnvironmentObject private var promemorie: Promemorie
    @State private var importando = false
    @State private var messaggio: String?
    @State private var daRipristinare: VoceCopia?
    @State private var fileEsportato: URL?
    private let testi = TestiBackup.shared

    var body: some View {
        List {
            Section {
                Text(testi.SOTTO).font(.footnote).foregroundStyle(.secondary)
                Text(sincronia.stato).bold().accessibilityIdentifier("stato-backup")
                if let messaggio {
                    Text(messaggio).foregroundStyle(Tavolozza.accento).bold().accessibilityIdentifier("messaggio-backup")
                }
            }

            Section {
                ForEach(sincronia.dispositivi, id: \.id) { d in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(d.nome).fontWeight(d.questo ? .bold : .regular)
                            Text(d.sotto).font(.footnote).foregroundStyle(.secondary)
                            if let avviso = d.avviso { Text(avviso).font(.footnote).foregroundStyle(Tavolozza.accento) }
                        }
                        Spacer()
                        if !d.questo {
                            Button(testi.RIMUOVI) { sincronia.rimuoviDispositivo(d.id) }
                                .buttonStyle(.borderless)
                                .foregroundStyle(Tavolozza.accento)
                        }
                    }
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(testi.ICLOUD)
                    Text(statoICloud).font(.footnote).foregroundStyle(.secondary)
                }
                VStack(alignment: .leading, spacing: 6) {
                    Text(testi.GOOGLE)
                    Text(statoGoogle).font(.footnote).foregroundStyle(.secondary)
                    if sincronia.googleCollegato, let errore = sincronia.erroreGoogle {
                        Text(errore).font(.footnote).foregroundStyle(Tavolozza.accento)
                    }
                    if sincronia.googleInQuestaVersione {
                        HStack(spacing: 16) {
                            if !sincronia.googleCollegato || sincronia.erroreGoogle == testi.GOOGLE_PERMESSO {
                                Button(testi.GOOGLE_COLLEGA) { Task { await sincronia.collegaGoogle() } }
                                    .buttonStyle(.borderedProminent)
                                    .tint(Tavolozza.oro)
                                    .foregroundStyle(Tavolozza.inchiostro)
                                    .accessibilityIdentifier("collega-google")
                            }
                            if sincronia.googleCollegato {
                                Button(testi.SINCRONIZZA_ORA) { Task { await sincronia.sincronizzaGoogle() } }
                                    .buttonStyle(.borderless)
                                Button(testi.GOOGLE_SCOLLEGA) { sincronia.scollegaGoogle() }
                                    .buttonStyle(.borderless)
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            } header: {
                Text(testi.DISPOSITIVI)
            } footer: {
                if sincronia.dispositivi.count > 1 { Text(testi.NOTA_RIMUOVI) }
            }

            Section {
                Toggle(isOn: Binding(get: { promemorie.suonanoQui }, set: { promemorie.suonanoQui = $0 })) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(testi.PROMEMORIA_QUI)
                        Text(testi.PROMEMORIA_QUI_SOTTO).font(.footnote).foregroundStyle(.secondary)
                    }
                }
                .tint(Tavolozza.oro)
            }

            Section {
                if let fileEsportato {
                    ShareLink(item: fileEsportato) {
                        Label(testi.ESPORTA, systemImage: "square.and.arrow.up")
                    }
                    .accessibilityIdentifier("esporta")
                }
                Button {
                    importando = true
                } label: {
                    Label(testi.IMPORTA, systemImage: "square.and.arrow.down")
                }
                .accessibilityIdentifier("importa")
            } footer: {
                Text(testi.ESPORTA_SOTTO + " " + testi.IMPORTA_SOTTO)
            }

            Section {
                let copie = sincronia.copie
                if copie.isEmpty { Text(testi.NESSUNA_COPIA).foregroundStyle(.secondary) }
                ForEach(copie, id: \.nome) { c in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(c.titolo)
                            Text(c.sotto).font(.footnote).foregroundStyle(.secondary)
                        }
                        Spacer()
                        Button(testi.RIPRISTINA) { daRipristinare = c }
                            .buttonStyle(.borderless)
                            .foregroundStyle(Tavolozza.accento)
                    }
                }
            } header: {
                Text(testi.COPIE)
            } footer: {
                Text(testi.COPIE_SOTTO)
            }
        }
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        // il file da condividere si prepara qui (ShareLink vuole l'indirizzo pronto) e dopo ogni cambiamento
        .task(id: sincronia.versione) { fileEsportato = sincronia.fileDaEsportare() }
        .fileImporter(isPresented: $importando, allowedContentTypes: [.json, .plainText, .data]) { risultato in
            guard case .success(let url) = risultato else { return }
            let accesso = url.startAccessingSecurityScopedResource()
            defer { if accesso { url.stopAccessingSecurityScopedResource() } }
            let testo = (try? String(contentsOf: url, encoding: .utf8)) ?? ""
            messaggio = sincronia.importa(testo).messaggio
        }
        .alert(
            testi.RIPRISTINA + (daRipristinare.map { " · " + $0.titolo } ?? ""),
            isPresented: Binding(get: { daRipristinare != nil }, set: { if !$0 { daRipristinare = nil } })
        ) {
            Button(testi.ANNULLA, role: .cancel) { daRipristinare = nil }
            Button(testi.RIPRISTINA) {
                if let c = daRipristinare, sincronia.ripristina(c.nome) { messaggio = testi.RIPRISTINATA }
                daRipristinare = nil
            }
        } message: {
            Text(testi.CONFERMA_RIPRISTINO)
        }
    }

    private var statoGoogle: String {
        if !sincronia.googleInQuestaVersione { return testi.GOOGLE_NON_DISPONIBILE }
        return sincronia.googleCollegato ? testi.GOOGLE_COLLEGATO : testi.GOOGLE_SOTTO
    }

    private var statoICloud: String {
        if !sincronia.iCloudInQuestaVersione { return testi.ICLOUD_NON_DISPONIBILE }
        return sincronia.iCloudAttivo ? testi.ICLOUD_ATTIVO : testi.ICLOUD_SPENTO
    }
}
