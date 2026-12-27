import SwiftUI
import Motore

/**
 * Auto piu' metro: in macchina fino a un parcheggio di scambio, poi coi mezzi. Parte dai
 * posti e dall'ora scelti nei tragitti; per la strada in auto apre le Mappe.
 */
@MainActor
final class SceltaAuto: ObservableObject {
    static let condivisa = SceltaAuto()
    @Published private(set) var da: Luogo?
    @Published private(set) var a: Luogo?
    @Published private(set) var esito: EsitoAuto?
    /** 0 adesso, 1 parti alle, 2 arriva entro (come nei tragitti). */
    private var quando: Int32 = 0
    private var istante: Int64 = 0
    private var ricerca = 0

    /** Dai tragitti: gli stessi posti e la stessa ora. */
    func apri(_ s: StatoTragitti) {
        da = s.da
        a = s.a
        quando = s.quando
        istante = s.istante
        esito = nil
    }

    func cerca(orario: Orario?, posizione: Posizione) async {
        guard let da, let a else { return }
        ricerca += 1
        let mia = ricerca
        esito = nil
        let dal = await posizione.risolvi(da)
        let al = await posizione.risolvi(a)
        guard let dal, let al else {
            if mia == ricerca { esito = EsitoAuto(viaggi: [], soloMezzi: nil, messaggio: tx("Posizione non disponibile: attiva la localizzazione e riprova."), meglioSenza: false, avvisi: []) }
            return
        }
        let trovato = try? await AutoMetroKt.autoPiuMetro(
            da: dal, a: al, istante: quando == 0 ? nil : KotlinLong(longLong: istante), arrivaEntro: quando == 2, orario: orario
        )
        if mia == ricerca { esito = trovato ?? EsitoAuto(viaggi: [], soloMezzi: nil, messaggio: tx("Non riesco a calcolarlo: riprova."), meglioSenza: false, avvisi: []) }
    }

    /** I tragitti dal parcheggio, all'ora in cui ci si arriva. */
    func dalParcheggio(_ v: ViaggioAuto, _ tragitti: Tragitti) {
        guard let a else { return }
        let ora = Int64(Date().timeIntervalSince1970 * 1000)
        tragitti.imposta(da: AutoMetroKt.luogoParcheggio(p: v.parcheggio), a: a, parte: v.partenzaMezzi > ora ? v.partenzaMezzi : nil)
    }

    /** Tornando qui, i tragitti riprendono i posti scelti all'inizio. */
    func rimetti(_ tragitti: Tragitti) {
        guard let da, let a, tragitti.stato?.da != da || tragitti.stato?.a != a else { return }
        tragitti.imposta(da: da, a: a, parte: quando == 1 ? istante : nil, arriva: quando == 2 ? istante : nil)
    }
}

struct AutoMetroVista: View {
    @ObservedObject private var scelta = SceltaAuto.condivisa
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var posizione: Posizione
    @EnvironmentObject private var tragitti: Tragitti
    @EnvironmentObject private var navigazione: Navigazione

    var body: some View {
        let testi = TestiAuto.shared
        List {
            Section {
                Text(testi.SPIEGAZIONE).font(.subheadline).foregroundStyle(.secondary)
                if let da = scelta.da, let a = scelta.a { Text(da.nome + " → " + a.nome).font(.subheadline.bold()) }
            }
            if let esito = scelta.esito {
                if let m = esito.messaggio {
                    Section {
                        Text(m).foregroundStyle(Tavolozza.accento)
                        Button(tx("Riprova")) { Task { await scelta.cerca(orario: archivio.orario, posizione: posizione) } }
                    }
                }
                ForEach(Array(esito.avvisi.enumerated()), id: \.offset) { _, a in
                    Section { Text(a).accessibilityIdentifier("avviso-auto") }.listRowBackground(Tavolozza.oro.opacity(0.18))
                }
                if esito.meglioSenza, let solo = esito.soloMezzi { Section { Text(solo).bold().accessibilityIdentifier("solo-mezzi") } }
                ForEach(Array(esito.viaggi.enumerated()), id: \.offset) { _, v in
                    Section {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(v.titolo).font(.body.bold())
                            Text(v.quando).font(.subheadline.bold()).foregroundStyle(Tavolozza.accento)
                            Text(v.testo).font(.subheadline)
                            if !v.posti.isEmpty { Text(v.posti).font(.footnote).foregroundStyle(.secondary) }
                        }
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(v.perVoce)
                        .accessibilityIdentifier("viaggio-auto")
                        Button { naviga(v) } label: { Label(testi.NAVIGA, systemImage: "car") }
                        Button {
                            scelta.dalParcheggio(v, tragitti)
                            navigazione.percorso.append(.tragitti)
                        } label: { Label(testi.MEZZI, systemImage: "tram") }
                    }
                }
                if !esito.meglioSenza, let solo = esito.soloMezzi { Section { Text(solo).accessibilityIdentifier("solo-mezzi") } }
            } else {
                HStack { ProgressView(); Text(tx("Calcolo i tragitti…")).foregroundStyle(.secondary) }
            }
            Section { Text(testi.NOTA).font(.footnote).foregroundStyle(.secondary) }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("schermo-auto")
        .onAppear { scelta.rimetti(tragitti) }
        .task(id: archivio.versione) {
            if scelta.esito == nil, archivio.orario != nil { await scelta.cerca(orario: archivio.orario, posizione: posizione) }
        }
    }

    /** Le Mappe di Apple fino al parcheggio. */
    private func naviga(_ v: ViaggioAuto) {
        if let url = URL(string: "https://maps.apple.com/?daddr=\(v.lat),\(v.lon)&dirflg=d") { UIApplication.shared.open(url) }
    }
}
