import SwiftUI
import Motore

/** "Roma da vedere": i luoghi piu' visitati con la fermata comoda. Testi e scelte sono nel motore (DaVedere.kt). */
struct DaVedereVista: View {
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var navigazione: Navigazione
    @EnvironmentObject private var tragitti: Tragitti
    @EnvironmentObject private var posizione: Posizione
    @State private var tipo = ""
    @State private var fermate: [String: FermataComoda] = [:]

    private var qui: Punto? {
        guard let lat = posizione.lat, let lon = posizione.lon else { return nil }
        return Punto(lat: lat, lon: lon)
    }

    var body: some View {
        let testi = TestiDaVedere.shared
        List {
            Section {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        scelta("", testi.TUTTI)
                        ForEach(DaVedere.shared.TIPI, id: \.self) { t in scelta(t, testi.tipo(t: t)) }
                    }
                }
                .listRowInsets(EdgeInsets())
                .listRowBackground(Color.clear)
            } footer: {
                Text(testi.SPIEGAZIONE)
            }
            ForEach(DaVedere.shared.elenco(tipo: tipo.isEmpty ? nil : tipo, qui: qui), id: \.id) { l in
                Section { scheda(l) }
            }
            Text(testi.FONTE).font(.footnote).foregroundStyle(.secondary)
        }
        .listStyle(.insetGrouped)
        .listSectionSpacing(.compact)
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("da-vedere")
        .task(id: archivio.versione) {
            guard let orario = archivio.orario else { return }
            // legge il database: fuori dall'interfaccia
            fermate = await Task.detached(priority: .userInitiated) {
                var trovate: [String: FermataComoda] = [:]
                for l in DaVedere.shared.luoghi() { trovate[l.id] = DaVedere.shared.fermataComoda(orario: orario, l: l) }
                return trovate
            }.value
        }
    }

    private func scelta(_ codice: String, _ nome: String) -> some View {
        Button { tipo = codice } label: {
            Text(nome)
                .font(.subheadline)
                .foregroundStyle(tipo == codice ? Tavolozza.inchiostro : Color.primary)
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(tipo == codice ? Tavolozza.oro : Color(.secondarySystemGroupedBackground), in: Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(tipo == codice ? .isSelected : [])
        .accessibilityIdentifier("tipo-" + codice)
    }

    @ViewBuilder
    private func scheda(_ l: LuogoDaVedere) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(l.nome).font(.headline)
            Text(l.testo).font(.subheadline)
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("luogo-" + l.id)
        HStack {
            if let f = fermate[l.id] {
                Button { navigazione.percorso.append(.fermata(f.fermataId)) } label: {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(f.testo).font(.subheadline.weight(.semibold)).foregroundStyle(Tavolozza.accento)
                        Text(f.aPiedi).font(.footnote).foregroundStyle(.secondary)
                    }
                }
                .buttonStyle(.borderless)
            }
            Spacer()
            Button(TestiDaVedere.shared.PORTAMI) {
                tragitti.imposta(da: Luogo.companion.posizione(), a: l.luogo())
                navigazione.percorso.append(.tragitti)
            }
            .buttonStyle(.borderless)
            .bold()
            .foregroundStyle(Tavolozza.accento)
            .accessibilityIdentifier("portami-" + l.id)
        }
    }
}

/** Tra i risultati di un tragitto: quanto dura lo stesso viaggio partendo prima o dopo. Toccando un'ora si cerca a quell'ora. */
struct PannelloQuandoPartire: View {
    @EnvironmentObject private var tragitti: Tragitti
    @State private var aperto = Prova.quando
    @State private var esito: EsitoQuandoPartire?

    var body: some View {
        let testi = TestiQuandoPartire.shared
        Section {
            if !aperto {
                Button(testi.APRI) { aperto = true }.foregroundStyle(Tavolozza.accento).accessibilityIdentifier("prima-o-dopo")
            } else {
                VStack(alignment: .leading) {
                    if let e = esito {
                        Text(e.errore ?? e.risposta)
                            .font(.body.weight(e.errore == nil ? .semibold : .regular))
                            .foregroundStyle(e.errore == nil ? Tavolozza.accento : .secondary)
                            .accessibilityIdentifier("quando-risposta")
                    } else {
                        HStack(spacing: 12) { ProgressView(); Text(testi.CALCOLO).foregroundStyle(.secondary) }
                    }
                }
                // cercando a un'altra ora la risposta si rifa'
                .task(id: tragitti.chiaveQuando) {
                    esito = nil
                    let nuovo = await tragitti.quandoPartire()
                    if !Task.isCancelled { esito = nuovo }
                }
                if let e = esito, e.errore == nil {
                    ForEach(Array(e.partenze.enumerated()), id: \.offset) { _, p in
                        Button { tragitti.parti(Date(timeIntervalSince1970: Double(p.parte) / 1000)) } label: { riga(p) }
                            .buttonStyle(.plain)
                            .accessibilityElement(children: .ignore)
                            .accessibilityAddTraits(.isButton)
                            .accessibilityLabel(p.perVoce)
                    }
                    Text(testi.FONTE).font(.footnote).foregroundStyle(.secondary)
                }
                Button(tx("Chiudi")) { aperto = false }.foregroundStyle(Tavolozza.accento)
            }
        } header: {
            if aperto { Text(testi.TITOLO) }
        }
    }

    private func riga(_ p: PartenzaPossibile) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 10) {
                Text(p.ora).bold().monospacedDigit().foregroundStyle(p.migliore ? Tavolozza.accento : Color.primary)
                ProgressView(value: min(max(p.quanto, 0), 1)).tint(p.migliore ? Tavolozza.oro : Tavolozza.porpora)
                Text(p.durata).fontWeight(p.migliore || p.scelta ? .bold : .regular)
            }
            Text(p.nota).font(.footnote).foregroundStyle(.secondary)
        }
        .contentShape(Rectangle())
    }
}

/** "Ti conviene l'abbonamento?": quanti viaggi alla settimana, e quanto si spende al mese. */
struct ConvieneVista: View {
    @ObservedObject private var servizi = Servizi.condivisi
    /** Nil finche' non lo si tocca: vale il numero proposto. */
    @State private var viaggi: Int?

    var body: some View {
        let testi = TestiConto.shared
        let proposta = ContoAbbonamentoKt.viaggiProposti(d: servizi.diario, adessoMs: Int64(Date().timeIntervalSince1970 * 1000))
        let quanti = viaggi ?? Int(truncating: proposta.first ?? 10)
        let conto = ContoAbbonamentoKt.contoAbbonamento(viaggi: Int32(quanti))
        List {
            Section {
                Stepper(value: Binding(get: { quanti }, set: { viaggi = $0 }), in: 0...Int(ContoAbbonamentoKt.VIAGGI_MASSIMI)) {
                    HStack {
                        Text(testi.QUANTI)
                        Spacer()
                        Text("\(quanti)").font(.title2.bold()).monospacedDigit().foregroundStyle(Tavolozza.accento)
                    }
                }
                .accessibilityIdentifier("viaggi")
            } footer: {
                Text(testi.QUANTI_NOTA + (viaggi == nil ? " " + testi.proposta(daDiario: proposta.second?.boolValue ?? false) : ""))
            }
            Section {
                VStack(alignment: .leading, spacing: 6) {
                    Text(conto.risposta).font(.title2.bold()).foregroundStyle(Tavolozza.accento).accessibilityIdentifier("risposta-conto")
                    Text(conto.spiegazione)
                }
            }
            Section(testi.AL_MESE) {
                ForEach(conto.righe, id: \.codice) { r in
                    VStack(alignment: .leading, spacing: 5) {
                        HStack {
                            Text(r.titolo).fontWeight(r.migliore ? .bold : .regular)
                            Spacer()
                            Text(r.prezzo).bold().foregroundStyle(r.migliore ? Tavolozza.accento : Color.primary)
                        }
                        ProgressView(value: min(max(r.parte, 0), 1)).tint(r.migliore ? Tavolozza.oro : Tavolozza.porpora)
                        Text(r.nota).font(.footnote).foregroundStyle(.secondary)
                    }
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(r.perVoce)
                }
            }
            Section {
                Text(testi.GIOVANI)
                if let sito = URL(string: PrezziAtac.shared.SITO) { Link(testi.SITO, destination: sito).foregroundStyle(Tavolozza.accento) }
            } footer: {
                Text(testi.FONTE)
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("schermo-conviene")
    }
}
