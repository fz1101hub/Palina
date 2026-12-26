import SwiftUI
import Motore

/**
 * "Partenze dal capolinea": l'orario programmato di tutte le partenze della linea
 * in un giorno, ora per ora, come la tabella alla palina. Calcolo e testi nel
 * motore (PartenzeCapolinea.kt), uguali su Android e sul web.
 */
struct PartenzeVista: View {
    let lineaId: String
    @State var direzione: Int32
    @EnvironmentObject private var archivio: Archivio
    @State private var domani = false
    @State private var scheda: SchedaPartenze?
    @State private var tentativo = 0
    /** La tabella resta aperta: le partenze passate e la prossima seguono l'ora. */
    @State private var adesso = Date()

    var body: some View {
        List {
            Section {
                Picker(TestiPartenze.shared.PARTENZE, selection: $domani) {
                    Text(TestiPartenze.shared.OGGI).tag(false)
                    Text(TestiPartenze.shared.DOMANI).tag(true)
                }
                .pickerStyle(.segmented)
                .listRowBackground(Color.clear)
            }
            if let s = scheda?.aggiornata(adessoMs: Int64(adesso.timeIntervalSince1970 * 1000)) {
                Section {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(s.giorno).font(.headline)
                        if !s.percorso.isEmpty { Text(s.percorso).font(.subheadline) }
                        if let r = s.riepilogo { Text(r).font(.footnote).foregroundStyle(.secondary) }
                    }
                    if let m = s.messaggio {
                        Text(m).foregroundStyle(Tavolozza.accento)
                        if s.riprova { Button(tx("Riprova")) { tentativo += 1 } }
                    }
                }
                if !s.ore.isEmpty {
                    Section {
                        ForEach(Array(s.ore.enumerated()), id: \.offset) { _, ora in
                            RigaOra(ora: ora)
                        }
                    } footer: {
                        Text(s.nota)
                    }
                }
            } else {
                HStack { ProgressView(); Text(TestiPartenze.shared.CARICO).foregroundStyle(.secondary) }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(scheda?.titolo ?? TestiPartenze.shared.DAL_CAPOLINEA)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let altra = scheda?.altraDirezione {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(TestiPartenze.shared.CAMBIA_DIREZIONE, systemImage: "arrow.left.arrow.right") {
                        direzione = altra.int32Value
                    }
                    .accessibilityIdentifier("partenze-direzione")
                }
            }
        }
        .task(id: "\(direzione)#\(domani)#\(tentativo)#\(archivio.versione)") {
            guard let orario = archivio.orario else { return }
            scheda = nil
            let letta = try? await PartenzeCapolineaKt.partenzeDalCapolinea(
                orario: orario, lineaId: lineaId, direzione: direzione, domani: domani,
                adessoMs: Int64(Date().timeIntervalSince1970 * 1000)
            )
            // cambiata la direzione o il giorno nel frattempo: vale la richiesta nuova
            guard !Task.isCancelled else { return }
            scheda = letta
        }
        .task {
            while !Task.isCancelled {
                await Davanti.aspetta()
                try? await Task.sleep(nanoseconds: 30_000_000_000)
                adesso = Date()
            }
        }
        .accessibilityIdentifier("partenze")
    }
}

/** Un'ora della tabella: l'ora a sinistra, i minuti accanto (passati in grigio, il prossimo in evidenza). */
private struct RigaOra: View {
    let ora: OraPartenze

    var body: some View {
        // l'ora in alto, accanto alla prima riga di minuti (come alla palina)
        HStack(alignment: .top, spacing: 12) {
            Text(ora.ora).font(.title3.bold().monospacedDigit()).frame(width: 36, alignment: .leading)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 34), spacing: 6, alignment: .leading)], alignment: .leading, spacing: 6) {
                ForEach(Array(ora.minuti.enumerated()), id: \.offset) { _, m in
                    Text(m.minuti)
                        .font(.body.monospacedDigit().weight(m.prossima ? .bold : .regular))
                        .foregroundStyle(m.prossima ? Tavolozza.inchiostro : (m.passata ? Color.secondary : Color.primary))
                        .padding(.horizontal, 4)
                        .background(m.prossima ? Tavolozza.oro : Color.clear, in: RoundedRectangle(cornerRadius: 6))
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(ora.perVoce)
    }
}
