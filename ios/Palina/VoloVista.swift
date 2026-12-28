import SwiftUI
import Motore

/** "Ho un volo": quando uscire per Fiumicino o Ciampino. I calcoli e i testi sono nel motore. */
@MainActor
final class SceltaVolo: ObservableObject {
    static let condivisa = SceltaVolo()
    /** Il volo che si sta guardando: quello salvato, o uno nuovo. */
    @Published var volo: Volo = VoloKt.voloNuovo(adessoMs: Int64(Date().timeIntervalSince1970 * 1000))
    @Published private(set) var esito: EsitoVolo?
    /** Per quale volo e' [esito], e da quando: tornando sulla schermata non si ricalcola. */
    private var calcolato: (volo: Volo, quando: Date)?

    func apri() {
        let ora = Int64(Date().timeIntervalSince1970 * 1000)
        if let salvato = Servizi.condivisi.volo, salvato.decollo > ora { volo = salvato } else if volo.decollo < ora { volo = VoloKt.voloNuovo(adessoMs: ora) }
    }

    func parti(_ luogo: Luogo) { cambia(da: luogo) }

    func cambia(aeroporto: String? = nil, decollo: Int64? = nil, margine: Int32? = nil, da: Luogo? = nil) {
        volo = Volo(aeroporto: aeroporto ?? volo.aeroporto, decollo: decollo ?? volo.decollo, margine: margine ?? volo.margine, da: da ?? volo.da)
    }

    func cerca(orario: Orario?, posizione: Posizione) async {
        let v = volo
        if let c = calcolato, c.volo == v, esito != nil, abs(c.quando.timeIntervalSinceNow) < 120 { return }
        esito = nil
        try? await Task.sleep(nanoseconds: 400_000_000)
        if Task.isCancelled { return }
        var qui: Punto?
        if v.da.tipo == .posizione, let p = await posizione.risolvi(v.da) { qui = Punto(lat: p.lat, lon: p.lon) }
        let trovato = try? await VoloKt.modiVolo(v: v, qui: qui, orario: orario)
        guard !Task.isCancelled, volo == v else { return }
        esito = trovato ?? EsitoVolo(modi: [], messaggio: tx("Non riesco a calcolarlo: riprova."))
        // un errore si riprova tornando qui
        calcolato = trovato?.modi.isEmpty == false ? (v, Date()) : nil
    }
}

struct VoloVista: View {
    @ObservedObject private var scelta = SceltaVolo.condivisa
    @ObservedObject private var servizi = Servizi.condivisi
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var posizione: Posizione
    @EnvironmentObject private var tragitti: Tragitti
    @EnvironmentObject private var navigazione: Navigazione

    var body: some View {
        let testi = TestiVolo.shared
        let v = scelta.volo
        List {
            Section {
                NavigationLink(value: Destinazione.luogo(campo: "volo", testo: "")) {
                    LabeledContent(tx("Da§partenza"), value: v.da.nome)
                }
                .accessibilityIdentifier("volo-da")
                Picker(tx("A§arrivo"), selection: Binding(get: { v.aeroporto }, set: { scelta.cambia(aeroporto: $0) })) {
                    ForEach(VoloKt.aeroporti(), id: \.codice) { a in Text(a.nome).tag(a.codice) }
                }
                .pickerStyle(.segmented)
                DatePicker(testi.DECOLLO, selection: Binding(
                    get: { Date(timeIntervalSince1970: Double(v.decollo) / 1000) },
                    set: { scelta.cambia(decollo: Int64($0.timeIntervalSince1970 * 1000)) }
                ), in: Date()..., displayedComponents: [.date, .hourAndMinute])
                .environment(\.locale, Locale(identifier: Lingue.shared.attuale.codice))
                .environment(\.timeZone, Calendar.diRoma.timeZone)
                .accessibilityIdentifier("decollo")
                Picker(testi.MARGINE, selection: Binding(get: { v.margine }, set: { scelta.cambia(margine: $0) })) {
                    ForEach(VoloKt.marginiVolo().map { Int32(truncating: $0) }, id: \.self) { m in Text(VoloKt.testoMargine(minuti: m)).tag(m) }
                }
                RigaAnticipoNotifica(voce: OrariNotifiche.companion.VOLO, titolo: testi.SALVA)
            } header: {
                Text(testi.SPIEGAZIONE).textCase(nil).font(.subheadline)
            } footer: {
                Text(testi.MARGINE_NOTA)
            }
            if let esito = scelta.esito {
                if let m = esito.messaggio { Section { Text(m).foregroundStyle(Tavolozza.accento) } }
                Section { salva(v, conModi: !esito.modi.isEmpty) }
                if !esito.modi.isEmpty {
                    Section {
                        ForEach(esito.modi, id: \.nome) { m in
                            Button {
                                tragitti.imposta(da: v.da, a: v.dove.luogo, arriva: v.entro)
                                navigazione.percorso.append(.tragitti)
                            } label: {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(m.esci).font(.title3.bold()).foregroundStyle(Tavolozza.accento)
                                    Text(m.nome).font(.body.bold()).foregroundStyle(Color.primary)
                                    Text(m.testo).font(.subheadline).foregroundStyle(Color.primary)
                                    if !m.prima.isEmpty { Text(m.prima).font(.footnote).foregroundStyle(.secondary) }
                                }
                            }
                            .accessibilityElement(children: .ignore)
                            .accessibilityAddTraits(.isButton)
                            .accessibilityLabel(m.perVoce)
                            .accessibilityIdentifier("modo-volo")
                        }
                    } footer: {
                        Attribuzione()
                    }
                }
            } else {
                HStack { ProgressView(); Text(tx("Calcolo i tragitti…")).foregroundStyle(.secondary) }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("schermo-volo")
        .onAppear { posizione.avvia() }
        .task(id: "\(CodificaVolo.shared.scrivi(v: v))#\(archivio.versione)") {
            if archivio.orario != nil { await scelta.cerca(orario: archivio.orario, posizione: posizione) }
        }
    }

    @ViewBuilder
    private func salva(_ v: Volo, conModi: Bool) -> some View {
        let testi = TestiVolo.shared
        if servizi.volo == v {
            Label(testi.SALVATO, systemImage: "bell.fill").font(.subheadline)
            Button(testi.TOGLI, role: .destructive) { servizi.salvaVolo(nil) }.accessibilityIdentifier("togli-volo")
        } else {
            if conModi {
                Button { servizi.salvaVolo(v) } label: { Text(testi.SALVA).bold().frame(maxWidth: .infinity, minHeight: 32) }
                    .buttonStyle(.borderedProminent)
                    .tint(Tavolozza.oro)
                    .foregroundStyle(Tavolozza.inchiostro)
                    .accessibilityIdentifier("salva-volo")
            }
            if servizi.volo != nil { Button(testi.TOGLI, role: .destructive) { servizi.salvaVolo(nil) } }
        }
    }
}
