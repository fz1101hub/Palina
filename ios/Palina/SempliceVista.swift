import SwiftUI
import Motore

// La modalita' semplice: al posto della Home pochi pulsanti grandi. Il percorso piu' facile
// lo sceglie il motore, poi parte il viaggio guidato.

/** Dove si vuole andare: scelto con un pulsante, o con "Voglio andare a...". */
@MainActor
final class SceltaSemplice: ObservableObject {
    static let condivisa = SceltaSemplice()
    /** Dalla scelta del luogo, da aprire appena si torna in Home. */
    @Published var scelta: Luogo?
    @Published var meta: Luogo?
    /** Cresce a ogni "Portami a casa" chiesto da fuori: il percorso si ricalcola da dove si e' adesso, anche se era gia' aperto. */
    @Published var volta = 0
}

private struct Grande: View {
    let testo: String
    let codice: String
    var primo = false
    let azione: () -> Void

    var body: some View {
        Button(action: azione) {
            Text(testo)
                .font(.title2.bold())
                .multilineTextAlignment(.center)
                .foregroundStyle(primo ? Tavolozza.inchiostro : .white)
                .padding(20)
                .frame(maxWidth: .infinity, minHeight: 96)
                .background(primo ? Tavolozza.oro : Tavolozza.porpora, in: RoundedRectangle(cornerRadius: 24))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(codice)
    }
}

struct HomeSempliceVista: View {
    @ObservedObject private var servizi = Servizi.condivisi
    @ObservedObject private var scelta = SceltaSemplice.condivisa
    @EnvironmentObject private var salvati: Salvati
    @EnvironmentObject private var seguito: Seguito
    @EnvironmentObject private var navigazione: Navigazione
    @EnvironmentObject private var posizione: Posizione
    @EnvironmentObject private var archivio: Archivio
    @State private var chiedi = false

    /** Le destinazioni dei tragitti salvati, una volta sola. */
    private var mete: [Luogo] {
        var nomi = Set<String>()
        return Array(salvati.elenco.map(\.arrivo).filter { $0.haCoordinate && nomi.insert($0.nome).inserted }.prefix(4))
    }

    var body: some View {
        let testi = TestiSemplice.shared
        ScrollView {
            VStack(spacing: 14) {
                if let s = seguito.stato {
                    SchedaSeguito(stato: s)
                        .padding(14)
                        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 20))
                }
                if let casa = servizi.ultimoMezzo.casa {
                    Grande(testo: testi.A_CASA, codice: "a-casa", primo: true) { vai(casa) }
                } else {
                    Grande(testo: testi.CASA_DA_DIRE, codice: "a-casa", primo: true) { navigazione.percorso.append(.luogo(campo: "casa", testo: "")) }
                }
                Grande(testo: testi.BUS, codice: "bus-vicino") { Richieste.condivise.apri = "vicina" }
                ForEach(mete, id: \.nome) { l in
                    Grande(testo: testi.verso(nome: l.nome), codice: "meta") { vai(l) }
                }
                Grande(testo: testi.DOVE, codice: "voglio-andare") { navigazione.percorso.append(.luogo(campo: "semplice", testo: "")) }
                Button(testi.ESCI) { chiedi = true }
                    .foregroundStyle(.secondary)
                    .padding(.vertical, 12)
                    .accessibilityIdentifier("palina-completa")
            }
            .padding(16)
        }
        .background(Color(.systemGroupedBackground))
        .testoGrande()
        .navigationTitle("Palina")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                NavigationLink(value: Destinazione.impostazioni) { Image(systemName: "gearshape") }
                    .accessibilityLabel(tx("Impostazioni"))
            }
        }
        .onAppear {
            posizione.avvia()
            apriScelta()
        }
        .onChange(of: scelta.scelta) { apriScelta() }
        // la Home di sempre lo fa da se': qui serve per "ultimo mezzo" e per i tragitti
        .task(id: archivio.versione) { if let orario = archivio.orario { servizi.prepara(orario: orario) } }
        .alert(testi.ESCI, isPresented: $chiedi) {
            Button(tx("Conferma")) { servizi.impostaSemplice(false) }
            Button(tx("Annulla"), role: .cancel) {}
        } message: {
            Text(testi.ESCI_DOMANDA)
        }
    }

    private func vai(_ luogo: Luogo) {
        scelta.meta = luogo
        navigazione.percorso.append(.percorsoSemplice)
    }

    /** Il posto scelto con "Voglio andare a...": si apre quando la scelta si e' chiusa. */
    private func apriScelta() {
        guard let l = scelta.scelta else { return }
        scelta.scelta = nil
        scelta.meta = l
        Task {
            // la schermata della scelta si sta chiudendo: due passaggi insieme si perdono
            try? await Task.sleep(nanoseconds: 500_000_000)
            navigazione.percorso = [.percorsoSemplice]
        }
    }
}

/** Il percorso piu' facile, in pochi passi, e "Comincia". */
struct PercorsoSempliceVista: View {
    @ObservedObject private var scelta = SceltaSemplice.condivisa
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var posizione: Posizione
    @EnvironmentObject private var seguito: Seguito
    @EnvironmentObject private var tragitti: Tragitti
    @EnvironmentObject private var navigazione: Navigazione
    @State private var percorso: PercorsoSemplice?
    @State private var senzaPosizione = false
    @State private var giro = 0

    /** Nelle prove si apre da sola, con la casa. */
    private var meta: Luogo? { scelta.meta ?? (Prova.semplice ? Servizi.condivisi.ultimoMezzo.casa : nil) }

    var body: some View {
        let testi = TestiSemplice.shared
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if posizione.negata {
                    Text(tx("Per le fermate vicine serve la posizione: puoi permetterla nelle Impostazioni.")).font(.title3)
                    Grande(testo: tx("Apri le impostazioni"), codice: "posizione", primo: true) {
                        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                    }
                } else if senzaPosizione {
                    Text(tx("Posizione non disponibile: attiva la localizzazione e riprova.")).font(.title3)
                    Grande(testo: tx("Riprova"), codice: "riprova", primo: true) { giro += 1 }
                } else if let p = percorso {
                    if !p.titolo.isEmpty {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(p.titolo).font(.title.bold()).foregroundStyle(Tavolozza.accento)
                            Text(p.sotto).font(.title3)
                        }
                    }
                    if let m = p.messaggio { Text(m).foregroundStyle(.secondary) }
                    if p.passi.isEmpty {
                        Grande(testo: tx("Riprova"), codice: "riprova", primo: true) { giro += 1 }
                    } else {
                        if p.viaggio.isEmpty {
                            Text(TestiViaggio.shared.TROPPO_PRESTO).foregroundStyle(.secondary)
                        } else {
                            Grande(testo: testi.COMINCIA, codice: "comincia", primo: true) {
                                // finito il viaggio si torna ai pulsanti grandi, non al percorso di prima
                                Task { if await seguito.guida(p.viaggio) { navigazione.percorso = [.viaggio] } }
                            }
                        }
                        VStack(alignment: .leading, spacing: 10) {
                            ForEach(Array(p.passi.enumerated()), id: \.offset) { _, x in RigaPasso(passo: x, aperto: false) }
                        }
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(14)
                        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 20))
                    }
                    Button(testi.ALTRI) {
                        if let meta { tragitti.imposta(da: Luogo.companion.posizione(), a: meta) }
                        navigazione.percorso.append(.tragitti)
                    }
                    .buttonStyle(.bordered)
                    .frame(maxWidth: .infinity)
                } else {
                    Text(testi.CERCO).font(.title3)
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .padding(16)
        }
        .background(Color(.systemGroupedBackground))
        .testoGrande()
        .navigationTitle(meta?.nome ?? testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("percorso-semplice")
        .task(id: "\(archivio.versione)#\(giro)#\(posizione.negata)#\(scelta.volta)#\(meta?.nome ?? "")") { await calcola() }
    }

    private func calcola() async {
        percorso = nil
        senzaPosizione = false
        guard let orario = archivio.orario, let meta, !posizione.negata else { return }
        guard let qui = await posizione.risolvi(Luogo.companion.posizione()) else {
            if !Task.isCancelled { senzaPosizione = true }
            return
        }
        let trovato = try? await SempliceKt.percorsoSemplice(orario: orario, da: qui, a: meta)
        if !Task.isCancelled { percorso = trovato }
    }
}
