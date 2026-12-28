import SwiftUI
import UserNotifications
import Motore

// Il primo avvio in tre passi (casa e lavoro, notifiche, posizione) e "Cosa c'e' di nuovo" dopo un
// aggiornamento. Testi e regole sono nel motore (Novita.kt), uguali su Android.

/** Cosa mostrare aprendo Palina: i tre passi, le novita' o niente. */
enum AllApertura {
    private static let chiave = "novita_viste"

    static var codice: Int32 { Int32(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "") ?? 0 }

    /** La build delle ultime novita' viste (0: mai). */
    static var viste: Int32 { Int32(UserDefaults.standard.integer(forKey: chiave)) }

    static func segnaViste() {
        UserDefaults.standard.set(Int(codice), forKey: chiave)
        UserDefaults.standard.removeObject(forKey: inCorso)
    }

    /** I tre passi cominciati e non finiti: chiudendo Palina a meta' tornano la volta dopo, invece delle novita'. */
    private static let inCorso = "primo_avvio_in_corso"

    /**
     * Palina e' gia' stata aperta con una versione di prima: ha lasciato qualcosa di suo. Si guarda
     * prima che l'app cominci a scrivere (iOS non dice se e' stata installata o aggiornata).
     */
    static let conDati: Bool = !UserDefaults.standard.bool(forKey: inCorso) && ["posizione_widget", "preferiti", "tragitti_salvati", "dati_widget", "orario_controllato", "orario_scaricato", "luoghi_recenti", "avvisi_scelte"]
        .contains { UserDefaults.standard.object(forKey: $0) != nil }

    /** Il primo avvio non e' ancora finito: la posizione si chiede solo al suo passo. */
    static var primaVolta: Bool = {
        let si = !inProva && cosa() == .primoAvvio
        if si { UserDefaults.standard.set(true, forKey: inCorso) }
        return si
    }()

    /** Nelle prove sul simulatore si apre subito la schermata da guardare. */
    static var inProva: Bool { Prova.attive || Prova.posizione != nil }

    static func cosa() -> AllAvvio { NovitaKt.allAvvio(vistaFino: viste, attuale: codice, nuova: true, conDati: conDati) }
}

/** Le scelte dei tre passi: restano mentre si cerca un indirizzo e si torna. */
@MainActor
final class SceltaPrimoAvvio: ObservableObject {
    static let condivisa = SceltaPrimoAvvio()
    @Published var passo: Int32 = Prova.passo ?? 1
    @Published var casa: Luogo? = Prova.passo == nil ? nil : Luogo(nome: "Via Candia 10", dettaglio: "Roma", lat: 41.9075, lon: 12.4470, tipo: .indirizzo)
    @Published var lavoro: Luogo?

    func ricomincia() {
        passo = 1
        casa = Servizi.condivisi.ultimoMezzo.casa
        lavoro = nil
    }

    /** Alla fine: i tragitti tra casa e lavoro pronti in Home, e la casa per "Portami a casa". */
    func salva(_ salvati: Salvati) {
        if let casa { Servizi.condivisi.impostaUltimoMezzo(Servizi.condivisi.ultimoMezzo.conCasa(luogo: casa)) }
        for t in NovitaKt.tragittiIniziali(casa: casa, lavoro: lavoro) { salvati.salva(da: t.da, a: t.a, nome: t.nome) }
    }
}

struct PrimoAvvioVista: View {
    @ObservedObject private var s = SceltaPrimoAvvio.condivisa
    @EnvironmentObject private var salvati: Salvati
    @EnvironmentObject private var navigazione: Navigazione

    var body: some View {
        let testi = TestiPrimoAvvio.shared
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                if s.passo > 1 {
                    Button { s.passo -= 1 } label: { Image(systemName: "chevron.backward") }.accessibilityLabel(tx("Indietro"))
                }
                Text(testi.passo(n: s.passo)).foregroundStyle(.secondary)
                Spacer()
                Button(testi.SALTA_TUTTO) { fine() }.foregroundStyle(.secondary).accessibilityIdentifier("salta-tutto")
            }
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    if s.passo == 1 {
                        Text(testi.TITOLO).font(.largeTitle.bold()).accessibilityAddTraits(.isHeader)
                        Text(testi.SOTTO).foregroundStyle(.secondary)
                        titolo(testi.POSTI, testi.POSTI_NOTA)
                        posto(testi.CASA, s.casa, "house.fill", "inizio-casa")
                        posto(testi.LAVORO, s.lavoro, "briefcase.fill", "inizio-lavoro")
                    } else if s.passo == 2 {
                        titolo(testi.NOTIFICHE, testi.NOTIFICHE_NOTA)
                        PassoNotifiche(conCasa: s.casa != nil)
                    } else {
                        titolo(testi.POSIZIONE, testi.POSIZIONE_NOTA)
                        PassoPosizione()
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            Button { if s.passo < 3 { s.passo += 1 } else { fine() } } label: {
                Text(s.passo < 3 ? testi.AVANTI : testi.FINE).bold().frame(maxWidth: .infinity, minHeight: 36)
            }
            .buttonStyle(.borderedProminent)
            .tint(Tavolozza.oro)
            .foregroundStyle(Tavolozza.inchiostro)
            .accessibilityIdentifier("avanti")
        }
        .padding(20)
        .background(Color(.systemGroupedBackground))
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden(true)
        .accessibilityIdentifier("primo-avvio")
    }

    private func titolo(_ t: String, _ nota: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(t).font(.title2.bold()).accessibilityAddTraits(.isHeader)
            Text(nota).foregroundStyle(.secondary)
        }
        .padding(.top, 4)
    }

    private func posto(_ etichetta: String, _ luogo: Luogo?, _ icona: String, _ campo: String) -> some View {
        NavigationLink(value: Destinazione.luogo(campo: campo, testo: "")) {
            HStack(spacing: 14) {
                Image(systemName: icona).foregroundStyle(Tavolozza.accento).frame(width: 26)
                VStack(alignment: .leading, spacing: 1) {
                    Text(etichetta).font(.caption).foregroundStyle(.secondary)
                    Text(luogo?.nome ?? TestiPrimoAvvio.shared.SCEGLI).font(luogo == nil ? .body : .body.bold()).foregroundStyle(luogo == nil ? .secondary : .primary).lineLimit(1)
                }
                Spacer()
                Image(systemName: "chevron.forward").font(.footnote).foregroundStyle(.tertiary)
            }
            .padding(14)
            .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(campo)
    }

    private func fine() {
        s.salva(salvati)
        AllApertura.segnaViste()
        navigazione.percorso = []
    }
}

private struct PassoNotifiche: View {
    let conCasa: Bool
    @ObservedObject private var avvisi = ScelteAvvisi.condivise
    @ObservedObject private var mattina = Mattina.condivisa
    @ObservedObject private var servizi = Servizi.condivisi
    @EnvironmentObject private var archivio: Archivio
    @Environment(\.scenePhase) private var fase
    @State private var permesso: UNAuthorizationStatus?

    var body: some View {
        let testi = TestiPrimoAvvio.shared
        VStack(alignment: .leading, spacing: 14) {
            ForEach(NovitaKt.notificheIniziali(conCasa: conCasa), id: \.codice) { v in
                InterruttoreServizio(titolo: v.titolo, testo: v.testo, acceso: acceso(v.codice), codice: "inizio-" + v.codice) { imposta(v.codice, $0) }
            }
        }
        .padding(14)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14))
        // la risposta alla domanda di iOS (anche a quella del buongiorno) si rilegge quando si chiude
        .task(id: fase) { await leggi() }
        if permesso == .authorized || permesso == .provisional {
            Text(testi.NOTIFICHE_FATTE).foregroundStyle(.secondary)
        } else {
            Button(testi.CONSENTI) {
                Task {
                    if permesso == .denied, let url = URL(string: UIApplication.openNotificationSettingsURLString) {
                        await UIApplication.shared.open(url)
                    } else {
                        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
                    }
                    await leggi()
                }
            }
            .bold()
            .accessibilityIdentifier("consenti-notifiche")
        }
    }

    private func leggi() async { permesso = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus }

    private func acceso(_ codice: String) -> Bool {
        switch codice {
        case "avvisi": return avvisi.scelta.tue || avvisi.scelta.frequenti || avvisi.scelta.scioperi
        case "buongiorno": return mattina.scelta.attivo
        default: return servizi.ultimoMezzo.attivo
        }
    }

    private func imposta(_ codice: String, _ si: Bool) {
        switch codice {
        case "avvisi": avvisi.imposta(["tue", "frequenti", "scioperi", "domani"].reduce(avvisi.scelta) { $0.conVoce(chiave: $1, accesa: si) })
        case "buongiorno": mattina.imposta(attivo: si, orario: archivio.orario)
        default:
            var u = servizi.ultimoMezzo.conAttivo(si: si)
            // la casa si salva alla fine: qui serve gia'
            if let casa = SceltaPrimoAvvio.condivisa.casa { u = u.conCasa(luogo: casa) }
            servizi.impostaUltimoMezzo(u)
        }
    }
}

private struct PassoPosizione: View {
    @EnvironmentObject private var posizione: Posizione

    var body: some View {
        let testi = TestiPrimoAvvio.shared
        if posizione.negata {
            Button(tx("Apri le impostazioni")) {
                if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
            }
        } else if posizione.permessa {
            Text(testi.POSIZIONE_FATTA).bold().padding(12).background(Tavolozza.oro.opacity(0.18), in: RoundedRectangle(cornerRadius: 14))
        } else {
            Button(testi.USA_POSIZIONE) { posizione.avvia(chiesta: true) }
                .buttonStyle(.borderedProminent)
                .tint(Tavolozza.porpora)
                .accessibilityIdentifier("usa-posizione")
        }
    }
}

/** "Cosa c'e' di nuovo", con "Provala". */
struct NovitaVista: View {
    /** La build delle ultime novita' viste; 0: tutte. */
    let vista: Int32
    @EnvironmentObject private var navigazione: Navigazione

    var body: some View {
        let testi = TestiNovita.shared
        let dopo = NovitaKt.novitaDopo(vista: vista)
        let elenco = dopo.isEmpty ? NovitaKt.novita() : dopo
        let prima = NovitaKt.novitaPrecedenti(elenco: elenco)
        List {
            Section { ForEach(NovitaKt.novitaRecenti(elenco: elenco), id: \.titolo) { riga($0) } }
            if !prima.isEmpty {
                Section(testi.PRIMA) { ForEach(prima, id: \.titolo) { riga($0) } }
            }
            Section {} footer: { Text(testi.DOVE) }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("novita")
        .safeAreaInset(edge: .bottom) {
            Button {
                if navigazione.percorso.last == .novita(vista) { navigazione.percorso.removeLast() }
            } label: {
                Text(testi.AVANTI).bold().frame(maxWidth: .infinity, minHeight: 36)
            }
            .buttonStyle(.borderedProminent)
            .tint(Tavolozza.oro)
            .foregroundStyle(Tavolozza.inchiostro)
            .padding(.horizontal, 20)
            .padding(.vertical, 10)
            .background(.bar)
            .accessibilityIdentifier("ho-capito")
        }
        // viste appena si aprono: non tornano da sole
        .onAppear { AllApertura.segnaViste() }
    }

    private func riga(_ n: Novita) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Text(n.segno).font(.title2).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 3) {
                Text(n.titolo).bold()
                Text(n.testo).font(.subheadline).foregroundStyle(.secondary)
                if !n.prova.isEmpty {
                    Button(TestiNovita.shared.PROVA) { Richieste.condivise.apri = n.prova }
                        .buttonStyle(.borderless)
                        .bold()
                        .padding(.top, 2)
                        .accessibilityLabel(TestiNovita.shared.PROVA + ": " + n.titolo)
                        .accessibilityIdentifier("provala")
                }
            }
        }
        .padding(.vertical, 2)
    }
}
