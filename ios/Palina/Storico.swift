import SwiftUI
import UserNotifications
import Motore

/**
 * "Avvisi ricevuti": le notifiche delle ultime due settimane, solo su questo iPhone. Quasi tutte
 * si programmano prima: si segnano con la loro ora e compaiono nell'elenco quando arriva. Quelle
 * tolte prima di arrivare si tolgono anche da qui, confrontando con quelle in attesa.
 */
@MainActor
final class Storico: ObservableObject {
    static let condiviso = Storico()

    @Published private(set) var elenco: [AvvisoRicevuto]
    private let motore = StoricoAvvisi.shared
    private static let chiave = "storico_avvisi"
    private var adesso: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    private init() {
        elenco = StoricoAvvisi.shared.leggi(testo: UserDefaults.standard.string(forKey: Self.chiave))
        if Prova.storico {
            let ora = adesso
            elenco = [
                AvvisoRicevuto(id: "prova1", quando: ora - 20 * 60_000, titolo: "Metro A: servizio interrotto", testo: "Tra Termini e Battistini, per un guasto. Bus sostitutivi in arrivo.", apri: "stato"),
                AvvisoRicevuto(id: "prova2", quando: ora - 26 * 3_600_000, titolo: "Domani sciopero", testo: "Fasce garantite: fino alle 8:30 e dalle 17 alle 20.", apri: "home"),
            ]
        }
    }

    private func scrivi(_ nuovo: [AvvisoRicevuto]) {
        elenco = nuovo
        guard !Prova.storico else { return }
        UserDefaults.standard.set(motore.scrivi(elenco: nuovo), forKey: Self.chiave)
    }

    /** Le notifiche date a iOS: quando arrivano lo dice il loro trigger. [aggiorna]: completano quella di prima. */
    func segna(_ richieste: [UNNotificationRequest], aggiorna: Bool = false) {
        guard !richieste.isEmpty else { return }
        let ora = adesso
        var nuovo = elenco
        for r in richieste {
            let tra = (r.trigger as? UNTimeIntervalNotificationTrigger)?.timeInterval ?? 0
            let a = AvvisoRicevuto(
                id: r.identifier, quando: ora + Int64(tra * 1000), titolo: r.content.title, testo: r.content.body,
                apri: r.content.userInfo["apri"] as? String ?? ""
            )
            nuovo = aggiorna ? motore.aggiornata(elenco: nuovo, a: a, adessoMs: ora) : motore.con(elenco: nuovo, a: a, adessoMs: ora)
        }
        scrivi(nuovo)
    }

    /** Quelle programmate che iOS non ha piu' in attesa (tolte, o senza il permesso) non arriveranno. */
    func riallinea() async {
        let ora = adesso
        guard elenco.contains(where: { $0.quando > ora }) else { return }
        let inAttesa = Set(await UNUserNotificationCenter.current().pendingNotificationRequests().map(\.identifier))
        // un minuto di margine: quella che scatta proprio adesso non e' piu' in attesa ma e' arrivata
        let via = elenco.filter { $0.quando > ora + 60_000 && !inAttesa.contains($0.id) }.map(\.id)
        if !via.isEmpty { scrivi(motore.senzaProgrammate(elenco: elenco, ids: via, adessoMs: ora + 60_000)) }
    }

    /** Tolte prima che arrivassero: non sono mai arrivate. */
    fileprivate func tolte(_ ids: [String]) {
        guard !ids.isEmpty, elenco.contains(where: { ids.contains($0.id) }) else { return }
        scrivi(motore.senzaProgrammate(elenco: elenco, ids: ids, adessoMs: adesso))
    }

    func svuota() {
        // quelle ancora da arrivare restano: si vedranno quando arrivano
        let ora = adesso
        scrivi(elenco.filter { $0.quando > ora })
    }
}

extension UNUserNotificationCenter {
    /** C'e' il permesso per le notifiche: senza non arrivano, e nello storico non vanno. */
    func consentite() async -> Bool {
        let permesso = await notificationSettings().authorizationStatus
        return permesso == .authorized || permesso == .provisional || permesso == .ephemeral
    }

    /** Come `add`, e la notifica si ritrova in "Avvisi ricevuti". Non per quelle di un viaggio in corso. */
    @MainActor
    @discardableResult
    func metti(_ r: UNNotificationRequest, aggiorna: Bool = false) async -> Bool {
        guard (try? await add(r)) != nil else { return false }
        if await consentite() { Storico.condiviso.segna([r], aggiorna: aggiorna) }
        return true
    }

    /** Toglie quelle ancora in attesa, anche dallo storico. */
    @MainActor
    func togliInAttesa(_ ids: [String]) {
        removePendingNotificationRequests(withIdentifiers: ids)
        Storico.condiviso.tolte(ids)
    }
}

struct StoricoVista: View {
    @ObservedObject private var storico = Storico.condiviso
    @State private var chiedi = false

    var body: some View {
        let testi = TestiStorico.shared
        let giorni = StoricoAvvisiKt.vistaStorico(elenco: storico.elenco, adessoMs: Int64(Date().timeIntervalSince1970 * 1000))
        List {
            if giorni.isEmpty { Text(testi.NESSUNO).foregroundStyle(.secondary) }
            ForEach(Array(giorni.enumerated()), id: \.offset) { _, g in
                Section(g.titolo) {
                    ForEach(Array(g.voci.enumerated()), id: \.offset) { _, v in
                        Button { if !v.apri.isEmpty { Richieste.condivise.apri = v.apri } } label: {
                            HStack(alignment: .top, spacing: 12) {
                                Text(v.ora).font(.subheadline.bold()).monospacedDigit().foregroundStyle(Tavolozza.accento)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(v.titolo).font(.subheadline.bold()).foregroundStyle(Color.primary)
                                    Text(v.testo).font(.subheadline).foregroundStyle(Color.primary)
                                }
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityElement(children: .ignore)
                        .accessibilityAddTraits(.isButton)
                        .accessibilityLabel(v.perVoce)
                        .accessibilityIdentifier("avviso-ricevuto")
                    }
                }
            }
            if !giorni.isEmpty {
                Section { Button(testi.SVUOTA, role: .destructive) { chiedi = true } } footer: { Text(testi.SPIEGAZIONE) }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("schermo-storico")
        .task { await storico.riallinea() }
        .confirmationDialog(testi.SVUOTA_DOMANDA, isPresented: $chiedi, titleVisibility: .visible) {
            Button(testi.SVUOTA, role: .destructive) { storico.svuota() }
        }
    }
}
