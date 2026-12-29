import SwiftUI
import Motore

// Il viaggio guidato: "Guidami" nel dettaglio di un tragitto e la schermata con tutti i passi,
// quello di adesso in evidenza. Cosa dire e quando lo decide il motore (ponte/Viaggio.kt),
// uguale su Android; qui si disegna soltanto.

/** "Guidami", in cima ai passi di un tragitto. */
struct PulsanteGuidami: View {
    let indice: Int
    @EnvironmentObject private var tragitti: Tragitti
    @EnvironmentObject private var seguito: Seguito
    @EnvironmentObject private var navigazione: Navigazione
    /** Nil finche' non si sa: prima di tre ore dalla partenza non si comincia. */
    @State private var possibile: Bool?

    var body: some View {
        let testi = TestiViaggio.shared
        VStack(alignment: .leading, spacing: 4) {
            Button { Task { await comincia() } } label: {
                Text(testi.PARTI).bold().frame(maxWidth: .infinity, minHeight: 32)
            }
            .buttonStyle(.borderedProminent)
            .tint(Tavolozza.oro)
            .foregroundStyle(Tavolozza.inchiostro)
            .disabled(possibile != true)
            .accessibilityIdentifier("guidami")
            Text(possibile == false ? testi.TROPPO_PRESTO : testi.PARTI_NOTA).font(.footnote).foregroundStyle(.secondary)
        }
        .padding(.vertical, 4)
        .task {
            while !Task.isCancelled {
                await Davanti.aspetta()
                possibile = tragitti.motore?.viaggio(indice: Int32(indice)) != nil
                if Prova.guida, possibile == true, seguito.stato?.viaggio == nil {
                    await comincia()
                    return
                }
                try? await Task.sleep(nanoseconds: 20_000_000_000)
            }
        }
    }

    private func comincia() async {
        guard let json = tragitti.motore?.viaggio(indice: Int32(indice)) else {
            possibile = false
            return
        }
        if await seguito.guida(json) { navigazione.percorso.append(.viaggio) }
    }
}

struct ViaggioVista: View {
    @EnvironmentObject private var seguito: Seguito
    @EnvironmentObject private var posizione: Posizione
    @EnvironmentObject private var navigazione: Navigazione
    @ObservedObject private var servizi = Servizi.condivisi
    @ObservedObject private var veglia = Veglia.condivisa
    @ObservedObject private var arrivo = ArrivoVivo.condiviso
    @State private var visto = false

    var body: some View {
        let scheda = seguito.stato?.viaggio
        ScrollViewReader { vista in elenco(scheda).task(id: scheda == nil) {
            // prove sul simulatore: la voce e l'arrivo dal vivo, in fondo
            guard Prova.infondo, scheda != nil else { return }
            try? await Task.sleep(nanoseconds: 3_000_000_000)
            vista.scrollTo("voce-guida", anchor: .bottom)
        } }
        .navigationTitle(scheda?.titolo ?? TestiViaggio.shared.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .principal) {
                VStack(spacing: 0) {
                    Text(scheda?.titolo ?? TestiViaggio.shared.TITOLO).font(.headline).lineLimit(1)
                    if let arrivi = scheda?.arrivi { Text(arrivi).font(.caption).foregroundStyle(.secondary) }
                }
                .accessibilityElement(children: .combine)
            }
        }
        .testoGrande(servizi.semplice)
        .accessibilityIdentifier("viaggio")
        .onAppear { posizione.avvia() }
        // dove si e', solo con la schermata aperta: "Sei ancora a Termini?"
        .task(id: "\(posizione.lat ?? 0),\(posizione.lon ?? 0)") {
            guard let lat = posizione.lat, let lon = posizione.lon, let quando = posizione.rilevata, abs(quando.timeIntervalSinceNow) < 60 else { return }
            seguito.doveSono(lat: lat, lon: lon, precisione: posizione.precisione)
        }
        // finito o fermato: la schermata non serve piu'. Alla riapertura dell'app il viaggio torna dopo un momento.
        .task(id: scheda == nil) {
            if scheda != nil {
                visto = true
                return
            }
            try? await Task.sleep(nanoseconds: visto ? 300_000_000 : 12_000_000_000)
            if !Task.isCancelled, navigazione.percorso.last == .viaggio { navigazione.percorso.removeLast() }
        }
    }

    private func elenco(_ scheda: SchedaViaggio?) -> some View {
        List {
            if let s = seguito.stato, let scheda {
                Section { SchedaSeguito(stato: s, conPassi: false) }
                if let nota = scheda.nota {
                    Section { Text(nota).font(.subheadline.weight(.medium)).accessibilityIdentifier("nota-viaggio") }
                        .listRowBackground(Tavolozza.oro.opacity(0.18))
                }
                Section {
                    ForEach(Array(scheda.passi.enumerated()), id: \.offset) { i, p in
                        RigaPasso(passo: p, aperto: i == Int(scheda.adesso))
                            .listRowBackground(p.stato == "adesso" ? Tavolozza.oro.opacity(0.16) : nil)
                    }
                } footer: {
                    VStack(alignment: .leading, spacing: 8) {
                        // senza la posizione, a schermo spento i tempi restano quelli di adesso
                        if posizione.negata, veglia.accesa { Text(TestiVeglia.shared.SERVE).foregroundStyle(Tavolozza.accento) }
                        Attribuzione()
                    }
                }
                if arrivo.acceso, arrivo.attivo != nil || arrivo.disponibile { Section { PannelloArrivoVivo(stato: s) } }
                Section { SceltaSvegliamiVista(breve: true) }
                Section { SceltaVoceGuida(breve: true) }.id("voce-guida")
            } else {
                Text(TestiViaggio.shared.NESSUNO).foregroundStyle(.secondary)
            }
        }
        .listStyle(.insetGrouped)
    }
}

/** Un passo: quelli fatti sono sbiaditi con la spunta, quello di adesso e' in evidenza. */
struct RigaPasso: View {
    let passo: PassoViaggio
    let aperto: Bool
    /** Toccato: si apre o si chiude; altrimenti a piedi si aprono solo le indicazioni di adesso. */
    @State private var scelta: Bool?

    var body: some View {
        let adesso = passo.stato == "adesso"
        let mostra = scelta ?? (aperto && passo.tipo == "piedi")
        HStack(alignment: .top, spacing: 12) {
            RoundedRectangle(cornerRadius: 3)
                .fill(passo.tipo == "mezzo" ? Color(argb: passo.colore) : Color(.separator))
                .frame(width: 6)
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 8) {
                    if passo.stato == "fatto" {
                        Image(systemName: "checkmark").foregroundStyle(.secondary)
                    } else if passo.tipo == "piedi" {
                        Image(systemName: "figure.walk").foregroundStyle(adesso ? Tavolozza.accento : .secondary)
                    } else if passo.tipo == "arrivo" {
                        PallinoTappa(partenza: false, lato: 18)
                    } else if !passo.linea.isEmpty {
                        BadgeLinea(nome: passo.linea, colore: passo.colore)
                    }
                    Text(passo.titolo).font(.body.bold()).foregroundStyle(adesso ? Tavolozza.accento : .primary)
                    Spacer(minLength: 4)
                    Text(passo.ora).font(.body.bold()).monospacedDigit()
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(passo.perVoce)
                if !passo.testo.isEmpty { Text(passo.testo).font(.subheadline).foregroundStyle(.secondary).accessibilityHidden(true) }
                if !passo.righe.isEmpty {
                    Button { scelta = !mostra } label: {
                        HStack(spacing: 4) {
                            Text(passo.tipo == "mezzo"
                                ? txn("{0} fermata", "{0} fermate", passo.righe.count)
                                : mostra ? tx("Nascondi le indicazioni") : tx("Indicazioni a piedi"))
                            Image(systemName: mostra ? "chevron.up" : "chevron.down").font(.caption)
                        }
                        .font(.footnote)
                    }
                    .buttonStyle(.borderless)
                    .foregroundStyle(Tavolozza.accento)
                    if mostra {
                        ForEach(Array(passo.righe.enumerated()), id: \.offset) { _, r in Text(r).font(.footnote) }
                    }
                }
            }
            .padding(.vertical, 4)
        }
        .opacity(passo.stato == "fatto" ? 0.55 : 1)
        .accessibilityIdentifier("passo-" + passo.stato)
    }
}

extension View {
    /** Il testo mai piu' piccolo di "molto grande": per la modalita' semplice. */
    @ViewBuilder
    func testoGrande(_ si: Bool = true) -> some View {
        if si { dynamicTypeSize(DynamicTypeSize.xxLarge...) } else { self }
    }
}
